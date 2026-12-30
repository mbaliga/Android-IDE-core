package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.council.Generator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Executes an **arbitrary** [BpmnGraph] — not just the canonical proposer↔critic refine
 * loop (docs/build-plan.md, Sprint 4). This is what makes the visual editor a real loop
 * engine: any graph the user draws (extra experts, branches, loop-backs) actually runs.
 *
 * The interpreter walks the graph from its start event, executing each task by calling the
 * [Generator] resolved for that node (its model/role/prompt ride in [BpmnNode.ext]), threading
 * a running transcript as context, and resolving gateways with a pluggable [GatewayPolicy].
 * A parallel gateway with several ways out is no choice: every branch runs, one after another in the
 * order they were drawn, and what follows runs once they have come together ([LoopForks]). A way out
 * that counts rounds, `round < rounds`, is decided here and not by the policy ([LoopRounds]). What goes on from one
 * step to the next is [LoopTranscript]'s to say.
 * A hard step cap bounds loops so a refine cycle always terminates (cost legibility, rule B).
 *
 * CORE_PHASES.md P3 additive extension: `${key}` **params**, a per-run [LoopBudget], and a live
 * [onStep] callback — all optional, all defaulted, so every existing caller compiles and
 * behaves unchanged.
 *
 * Pure orchestration over the [Generator] seam — no UI, no model wiring, no I/O. JVM-tested.
 */

/** One executed step: which node ran, the role/model behind it, and its output.
 *  [tokensIn]/[tokensOut] are `null` when no [GraphRunner.tokenCounter] is wired — never a
 *  fabricated guess. [estimated] mirrors ledger semantics: `true` unless a counter reports a
 *  provider-authoritative count. [durationMs] is always measurable directly (wall-clock around
 *  the step's [Generator] call), independent of token counting. */
data class GraphStep(
    val index: Int,
    val nodeId: String,
    val role: String,
    val model: String?,
    val output: String,
    val tokensIn: Long? = null,
    val tokensOut: Long? = null,
    val durationMs: Long = 0L,
    val estimated: Boolean = false,
    /** Money for this step; [StepCost.NotMeasured] unless a [StepCostResolver] is wired. */
    val cost: StepCost = StepCost.NotMeasured,
    /** Set only for a tool/HTTP step ([GraphRunner] tool nodes). */
    val toolId: String? = null,
    /** Log-safe argument summary (no query strings). */
    val argsSummary: String? = null,
    /** Hosts this step contacted (network tools only) — the run's auditable egress. */
    val hosts: List<String> = emptyList(),
    val sideEffect: ToolSideEffect? = null,
    /** Result length in characters, for tool steps. */
    val resultChars: Int? = null,
    val truncated: Boolean = false,
    /** A tool step that failed: [output] then holds the reason, and the run stopped there. */
    val failed: Boolean = false,
    /** One of several asked side by side, or in rounds that the loop counts. Such steps are meant to come to agree. */
    val planned: Boolean = false,
) {
    val isTool: Boolean get() = toolId != null
}

/** The result of running a graph: the ordered steps, why it stopped, and whether it reached an
 *  end. [totalTokensIn]/[totalTokensOut] sum only the steps that reported a count — `null` when
 *  none did, never a fake 0 standing in for "unknown." */
data class GraphRunResult(
    val steps: List<GraphStep>,
    val stoppedBecause: String,
    val reachedEnd: Boolean,
    val totalTokensIn: Long? = null,
    val totalTokensOut: Long? = null,
    val elapsedMs: Long = 0L,
    /** Every multi-exit decision with its reason (an unmatched gateway logs why it defaulted). */
    val gatewayDecisions: List<RecordedGatewayDecision> = emptyList(),
) {
    val finalOutput: String get() = steps.lastOrNull()?.output ?: ""

    /** Sum of [StepCost.Priced] steps; `null` when no step was priced or free-measured at all. */
    val totalSpendMinor: Long?
        get() = steps.map { it.cost }.takeIf { c -> c.any { it is StepCost.Priced || it is StepCost.Free } }
            ?.sumOf { (it as? StepCost.Priced)?.minor ?: 0L }

    /** Steps whose money cost was unknown or never measured. */
    val unpricedSteps: Int get() = steps.count { it.cost is StepCost.Unknown || it.cost is StepCost.NotMeasured }

    /** Distinct hosts contacted by network steps, in first-contact order — the egress audit. */
    val hostsContacted: List<String> get() = steps.flatMap { it.hosts }.distinct()

    companion object {
        /** [reason] alongside [steps]/[elapsedMs] already spent — the shared tail every early
         *  return in [GraphRunner.run] builds. */
        internal fun stop(
            steps: List<GraphStep>, reason: String, reachedEnd: Boolean, elapsedMs: Long,
            decisions: List<RecordedGatewayDecision> = emptyList(),
        ): GraphRunResult {
            val ins = steps.mapNotNull { it.tokensIn }
            val outs = steps.mapNotNull { it.tokensOut }
            return GraphRunResult(
                steps = steps,
                stoppedBecause = reason,
                reachedEnd = reachedEnd,
                totalTokensIn = ins.takeIf { it.isNotEmpty() }?.sum(),
                totalTokensOut = outs.takeIf { it.isNotEmpty() }?.sum(),
                elapsedMs = elapsedMs,
                gatewayDecisions = decisions,
            )
        }
    }
}

/** One step's token usage, reported by an optional [GraphRunner.tokenCounter]. [estimated]
 *  mirrors ledger semantics: `false` only for a provider-authoritative count (cloud), `true`
 *  for a locally-approximated one (on-device). */
data class StepTokens(val inputTokens: Long, val outputTokens: Long, val estimated: Boolean)

/** A gateway's pick plus the legible reason for it — what the run log shows (never a silent
 *  fall-through to the default branch). */
data class GatewayChoice(val edge: BpmnEdge?, val reason: String)

/** One recorded multi-exit decision of a run: which edge, and why. */
data class RecordedGatewayDecision(val nodeId: String, val edgeId: String?, val reason: String)

/**
 * Decides which outgoing edge to take at a gateway (or a task with multiple exits). Default:
 * [ConditionGatewayPolicy], which reads edge conditions/labels against the last output.
 * [decide] is the reason-carrying form the runner records; a policy that only implements
 * [choose] gets a generic reason.
 */
fun interface GatewayPolicy {
    fun choose(node: BpmnNode, lastOutput: String, outgoing: List<BpmnEdge>): BpmnEdge?

    fun decide(node: BpmnNode, lastOutput: String, outgoing: List<BpmnEdge>): GatewayChoice {
        val e = choose(node, lastOutput, outgoing)
        return GatewayChoice(e, if (e == null) "no outgoing edge" else "custom policy chose this branch")
    }
}

/**
 * The default gateway logic, kept deliberately small and legible:
 * - An edge whose `condition` is one of the CLOSED set ([ConditionSyntax]: `approved`,
 *   `!approved`, `contains(text)`, `equals(text)`, `startsWith(text)`, `length>N`, `is-empty`, ...)
 *   is taken, in edge order, when [ConditionEvaluator] says it holds for the last output.
 * - Otherwise an edge **named** "approve" is taken on approval, one named "refine"/"reject"
 *   on non-approval.
 * - A conditionless / unmatched edge is the default ("else") branch, and the reason says so.
 * Anything more elaborate is a custom [GatewayPolicy]. No regular expressions anywhere.
 */
object ConditionGatewayPolicy : GatewayPolicy {
    /** The names that say something about the answer by themselves. Any other is only a name. */
    internal val JUDGED = setOf("approve", "approved", "yes", "refine", "reject", "no")

    private fun approved(lastOutput: String) =
        lastOutput.trimStart().startsWith("APPROVE", ignoreCase = true)

    override fun choose(node: BpmnNode, lastOutput: String, outgoing: List<BpmnEdge>): BpmnEdge? =
        decide(node, lastOutput, outgoing).edge

    override fun decide(node: BpmnNode, lastOutput: String, outgoing: List<BpmnEdge>): GatewayChoice {
        if (outgoing.isEmpty()) return GatewayChoice(null, "no outgoing edge")
        if (outgoing.size == 1) return GatewayChoice(outgoing.first(), "only one outgoing edge")
        val ok = approved(lastOutput)

        for (e in outgoing) {
            val c = ConditionSyntax.parse(e.condition) ?: continue
            if (ConditionEvaluator.evaluate(c, lastOutput)) {
                return GatewayChoice(e, "condition matched: ${ConditionSyntax.describe(c)}")
            }
        }

        outgoing.firstOrNull { e ->
            when (e.name?.trim()?.lowercase()) {
                "approve", "approved", "yes" -> ok
                "refine", "reject", "no" -> !ok
                else -> false
            }
        }?.let { return GatewayChoice(it, "branch label \"${it.name}\" matched") }

        // Default branch: the first edge with no condition, else the first edge.
        val def = outgoing.firstOrNull { it.condition == null } ?: outgoing.first()
        return GatewayChoice(def, "no condition matched - default branch")
    }
}

class GraphRunner(
    private val generatorFor: (BpmnNode) -> Generator,
    private val gatewayPolicy: GatewayPolicy = ConditionGatewayPolicy,
    /** Optional per-step token accounting. `null` (default) means every [GraphStep.tokensIn]/
     *  [GraphStep.tokensOut] stays `null` — this engine never invents a token estimate of its
     *  own; the app layer wires a real counter (on-device tokenizer or provider usage) when it
     *  has one. */
    private val tokenCounter: (suspend (system: String, user: String, output: String) -> StepTokens?)? = null,
    /** Injectable clock so [LoopBudget.maxWallMs] and [GraphStep.durationMs] are deterministic
     *  under test; defaults to the real wall clock. Not a "no I/O" violation — a time source,
     *  not network/disk — kept out of [run]'s signature so it matches CORE_PHASES.md's spec
     *  exactly. */
    private val now: () -> Long = { System.currentTimeMillis() },
    /** Tools a `serviceTask` with a `tool` extension may call. Default: none — every tool node
     *  then stops the run as "unsupported in this version". */
    private val tools: LoopToolRegistry = LoopToolRegistry.EMPTY,
    /** Prices a finished model step for [LoopBudget.maxSpendMinor]. `null` = money not measured,
     *  which a run with a money budget treats as unknown (it stops, never runs unenforced). */
    private val stepCost: StepCostResolver? = null,
    /** Looks at each finished model step and says why the run should end there, or null to go on. */
    private val course: (suspend (GraphStep) -> String?)? = null,
    /** Asked just before a tool step the person hasn't said yes to. `null` (default): such a run never starts. */
    private val mayUse: (suspend (ToolUse) -> Boolean)? = null,
    /** Returns when the next step may begin. Nothing is half done here, so this is where a run can wait. */
    private val mayGoOn: suspend () -> Unit = {},
    /** How many tokens of a prompt the step's model can read. `null` (default, or for a step): as many as there are. */
    private val reads: ((BpmnNode) -> Int?)? = null,
    /** The cloud model a step runs on, by name, or null for one on this phone. */
    private val away: ((BpmnNode) -> String?)? = null,
    /** Asked before a cloud model reads what looks like a key. A no holds for the rest of the run. `null` (default): there is nobody to ask, so the run stops. */
    private val mayLeave: (suspend (KeyLeaves) -> Boolean)? = null,
) {
    /**
     * Run [graph] toward [objective]. Task nodes execute; gateways branch; the walk ends at an
     * end event, when [hardCap] steps are spent (engine safety, always applies), when [budget]
     * is exceeded (user intent, checked between steps — the step that would exceed it is never
     * started), or when the caller's coroutine is cancelled. Each task's prompt is its system
     * instruction (`ext["systemPrompt"]` or the node name) over the objective +
     * prior outputs ([LoopTranscript]); both may reference `${key}` [params], substituted via [LoopParams]. A
     * `${key}` with no matching [params] entry anywhere in the graph is a **refusal to start**
     * (never a silent empty substitution) — [GraphRunResult.stoppedBecause] names every missing
     * key. [onStep] fires once per completed step, in order. [onEvent] is the *live* stream
     * ([RunProgress]): run started, every node entered, each step started / streaming / completed
     * / failed, gateway decisions, edges taken, and always a final `RunFinished`. A throwing
     * observer never breaks the run, and `RunFinished` is delivered even on cancellation.
     *
     * Cancellation is deliberately **graceful, not thrown**: like every other stop reason, it
     * comes back as a normal [GraphRunResult] (`stoppedBecause = "cancelled"`) carrying whatever
     * steps completed, so a partial run still tree-logs via [GraphRunLog] and ledger-logs via
     * [GraphRunLedger]. This asks a caller's coroutine [Job] to be cancelled (structured
     * concurrency) rather than taking its own cancel-flag parameter — [run] notices between
     * steps via a non-throwing [Job.isActive] check, and around the in-flight [Generator] call
     * via [CancellationException] — but a step already mid-flight can only be interrupted if
     * that call itself is cancellation-cooperative (calls a real suspend point). A synchronous,
     * non-suspending [Generator] cannot be interrupted mid-step; this is an inherent limit of
     * cooperative cancellation, not something this engine can paper over.
     */
    suspend fun run(
        graph: BpmnGraph,
        objective: String,
        hardCap: Int = 24,
        params: Map<String, String> = emptyMap(),
        budget: LoopBudget? = null,
        onStep: (suspend (GraphStep) -> Unit)? = null,
        /** What the user confirmed on the run-start sheet. **Default none**: a loop with any tool
         *  node refuses to start without it, whatever UI path (import, run-again, a gateway
         *  loop-back) led here — see docs/design/loop-tools.md, "Run-time gate". */
        confirmation: RunConfirmation? = null,
        onEvent: (suspend (RunProgress) -> Unit)? = null,
    ): GraphRunResult {
        val missing = LoopParams.missing(graph, objective, params)
        if (missing.isNotEmpty()) {
            return GraphRunResult.stop(emptyList(), "missing params: ${missing.joinToString(", ")}", reachedEnd = false, elapsedMs = 0L)
        }
        val resolvedObjective = LoopParams.substitute(objective, params)

        // Preflight for tool nodes: unknown tool, bad args, or unconfirmed egress stop the run
        // BEFORE any step executes, naming exactly why. Never a silent skip.
        val plan = RunPlan.of(graph, tools, params)
        plan.unsupported.firstOrNull()?.let { (nodeId, toolId) ->
            return GraphRunResult.stop(emptyList(), "unsupported in this version: node \"$nodeId\" uses tool \"$toolId\"", reachedEnd = false, elapsedMs = 0L)
        }
        plan.invalid.firstOrNull()?.let { (nodeId, msg) ->
            return GraphRunResult.stop(emptyList(), "tool node \"$nodeId\" is invalid: $msg", reachedEnd = false, elapsedMs = 0L)
        }
        if (mayUse == null) plan.uncovered(confirmation).takeIf { it.isNotEmpty() }?.let { gaps ->
            return GraphRunResult.stop(emptyList(), "egress not confirmed: ${gaps.joinToString(", ")}", reachedEnd = false, elapsedMs = 0L)
        }
        var confirmed = confirmation ?: RunConfirmation.NONE

        val runStart = now()
        fun elapsed() = now() - runStart

        val steps = ArrayList<GraphStep>()
        val decisions = ArrayList<RecordedGatewayDecision>()
        val rounds = LoopRounds(graph, params)
        val said = LoopTranscript(resolvedObjective, rounds.counted)
        var totalIn = 0L
        var totalOut = 0L
        var spendMinor = 0L
        var unknownCostReason: String? = null

        suspend fun emit(e: RunProgress) {
            if (onEvent == null) return
            try { onEvent(e) } catch (c: CancellationException) { throw c } catch (_: Throwable) { /* observers never break a run */ }
        }
        /** Builds the terminal result AND delivers RunFinished (non-cancellable, so a cancelled
         *  run still reports how it ended). */
        suspend fun finish(reason: String, reachedEnd: Boolean): GraphRunResult {
            val result = GraphRunResult.stop(steps, reason, reachedEnd, elapsed(), decisions)
            withContext(NonCancellable) {
                emit(RunProgress.RunFinished(now(), reason, reachedEnd, steps.size, result.elapsedMs))
            }
            return result
        }

        emit(RunProgress.RunStarted(runStart, resolvedObjective, graph.nodes.size, hardCap))
        val start = graph.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }
            ?: return finish("no start event", reachedEnd = false)
        emit(RunProgress.NodeEntered(now(), start.id, start.kind))

        fun budgetStop(): String? {
            if (budget == null) return null
            if (budget.maxSteps != null && steps.size >= budget.maxSteps) return "budget:steps"
            if (budget.maxWallMs != null && elapsed() >= budget.maxWallMs) return "budget:wall"
            if (budget.maxTokensTotal != null && (totalIn + totalOut) >= budget.maxTokensTotal) return "budget:tokens"
            if (budget.maxSpendMinor != null) {
                // Between-steps, like every other limit: one step can overshoot. A known overspend
                // is reported before an unknown price; an unknown price stops the run outright.
                if (spendMinor > 0 && spendMinor >= budget.maxSpendMinor) return "budget:spend"
                if (unknownCostReason != null) return StepPricing.UNKNOWN_STOP_REASON
            }
            return null
        }

        suspend fun isActive(): Boolean = coroutineContext[Job]?.isActive ?: true

        // What the last step answered. After a fork it is what each branch ended with.
        var last = ""
        // Why the last way on was no way on, when that was a count.
        var spent: String? = null

        suspend fun take(edge: BpmnEdge): BpmnNode? {
            emit(RunProgress.EdgeTaken(now(), edge.id, edge.sourceId, edge.targetId))
            val target = graph.node(edge.targetId)
            if (target != null) emit(RunProgress.NodeEntered(now(), target.id, target.kind, edge.id))
            return target
        }

        suspend fun advance(from: BpmnNode): BpmnNode? {
            val out = graph.outgoing(from.id)
            val round = rounds.at(from.id, out)
            spent = if (round != null && round.open.isEmpty()) "reached its limit of ${round.limit} rounds" else null
            val choice = gatewayPolicy.decide(from, last, round?.open ?: out)
            val edge = choice.edge?.let { c -> out.firstOrNull { it.id == c.id && it.targetId == c.targetId } ?: c }
            if (round != null) {
                val again = round.goesAgain(edge)
                said.roundOver(from.id, rounds.of(from.id), again)
                if (!again) rounds.leave(from.id)
            }
            if (out.size > 1) decisions += RecordedGatewayDecision(from.id, edge?.id, edge?.let { round?.because(it) } ?: choice.reason)
            if (edge == null) return null
            if (out.size > 1) {
                emit(
                    RunProgress.GatewayDecided(
                        now(), from.id, edge.id, edge.name ?: edge.condition,
                        out.filter { it.id != edge.id }.map { it.id },
                    ),
                )
            }
            return take(edge)
        }

        suspend fun stop(reason: String): Went = Went.Stopped(finish(reason, reachedEnd = false))

        /** Runs from [from] until it comes to one of [until], an end, or a reason to stop. */
        suspend fun walk(from: BpmnNode?, until: Set<String>): Went {
            var current = from
            val ran = HashSet<String>()
            while (current != null) {
                if (!isActive()) return stop("cancelled")
                if (current.id in until) return Went.To(current)

                when (current.kind) {
                    BpmnNodeKind.END_EVENT -> return Went.Over(reachedEnd = true)

                    BpmnNodeKind.PARALLEL_GATEWAY -> {
                        val ways = graph.outgoing(current.id)
                        if (ways.size < 2) { current = advance(current); continue }
                        // Side by side, as far as each branch can tell: it is given what was said before the fork and
                        // nothing of the other branches. Those that follow are given all of it, in this same order.
                        val fork = current.id
                        val join = LoopForks.join(graph, fork, until)
                        val before = said.held
                        val lastBefore = last
                        val ends = ArrayList<LoopTranscript.Held>()
                        val answers = ArrayList<String>()
                        val went = ArrayList<Went>()
                        for (way in ways) {
                            said.held = before
                            last = lastBefore
                            val had = steps.size
                            val w = walk(take(way), until + fork + listOfNotNull(join))
                            if (w is Went.Stopped) return w
                            ends += said.held
                            if (steps.size > had) answers += last
                            went += w
                        }
                        said.join(before, ends)
                        // One that isn't approved comes first, so that a choice after the fork counts them as approved only when all are.
                        last = if (answers.isEmpty()) lastBefore else answers.sortedBy { ConditionEvaluator.evaluate(LoopCondition.Approved, it) }.joinToString("\n\n")
                        // A branch that went back to the fork has them all go again. Otherwise it goes on from where they met.
                        val on = went.filterIsInstance<Went.To>().map { it.node }
                        current = on.firstOrNull { it.id == fork } ?: on.firstOrNull { it.id == join } ?: on.firstOrNull()
                            ?: return Went.Over(went.any { it is Went.Over && it.reachedEnd })
                    }

                    BpmnNodeKind.START_EVENT,
                    BpmnNodeKind.EXCLUSIVE_GATEWAY,
                    BpmnNodeKind.INCLUSIVE_GATEWAY ->
                        current = advance(current)

                    else -> {
                        try { mayGoOn() } catch (c: CancellationException) { return stop("cancelled") }
                        if (steps.size >= hardCap) return stop("hit step cap ($hardCap)")
                        budgetStop()?.let { return stop(it) }

                        if (ToolNodes.isToolNode(current)) {
                            val toolId = ToolNodes.toolId(current)!!
                            val tool = tools.find(toolId)
                                ?: return stop("unsupported in this version: node \"${current.id}\" uses tool \"$toolId\"")
                            val args = ToolNodes.args(current, params)
                            // Call-time re-check (defence in depth): the host actually about to be
                            // contacted must be one the user confirmed, whatever path got us here.
                            val gaps = tool.hosts(args).filterNot { it in confirmed.hosts } +
                                (if (toolId in confirmed.toolIds) emptyList() else listOf(toolId)) +
                                listOfNotNull(tool.detail(args)?.takeIf { it !in confirmed.details }?.let { "command ${it.take(80)}" })
                            if (gaps.isNotEmpty()) {
                                val ask = mayUse ?: return stop("egress not confirmed: ${gaps.joinToString(", ")}")
                                tool.validate(args)?.let { return stop("tool node \"${current.id}\" is invalid: $it") }
                                val use = ToolUse(current.id, current.name.ifBlank { current.id }, toolId, tool.sideEffect, tool.hosts(args), tool.summarize(args), tool.detail(args))
                                val yes = try { ask(use) } catch (c: CancellationException) { return stop("cancelled") }
                                if (!yes) return stop("$REFUSED ${use.nodeName}")
                                confirmed = RunConfirmation(confirmed.toolIds + toolId, confirmed.hosts + use.hosts, confirmed.details + listOfNotNull(use.detail))
                            }

                            val role = "tool:$toolId"
                            emit(RunProgress.StepStarted(now(), steps.size, current.id, role, null))
                            val stepStart = now()
                            val outcome = try {
                                tool.invoke(args)
                            } catch (c: CancellationException) {
                                return stop("cancelled")
                            } catch (e: Exception) {
                                // Class name only: an exception message can echo a URL.
                                ToolOutcome.Failed("tool crashed (${e.javaClass.simpleName})")
                            }
                            val duration = now() - stepStart
                            val hosts = tool.hosts(args)
                            val summary = tool.summarize(args)
                            val step = when (outcome) {
                                is ToolOutcome.Ok -> {
                                    val cut = outcome.text.length > tool.maxResultChars
                                    val text = if (cut) outcome.text.substring(0, tool.maxResultChars) + "\n[result truncated at ${tool.maxResultChars} characters]" else outcome.text
                                    GraphStep(
                                        index = steps.size, nodeId = current.id, role = role, model = null, output = text,
                                        tokensIn = 0L, tokensOut = 0L, durationMs = duration, estimated = false,
                                        cost = StepCost.Free, toolId = toolId, argsSummary = summary, hosts = hosts,
                                        sideEffect = tool.sideEffect, resultChars = text.length,
                                        truncated = cut || text.contains("[response truncated"),
                                    )
                                }
                                is ToolOutcome.Failed -> GraphStep(
                                    index = steps.size, nodeId = current.id, role = role, model = null, output = outcome.reason,
                                    tokensIn = 0L, tokensOut = 0L, durationMs = duration, estimated = false,
                                    cost = StepCost.Free, toolId = toolId, argsSummary = summary, hosts = hosts,
                                    sideEffect = tool.sideEffect, resultChars = outcome.reason.length, failed = true,
                                )
                            }
                            steps += step
                            onStep?.invoke(step)
                            if (step.failed) {
                                emit(RunProgress.StepFailed(now(), step.index, step.nodeId, step.output))
                            } else {
                                emit(RunProgress.StepCompleted(now(), step))
                            }
                            if (step.failed) return stop("tool error: $toolId: ${step.output}")
                            said.say(Heard.tool(current.id, role, ToolTranscript.wrap(tool, args, step.output), KeyFound.of(tool, current.name.ifBlank { current.id }, step.output)))
                            last = step.output
                            current = advance(current)
                            continue
                        }

                        val role = current.ext["role"]?.ifBlank { null } ?: current.name.ifBlank { current.id }
                        val systemRaw = current.ext["systemPrompt"]?.ifBlank { null } ?: current.name
                        val system = LoopParams.substitute(systemRaw, params)
                        val ask = "\nProduce your contribution as $role."
                        val room = reads?.invoke(current)
                        val cloud = away?.invoke(current)
                        var given = said.given(system, ask, room, cloud)
                        while (cloud != null) {
                            val key = given.open.firstOrNull() ?: break
                            val may = mayLeave ?: return stop("$KEPT_HERE ${key.step}")
                            val yes = try { may(KeyLeaves(key.step, key.text, cloud)) } catch (c: CancellationException) { return stop("cancelled") }
                            if (yes) key.sentTo += cloud else key.keptHere = true
                            given = said.given(system, ask, room, cloud)
                        }
                        val user = given.text
                        val stepIndex = steps.size
                        val nodeModel = current.ext["model"]?.ifBlank { null }

                        emit(RunProgress.StepStarted(now(), stepIndex, current.id, role, nodeModel))
                        val stepStart = now()
                        val nodeId = current.id
                        val output = try {
                            val gen = generatorFor(current)
                            val raw = if (gen is StreamingGenerator && onEvent != null) {
                                gen.stream(system, user) { delta ->
                                    if (delta.isNotEmpty()) emit(RunProgress.StepDelta(now(), stepIndex, nodeId, delta))
                                }
                            } else {
                                gen.complete(system, user)
                            }
                            raw.trim()
                        } catch (c: CancellationException) {
                            return stop("cancelled")
                        } catch (t: Throwable) {
                            emit(RunProgress.StepFailed(now(), stepIndex, nodeId, t.message ?: t::class.java.simpleName))
                            finish("error: ${t.message ?: t::class.java.simpleName}", reachedEnd = false)
                            throw t
                        }
                        val duration = now() - stepStart

                        val tokens = tokenCounter?.invoke(system, user, output)
                        if (tokens != null) {
                            totalIn += tokens.inputTokens
                            totalOut += tokens.outputTokens
                        }

                        val cost = stepCost?.costOf(current, tokens) ?: StepCost.NotMeasured
                        when (cost) {
                            is StepCost.Priced -> spendMinor += cost.minor
                            is StepCost.Unknown -> if (unknownCostReason == null) unknownCostReason = cost.reason
                            StepCost.NotMeasured -> if (unknownCostReason == null) unknownCostReason = "money was not measured for this run"
                            StepCost.Free -> Unit
                        }

                        val step = GraphStep(
                            index = stepIndex,
                            nodeId = current.id,
                            role = role,
                            model = nodeModel,
                            output = output,
                            tokensIn = tokens?.inputTokens,
                            tokensOut = tokens?.outputTokens,
                            durationMs = duration,
                            estimated = tokens?.estimated ?: true,
                            cost = cost,
                            planned = (until.isNotEmpty() && ran.add(current.id)) || current.id in rounds.planned,
                        )
                        steps += step
                        onStep?.invoke(step)
                        emit(RunProgress.StepCompleted(now(), step))
                        said.say(Heard.answer(current.id, role, output, given.keys.filter { it.isIn(output) }))
                        val off = try { course?.invoke(step) } catch (c: CancellationException) { return stop("cancelled") }
                        if (off != null) return stop("$OFF_COURSE $off")
                        last = output
                        current = advance(current)
                    }
                }
            }
            return Went.Over(reachedEnd = false)
        }

        return when (val went = walk(advance(start), emptySet())) {
            is Went.Stopped -> went.result
            is Went.Over -> if (went.reachedEnd) finish("reached end", reachedEnd = true) else finish(spent ?: "no outgoing edge", reachedEnd = false)
            is Went.To -> finish("no outgoing edge", reachedEnd = false) // never: a walk with nowhere to stop doesn't stop there
        }
    }

    /** How a walk along a part of the graph came out. */
    private sealed interface Went {
        /** It came to a place that the walk around it goes on from. */
        data class To(val node: BpmnNode) : Went
        data class Over(val reachedEnd: Boolean) : Went
        /** The whole run is over, and has been reported. */
        data class Stopped(val result: GraphRunResult) : Went
    }

    companion object {
        const val OFF_COURSE = "off course:"
        const val REFUSED = "you said no to:"
        /** Nobody could be asked whether the cloud may read what a step gave back. */
        const val KEPT_HERE = "kept on this phone:"
    }
}
