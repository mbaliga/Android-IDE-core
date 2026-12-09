package dev.fonebrew.domain.loop

import dev.fonebrew.contracts.loops.BaseRevisionRef
import dev.fonebrew.contracts.loops.DurableObjectRef
import dev.fonebrew.contracts.loops.NodeAttempt
import dev.fonebrew.contracts.loops.NodeAttemptOutcome
import dev.fonebrew.contracts.loops.RunEvent
import dev.fonebrew.contracts.loops.RunOutputs
import dev.fonebrew.contracts.loops.RunState
import dev.fonebrew.contracts.loops.TerminalReason
import dev.fonebrew.contracts.loops.TerminalReasonCategory
import dev.fonebrew.contracts.loops.LoopRun
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.contracts.Digest
import dev.fonebrew.domain.contracts.IdGenerator
import kotlinx.coroutines.CancellationException
import java.time.Instant

/**
 * WP-8: the "loop engineering lifecycle around GraphRunner" -- drives the real
 * `LOOP_ENGINEERING_SPEC_V2.1.md` §9 17-state [RunState] machine AROUND the already-real
 * [GraphRunner] engine, exactly the same "adapter over existing code, not a rewrite" shape every
 * WP since WP-3 has used. [GraphRunner] itself is untouched -- this class translates its flat
 * [GraphRunResult] into the full [LoopRun] audit record §9 requires (event log, per-node
 * attempts, a correctly-categorized terminal reason), and walks the state machine through the
 * states a real run always passes through even when nothing there needs a live decision.
 *
 * **Deliberately bounded, not a full binding/authority integration:** [resolveBinding] and
 * [resolveAuthority] are seams a real caller fills with WP-10's Device Broker / WP-4's
 * [dev.fonebrew.domain.authority.AuthorityEngine] respectively -- this class defaults both to
 * "auto-resolve, nothing to wait for," which is honest for [GraphRunner]'s own scope (an abstract
 * [dev.fonebrew.domain.council.Generator] seam with no device binding or explicit authority grant of
 * its own) but is NOT a claim that a run needing a real device target or a real authority gate is
 * fully wired end to end yet -- see the WP-8 gate report for the flagged gap.
 */
class LoopRunDriver(
    private val graphRunner: GraphRunner,
    private val idGenerator: () -> String = { "run_" + IdGenerator.generate() },
    private val now: () -> Instant = Instant::now,
) {

    class ValidationFailedException(val missingParams: List<String>) : Exception("missing params: ${missingParams.joinToString(", ")}")

    suspend fun run(
        graph: BpmnGraph,
        objective: String,
        sourceRef: BaseRevisionRef,
        bindingProfileRef: DurableObjectRef,
        hardCap: Int = 24,
        params: Map<String, String> = emptyMap(),
        budget: LoopBudget? = null,
        resolveBinding: suspend () -> Boolean = { true },
        resolveAuthority: suspend () -> Boolean = { true },
        onStep: (suspend (GraphStep) -> Unit)? = null,
        confirmation: RunConfirmation? = null,
        onEvent: (suspend (RunProgress) -> Unit)? = null,
    ): LoopRun {
        val runId = idGenerator()
        val definitionDigest = "sha256:" + Digest.ofUtf8(graph.toString() + "|" + objective).digestHex
        val events = mutableListOf<RunEvent>()
        var state = RunState.CREATED

        fun emit(to: RunState, description: String, nodeId: String? = null) {
            events += RunEvent(
                eventId = "evt_" + IdGenerator.generate(), occurredAtUtc = now(), toState = to,
                description = description, fromState = state, nodeId = nodeId,
            )
            state = to
        }

        // CREATED -- the initiating event carries fromState=null, per §9's "(none — initiation)" row.
        events += RunEvent(
            eventId = "evt_" + IdGenerator.generate(), occurredAtUtc = now(), toState = RunState.CREATED,
            description = "Run initiated.", fromState = null,
        )

        emit(RunState.PREFLIGHT, "Preflight: validating graph parameters.")

        val missing = LoopParams.missing(graph, objective, params)
        if (missing.isNotEmpty()) {
            emit(RunState.FAILED_SAFE, "Preflight failed: missing params ${missing.joinToString(", ")}.")
            return buildLoopRun(
                runId, definitionDigest, sourceRef, bindingProfileRef, state, events, emptyList(),
                TerminalReason(TerminalReasonCategory.VALIDATION_FAILURE, "Missing params: ${missing.joinToString(", ")}"),
                params, null,
            )
        }

        // Everything after PREFLIGHT runs host code (the binding/authority seams, the generator,
        // onStep/onEvent observers). Whatever it throws, the caller still gets a terminal state
        // and a LoopRun with the events and attempts recorded so far -- never a lost run.
        var attempts: List<NodeAttempt> = emptyList()
        try {
            return runAfterPreflight(
                runId, definitionDigest, graph, objective, sourceRef, bindingProfileRef, hardCap, params, budget,
                resolveBinding, resolveAuthority, onStep, confirmation, onEvent,
                emit = ::emit, state = { state }, events = events, recordAttempts = { attempts = it },
            )
        } catch (c: CancellationException) {
            settle(state, cancelled = true, "Run cancelled.") { to, d -> emit(to, d) }
            return buildLoopRun(
                runId, definitionDigest, sourceRef, bindingProfileRef, state, events, attempts,
                TerminalReason(TerminalReasonCategory.CANCELLATION_REQUESTED, "Run cancelled."), params, null,
            )
        } catch (e: Exception) {
            val why = e.message?.ifBlank { null } ?: e::class.java.simpleName
            val wasRunning = state == RunState.RUNNING || state == RunState.READY
            settle(state, cancelled = false, "Run failed: $why.") { to, d -> emit(to, d) }
            // Before RUNNING no node has executed, and §9 only lets the waiting states leave via
            // CANCELLING -> CANCELLED; the detail still says it was an error, not a user cancel.
            val category = if (wasRunning) TerminalReasonCategory.NODE_FAILURE_NO_SIDE_EFFECTS else TerminalReasonCategory.CANCELLATION_REQUESTED
            return buildLoopRun(
                runId, definitionDigest, sourceRef, bindingProfileRef, state, events, attempts,
                TerminalReason(category, "error: $why"), params, null,
            )
        }
    }

    /** Walks from [from] to a terminal state using only §9-legal transitions (see
     *  [RunState.isValidTransition]): RUNNING fails safe, the waiting states cancel. */
    private fun settle(from: RunState, cancelled: Boolean, description: String, emit: (RunState, String) -> Unit) {
        when (from) {
            RunState.READY -> {
                emit(RunState.RUNNING, "Execution started.")
                settle(RunState.RUNNING, cancelled, description, emit)
            }
            RunState.RUNNING ->
                if (cancelled) {
                    emit(RunState.CANCELLING, description); emit(RunState.CANCELLED, description)
                } else {
                    emit(RunState.FAILED_SAFE, description)
                }
            RunState.PREFLIGHT -> emit(RunState.FAILED_SAFE, description)
            RunState.WAITING_BINDING, RunState.WAITING_AUTHORITY, RunState.WAITING_USER, RunState.SUSPENDED -> {
                emit(RunState.CANCELLING, description); emit(RunState.CANCELLED, description)
            }
            RunState.CANCELLING -> emit(RunState.CANCELLED, description)
            else -> Unit // already terminal (or CREATED, which this driver never leaves unguarded)
        }
    }

    private suspend fun runAfterPreflight(
        runId: String, definitionDigest: String, graph: BpmnGraph, objective: String,
        sourceRef: BaseRevisionRef, bindingProfileRef: DurableObjectRef, hardCap: Int,
        params: Map<String, String>, budget: LoopBudget?,
        resolveBinding: suspend () -> Boolean, resolveAuthority: suspend () -> Boolean,
        onStep: (suspend (GraphStep) -> Unit)?, confirmation: RunConfirmation?,
        onEvent: (suspend (RunProgress) -> Unit)?,
        emit: (RunState, String, String?) -> Unit, state: () -> RunState, events: List<RunEvent>,
        recordAttempts: (List<NodeAttempt>) -> Unit,
    ): LoopRun {
        fun emit(to: RunState, description: String) = emit(to, description, null)

        emit(RunState.WAITING_BINDING, "Awaiting execution-target binding.")
        val boundOk = resolveBinding()
        if (!boundOk) {
            emit(RunState.CANCELLING, "Binding could not be resolved; cancelling.")
            emit(RunState.CANCELLED, "Run cancelled: no execution target bound.")
            return buildLoopRun(
                runId, definitionDigest, sourceRef, bindingProfileRef, state(), events, emptyList(),
                TerminalReason(TerminalReasonCategory.CANCELLATION_REQUESTED, "Execution-target binding was not resolved."),
                params, null,
            )
        }

        emit(RunState.WAITING_AUTHORITY, "Awaiting authority grant.")
        val authorityOk = resolveAuthority()
        if (!authorityOk) {
            emit(RunState.CANCELLING, "Authority not granted; cancelling.")
            emit(RunState.CANCELLED, "Run cancelled: authority grant declined.")
            return buildLoopRun(
                runId, definitionDigest, sourceRef, bindingProfileRef, state(), events, emptyList(),
                TerminalReason(TerminalReasonCategory.CANCELLATION_REQUESTED, "Authority grant was declined."),
                params, null,
            )
        }

        emit(RunState.READY, "Ready to run.")
        emit(RunState.RUNNING, "Execution started.")

        val result = graphRunner.run(graph, objective, hardCap, params, budget, onStep, confirmation, onEvent)

        val nodeAttempts = result.steps.map { step ->
            NodeAttempt(
                nodeId = step.nodeId, attemptNumber = 1, startedAtUtc = now().minusMillis(step.durationMs),
                outcome = if (step.failed) NodeAttemptOutcome.FAILED else NodeAttemptOutcome.SUCCEEDED, endedAtUtc = now(),
            )
        }
        recordAttempts(nodeAttempts)

        val (terminalState, category) = classifyOutcome(result)
        if (terminalState == RunState.CANCELLED) {
            emit(RunState.CANCELLING, "Run cancelled mid-execution.")
        }
        emit(terminalState, "Run stopped: ${result.stoppedBecause}.")

        val outputs = if (result.reachedEnd || result.steps.isNotEmpty()) {
            RunOutputs(primaryResult = result.finalOutput, humanReadableSummary = result.finalOutput.take(500))
        } else null

        return buildLoopRun(
            runId, definitionDigest, sourceRef, bindingProfileRef, state(), events, nodeAttempts,
            TerminalReason(category, result.stoppedBecause), params, outputs,
        )
    }

    /**
     * Maps [GraphRunner]'s flat stop reason onto the closed §9 (state, [TerminalReasonCategory])
     * pair. **Interpretation choice, flagged not hidden:** [GraphRunner] performs no result
     * verification of its own, so a graph reaching its end event always maps to
     * `SUCCEEDED_UNVERIFIED`, never `SUCCEEDED_VERIFIED` -- and since the closed
     * [TerminalReasonCategory] vocabulary has no explicit "no verifiers were configured at all"
     * value, `REQUIRED_VERIFIER_INCOMPLETE` is used as the closest fit (see the WP-8 gate report).
     */
    private fun classifyOutcome(result: GraphRunResult): Pair<RunState, TerminalReasonCategory> = when {
        result.reachedEnd -> RunState.SUCCEEDED_UNVERIFIED to TerminalReasonCategory.REQUIRED_VERIFIER_INCOMPLETE
        result.stoppedBecause == "cancelled" -> RunState.CANCELLED to TerminalReasonCategory.CANCELLATION_REQUESTED
        result.stoppedBecause == "budget:steps" || result.stoppedBecause.startsWith("hit step cap") ->
            RunState.STOPPED_BUDGET to TerminalReasonCategory.BUDGET_STEPS_EXHAUSTED
        result.stoppedBecause == "budget:wall" -> RunState.STOPPED_BUDGET to TerminalReasonCategory.BUDGET_WALL_CLOCK_EXHAUSTED
        result.stoppedBecause == "budget:tokens" -> RunState.STOPPED_BUDGET to TerminalReasonCategory.BUDGET_TOKENS_EXHAUSTED
        result.stoppedBecause == "budget:spend" || result.stoppedBecause == StepPricing.UNKNOWN_STOP_REASON ->
            RunState.STOPPED_BUDGET to TerminalReasonCategory.BUDGET_COST_EXHAUSTED
        result.stoppedBecause.startsWith("egress not confirmed") || result.stoppedBecause.startsWith("unsupported in this version") ->
            RunState.STOPPED_POLICY to TerminalReasonCategory.POLICY_BOUNDARY
        // A model step that threw: nothing external was touched by the engine itself.
        result.stoppedBecause.startsWith("error: ") -> RunState.FAILED_SAFE to TerminalReasonCategory.NODE_FAILURE_NO_SIDE_EFFECTS
        else -> RunState.FAILED_SAFE to TerminalReasonCategory.VALIDATION_FAILURE
    }

    private fun buildLoopRun(
        runId: String, definitionDigest: String, sourceRef: BaseRevisionRef, bindingProfileRef: DurableObjectRef,
        state: RunState, events: List<RunEvent>, nodeAttempts: List<NodeAttempt>, terminalReason: TerminalReason?,
        params: Map<String, String>, outputs: RunOutputs?,
    ): LoopRun = LoopRun(
        schemaVersion = "1.0.0", runId = runId, definitionDigest = definitionDigest, sourceRef = sourceRef,
        bindingProfileRef = bindingProfileRef, runState = state, createdAtUtc = events.first().occurredAtUtc,
        parameters = params, eventLog = events, nodeAttempts = nodeAttempts, outputs = outputs,
        terminalReason = terminalReason, updatedAtUtc = events.last().occurredAtUtc,
    )
}
