package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.common.CapabilityManifest
import dev.fonebrew.contracts.common.CapabilitySubjectKind
import dev.fonebrew.contracts.common.CapabilityVersions
import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.CancelResult
import dev.fonebrew.contracts.execution.CancellationMode
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionHandle
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionProviderDescriptor
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.contracts.execution.ExecutionRequest
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.ExecutionTargetType
import dev.fonebrew.contracts.execution.PreparedExecution
import dev.fonebrew.contracts.execution.ReconnectTokenHandle
import dev.fonebrew.contracts.execution.TerminationCause
import dev.fonebrew.domain.contracts.Digest
import dev.fonebrew.domain.runtime.OutputSpool
import dev.fonebrew.domain.runtime.termux.CancelOutcome
import dev.fonebrew.domain.runtime.termux.JobState
import dev.fonebrew.domain.runtime.termux.PollOutcome
import dev.fonebrew.domain.runtime.termux.TermuxCorrelation
import dev.fonebrew.domain.runtime.termux.TermuxJobRunner
import dev.fonebrew.domain.runtime.termux.TermuxJobSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs a command in the user's Termux as a *supervised background job* ([TermuxJobRunner]): output
 * is read live from the job's files, cancellation is a signal that is only believed once the exit
 * status is observed, and everything needed to find the run again lives in a [RunJournal] plus the
 * job directory — so after the app is killed and relaunched, [reconnect] reports what the job is
 * actually doing (running, finished with a status, or genuinely unknown) rather than the state the
 * run had when memory was last alive.
 *
 * Honesty rules (the audit's): an unreachable Termux or a lost poll is `TARGET_STATE_UNKNOWN`, never
 * "failed", while the command may still be running; a wall-clock overrun ends as `FAILED_SAFE` only
 * after the stop is confirmed; plugin-level success and the command's exit status are separate
 * channels (see TermuxPluginResult) and live in the transport.
 * No secrets are injected: a request carrying secret handles is refused in [prepare].
 */
class TermuxExecutionProvider(
    private val runner: TermuxJobRunner,
    private val readiness: () -> Readiness,
    private val journal: RunJournal,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Instant = Instant::now,
    private val architecture: () -> String = { "aarch64" },
    private val newId: () -> String = TermuxCorrelation::newId,
    private val pollMs: Long = 400,
    private val maxPollMs: Long = 2_000,
    /** Consecutive failed polls before a RUNNING run is reported as TARGET_STATE_UNKNOWN. */
    private val unreachableAfter: Int = 3,
    private val startGraceMs: Long = 30_000,
    private val cleanupAfterFinish: Boolean = true,
) : ExecutionProvider {

    sealed interface Readiness { object Ready : Readiness; data class NotReady(val why: String) : Readiness }

    override val descriptor = ExecutionProviderDescriptor(
        providerId = "termux-linux",
        supportedTargetTypes = listOf(ExecutionTargetType.LOCAL_ANDROID),
        capabilityManifest = CapabilityManifest(
            manifestId = "cap_termux-linux-provider",
            subjectKind = CapabilitySubjectKind.EXECUTION,
            supportedOperations = listOf("ONE_SHOT_COMMAND", "BUILD"),
            limits = mapOf("output" to "live, read from the job's files; bounded excerpt in receipts", "cancel" to "confirmed by exit status", "secrets" to "not supported"),
            versions = CapabilityVersions(subjectVersion = "2.0.0"),
        ),
    )

    private class Run(
        val handleId: String, val requestId: String, val targetId: String, val jobId: String, val token: String,
        val request: ExecutionRequest?, val queuedAt: Instant, val startedAt: Instant, val wallClockSeconds: Long?,
        val grantId: String?, val command: String,
    ) {
        val events = MutableSharedFlow<ExecutionEvent>(replay = 256, extraBufferCapacity = 256, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
        val spool = OutputSpool()
        @Volatile var state: ExecutionState = ExecutionState.RUNNING
        @Volatile var reason: String? = null
        @Volatile var since: Instant = startedAt
        @Volatile var lastHeartbeat: Instant = startedAt
        @Volatile var outOffset = 0L
        @Volatile var errOffset = 0L
        @Volatile var cancelRequested = false
        @Volatile var cancelConfirmed = false
        @Volatile var timedOut = false
        @Volatile var receipt: ExecutionReceipt? = null
        var monitor: Job? = null
    }

    private val prepared = ConcurrentHashMap<String, ExecutionRequest>()
    private val runs = ConcurrentHashMap<String, Run>()
    private val byToken = ConcurrentHashMap<String, String>()

    // ------------------------------------------------------------------ prepare / start

    override suspend fun prepare(request: ExecutionRequest): PreparedExecution {
        require(request.operation.command.isNotBlank()) { "Termux command must be non-blank." }
        require(request.secretHandles.isEmpty()) { "The Termux provider cannot inject secrets; remove the secret handles or run elsewhere." }
        require(request.operation.command.length + request.operation.args.sumOf { it.length } <= 64_000) { "command too large" }
        (readiness() as? Readiness.NotReady)?.let { error("Termux is not ready: ${it.why}") }
        prepared[request.id] = request
        return PreparedExecution(requestId = request.id, targetId = request.targetId, preparedAtUtc = now())
    }

    override suspend fun start(prepared: PreparedExecution): ExecutionHandle {
        val request = this.prepared.remove(prepared.requestId) ?: error("start() without prepare() for ${prepared.requestId}")
        val op = request.operation
        val spec = if (op.args.isEmpty()) TermuxJobSpec(listOf(op.command), op.workingDirectory, request.environment.envVars, shellLine = true)
        else TermuxJobSpec(listOf(op.command) + op.args, op.workingDirectory, request.environment.envVars)
        val startedAt = now()
        val run = Run(
            handleId = "exec_" + newId(), requestId = request.id, targetId = request.targetId, jobId = newId(), token = "rt_" + newId(),
            request = request, queuedAt = prepared.preparedAtUtc, startedAt = startedAt, wallClockSeconds = request.budget.wallClockSeconds,
            grantId = request.authorityGrant.grantId, command = commandLabel(op.command, op.args),
        )
        journal.put(entryOf(run))      // BEFORE launching: a crash after launch can still find the job
        runs[run.handleId] = run; byToken[run.token] = run.handleId
        when (val l = runner.launch(run.jobId, spec)) {
            TermuxJobRunner.LaunchOutcome.Launched -> startMonitor(run)
            is TermuxJobRunner.LaunchOutcome.NotLaunched -> conclude(run, RunSupervision.Conclusion.NotStarted(l.why))
            is TermuxJobRunner.LaunchOutcome.Unknown -> { run.reason = "Termux gave no answer to the launch request (${l.why}); checking whether the job started"; startMonitor(run) }
        }
        return handleOf(run, reconnected = false)
    }

    // ------------------------------------------------------------------ observe / cancel / reconnect

    override fun observe(handle: ExecutionHandle): Flow<ExecutionEvent> = flow {
        val run = runs[handle.handleId] ?: restore(handle.handleId)?.let { runs[it.handleId] } ?: return@flow
        emit(ExecutionEvent.StateChanged(run.handleId, run.since, run.state, run.reason))
        run.receipt?.let { emit(ExecutionEvent.ReceiptReady(run.handleId, run.since, it)); return@flow }
        // the shared flow replays recent events, so a late collector still sees the receipt
        emitAll(run.events.transformWhile { emit(it); it !is ExecutionEvent.ReceiptReady })
    }

    override suspend fun cancel(handle: ExecutionHandle, mode: CancelMode): CancelResult {
        val run = runs[handle.handleId] ?: restore(handle.handleId)?.let { runs[it.handleId] }
            ?: return CancelResult(false, "no such run", ExecutionState.TARGET_STATE_UNKNOWN)
        if (run.receipt != null) return CancelResult(false, "the run had already finished (${run.state})", run.state)
        run.cancelRequested = true
        val outcome = runner.cancel(run.jobId, graceSeconds = if (mode == CancelMode.FORCEFUL) 0 else 5)
        // the supervisor may have seen the exit and concluded (and cleaned up) while the cancel script was still waiting
        if (run.receipt != null && run.state == ExecutionState.CANCELLED) return CancelResult(true, "the command was signalled and its exit was observed", ExecutionState.CANCELLED)
        return when (outcome) {
            CancelOutcome.CONFIRMED -> { run.cancelConfirmed = true; CancelResult(true, "the command was signalled and its exit was observed", ExecutionState.CANCELLED) }
            CancelOutcome.ALREADY_EXITED -> CancelResult(true, "the command had already exited", run.state.takeIf { run.receipt != null } ?: ExecutionState.RUNNING)
            CancelOutcome.UNCONFIRMED -> CancelResult(true, "the stop signal was sent but the command has not been seen to exit; its state is unconfirmed", ExecutionState.TARGET_STATE_UNKNOWN)
            CancelOutcome.UNREACHABLE -> { run.cancelRequested = false; CancelResult(false, "Termux could not be reached, so nothing is known to have stopped", ExecutionState.TARGET_STATE_UNKNOWN) }
        }
    }

    /** Current truth for a run this provider issued: in memory if we still have it, else rebuilt from the journal and the job's files. */
    override suspend fun reconnect(token: ReconnectTokenHandle): ExecutionHandle? {
        val inMemory = byToken[token.token]?.let { runs[it] }
        if (inMemory != null) return handleOf(inMemory, reconnected = true)
        val entry = journal.byToken(token.token) ?: return null
        if (entry.finalState != null) return handleOfEntry(entry)
        val run = restore(entry.handleId) ?: return null
        // one synchronous look so the handle we return reflects reality now, not the pre-crash state
        when (val o = runner.poll(run.jobId, 0, 0, maxChunk = 1)) {
            is PollOutcome.Unreachable -> setState(run, ExecutionState.TARGET_STATE_UNKNOWN, "Termux could not be reached after the app restarted (${o.why}); the job may still be running")
            is PollOutcome.Polled -> when (o.poll.state) {
                JobState.MISSING -> setState(run, ExecutionState.TARGET_STATE_UNKNOWN, "the job's records are gone; its outcome cannot be established")
                else -> Unit
            }
        }
        return handleOf(run, reconnected = true)
    }

    // ------------------------------------------------------------------ the supervisor

    private fun startMonitor(run: Run) { run.monitor = scope.launch { supervise(run) } }

    private suspend fun supervise(run: Run) {
        var interval = pollMs; var failures = 0; var missingSince: Instant? = null
        while (scope.isActive && run.receipt == null) {
            when (val o = runner.poll(run.jobId, run.outOffset, run.errOffset)) {
                is PollOutcome.Unreachable -> {
                    failures++
                    if (failures >= unreachableAfter && run.state == ExecutionState.RUNNING) setState(run, ExecutionState.TARGET_STATE_UNKNOWN, "Termux stopped answering (${o.why}); the command may still be running")
                    interval = (interval * 2).coerceAtMost(maxPollMs)
                }
                is PollOutcome.Polled -> {
                    failures = 0
                    val p = o.poll
                    if (run.state == ExecutionState.TARGET_STATE_UNKNOWN && p.state == JobState.RUNNING) setState(run, ExecutionState.RUNNING, null)
                    absorb(run, p.outChunk, p.errChunk)
                    val caughtUp = run.outOffset >= p.outSize && run.errOffset >= p.errSize
                    when (p.state) {
                        JobState.STARTING -> if (Duration.between(run.startedAt, now()).toMillis() > startGraceMs) { conclude(run, RunSupervision.Conclusion.Unknown("the job was written but has not started after ${startGraceMs / 1000}s", TerminationCause.PROCESS_DEATH_UNSPECIFIED)); return }
                        JobState.RUNNING -> {
                            run.lastHeartbeat = now(); run.events.tryEmit(ExecutionEvent.HeartbeatReceived(run.handleId, run.lastHeartbeat)); missingSince = null
                            // Only a command that was seen running is stopped for having taken too long. One that ended while the
                            // app was closed, however long ago it began, ended by itself.
                            val limit = run.wallClockSeconds
                            if (limit != null && !run.timedOut && Duration.between(run.startedAt, now()).seconds >= limit) when (runner.cancel(run.jobId, graceSeconds = 3)) {
                                CancelOutcome.CONFIRMED -> run.timedOut = true
                                CancelOutcome.UNCONFIRMED -> { run.timedOut = true; setState(run, ExecutionState.TARGET_STATE_UNKNOWN, "the $limit second limit was reached but the stop could not be confirmed") }
                                CancelOutcome.ALREADY_EXITED, CancelOutcome.UNREACHABLE -> Unit
                            }
                        }
                        JobState.EXITED -> if (caughtUp) { conclude(run, concludeExit(run, p.exitCode ?: -1)); return } else { interval = 0 }
                        JobState.LOST -> if (caughtUp) { conclude(run, RunSupervision.Conclusion.Unknown("the job's processes are gone without recording an exit status (the system may have stopped Termux)", TerminationCause.SIGKILL_SUSPECTED)); return } else interval = 0
                        JobState.MISSING -> {
                            val since = missingSince ?: now().also { missingSince = it }
                            // reachable + directory absent after the launch window: the launcher never ran, so nothing ran
                            if (Duration.between(since, now()).toMillis() > 15_000 || run.reason?.startsWith("Termux gave no answer") != true) {
                                conclude(run, if (run.reason?.startsWith("Termux gave no answer") == true) RunSupervision.Conclusion.NotStarted("the launch request never reached Termux, so the command did not run")
                                else RunSupervision.Conclusion.Unknown("the job's records are gone; its outcome cannot be established")); return
                            }
                        }
                    }
                    if (p.state == JobState.RUNNING) interval = pollMs.coerceAtLeast(100)
                }
            }
            if (interval > 0) delay(interval) else interval = pollMs
        }
    }

    private fun concludeExit(run: Run, code: Int): RunSupervision.Conclusion = when {
        run.timedOut -> RunSupervision.Conclusion.TimedOut(run.wallClockSeconds ?: 0)
        run.cancelRequested && code in 129..159 -> RunSupervision.Conclusion.Cancelled(code)
        run.cancelRequested && run.cancelConfirmed -> RunSupervision.Conclusion.Cancelled(code)
        else -> RunSupervision.Conclusion.Exited(code, signalled = code in 129..159)
    }

    private fun absorb(run: Run, out: ByteArray, err: ByteArray) {
        if (out.isNotEmpty()) { run.spool.append(out); run.outOffset += out.size; run.events.tryEmit(ExecutionEvent.OutputChunk(run.handleId, now(), String(out, Charsets.UTF_8))) }
        if (err.isNotEmpty()) { run.spool.append(err); run.errOffset += err.size; run.events.tryEmit(ExecutionEvent.OutputChunk(run.handleId, now(), String(err, Charsets.UTF_8))) }
    }

    private fun setState(run: Run, s: ExecutionState, why: String?) {
        // TARGET_STATE_UNKNOWN is "terminal" in the contract's vocabulary but, for a live run, only means we lost contact: it can recover.
        if (run.receipt != null) return
        run.state = s; run.reason = why; run.since = now()
        run.events.tryEmit(ExecutionEvent.StateChanged(run.handleId, run.since, s, why))
    }

    private suspend fun conclude(run: Run, c: RunSupervision.Conclusion) {
        if (run.receipt != null) return
        val finished = now()
        val receipt = RunSupervision.receipt(
            run.request, run.requestId, run.handleId, run.targetId, "Termux Linux userspace", architecture(), c,
            run.spool.excerpt(4096), run.queuedAt, run.startedAt, finished, "termux-job", run.grantId, run.command,
        )
        run.state = c.state; run.reason = c.reason ?: run.reason; run.since = finished
        // On a full phone the note is lost, and nothing else.
        runCatching { journal.put(entryOf(run).copy(finalState = c.state.name, finalReason = c.reason, exitCode = (c as? RunSupervision.Conclusion.Exited)?.code ?: (c as? RunSupervision.Conclusion.Cancelled)?.code, finishedAtMs = finished.toEpochMilli(), excerpt = run.spool.excerpt(2048))) }
        // Publish the receipt LAST: an observer that sees it may reconnect through a fresh provider at once, and must
        // find the final state already durable in the journal (otherwise a finished run reads as 'restarted').
        run.receipt = receipt
        run.events.tryEmit(ExecutionEvent.StateChanged(run.handleId, finished, c.state, c.reason))
        run.events.tryEmit(ExecutionEvent.ReceiptReady(run.handleId, finished, receipt))
        // output is drained and the receipt is written: only now is the job directory safe to delete
        if (cleanupAfterFinish && c !is RunSupervision.Conclusion.Unknown) runCatching { runner.cleanup(run.jobId) }
    }

    // ------------------------------------------------------------------ journal <-> memory

    private fun restore(handleId: String): Run? {
        runs[handleId]?.let { return it }
        val e = journal.get(handleId) ?: return null
        if (e.finalState != null) return null
        val run = Run(e.handleId, e.requestId, e.targetId, e.jobId, e.reconnectToken, null, Instant.ofEpochMilli(e.queuedAtMs), Instant.ofEpochMilli(e.startedAtMs), e.wallClockSeconds, e.grantId, e.commandLabel)
        run.reason = "reattached after the app restarted"
        runs[run.handleId] = run; byToken[run.token] = run.handleId
        startMonitor(run)
        return run
    }

    private fun entryOf(run: Run) = RunJournalEntry(
        run.handleId, run.requestId, run.targetId, run.token, run.jobId, run.queuedAt.toEpochMilli(), run.startedAt.toEpochMilli(),
        run.wallClockSeconds, run.grantId, Digest.ofUtf8(run.command).digestHex, run.command,
    )

    private fun handleOf(run: Run, reconnected: Boolean) = RunSupervision.handle(
        run.handleId, run.request, run.requestId, run.targetId, run.state, run.reason, run.since, run.lastHeartbeat, run.token, run.startedAt,
        CancellationMode.COOPERATIVE, reconnected, now(),
    )

    private fun handleOfEntry(e: RunJournalEntry): ExecutionHandle {
        val state = runCatching { ExecutionState.valueOf(e.finalState!!) }.getOrDefault(ExecutionState.TARGET_STATE_UNKNOWN)
        val at = Instant.ofEpochMilli(e.finishedAtMs ?: e.startedAtMs)
        return RunSupervision.handle(e.handleId, null, e.requestId, e.targetId, state, e.finalReason, at, at, e.reconnectToken, Instant.ofEpochMilli(e.startedAtMs), CancellationMode.COOPERATIVE, true, now())
    }

    private fun commandLabel(cmd: String, args: List<String>) = (if (args.isEmpty()) cmd else cmd + " " + args.joinToString(" ")).take(200)
}
