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
import dev.fonebrew.domain.contracts.IdGenerator
import dev.fonebrew.domain.runtime.OutputSpool
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Runs a command with THIS app's own authority, in a directory it is allowed to touch (the
 * `LOCAL_ANDROID` target). On a phone that means the system shell (`/system/bin/sh`) and whatever
 * the OS ships — it is not a Linux userland (that is the Termux provider's job), and W^X means no
 * downloaded binary can run from app storage.
 *
 * What changed from the first version, each item an audit row:
 *  - the shell is chosen by [shell] (`/system/bin/sh` on Android; the old `/bin/sh` does not exist there);
 *  - output is DRAINED WHILE THE PROCESS RUNS by a reader thread into a bounded [OutputSpool] — waiting
 *    for exit before reading deadlocks as soon as the pipe fills, and reading it all into a string is
 *    not a memory bound;
 *  - arguments travel as argv (`"$@"`), never joined into a shell line; a lone command string is the
 *    user's own shell line and runs as one;
 *  - cancellation sends TERM (then KILL for FORCEFUL, or if TERM is ignored) and is reported
 *    `CANCELLED` only if the exit was OBSERVED, else `TARGET_STATE_UNKNOWN`;
 *  - a wall-clock overrun or output-limit overrun stops the process and ends `FAILED_SAFE` only once the
 *    stop is observed;
 *  - supervision runs on its own thread from [start] (state does not depend on anyone calling [observe]),
 *    a late [observe] replays, and [reconnect] reports the CURRENT state. A run that was in flight when the
 *    app process died cannot be re-attached (its process died with the app): with a [journal] that is
 *    reported as `TARGET_STATE_UNKNOWN`, honestly, instead of success or failure.
 * [allowedRoots] confines the working directory (canonical paths, so a symlink cannot escape); empty = unconfined (tests).
 */
class LocalProcessExecutionProvider(
    private val idGenerator: () -> String = { "exec_" + IdGenerator.generate() },
    private val now: () -> Instant = Instant::now,
    private val shell: String = defaultShell(),
    private val allowedRoots: List<File> = emptyList(),
    private val journal: RunJournal? = null,
    private val spillDir: File? = null,
) : ExecutionProvider {

    override val descriptor = ExecutionProviderDescriptor(
        providerId = "local-process",
        supportedTargetTypes = listOf(ExecutionTargetType.LOCAL_ANDROID),
        capabilityManifest = CapabilityManifest(
            manifestId = "cap_local-process-provider",
            subjectKind = CapabilitySubjectKind.EXECUTION,
            supportedOperations = listOf("ONE_SHOT_COMMAND"),
            limits = mapOf("shell" to shell, "output" to "drained live; bounded excerpt", "cancel" to "confirmed by observed exit"),
            versions = CapabilityVersions(subjectVersion = "2.0.0"),
        ),
    )

    private class Run(
        val handleId: String, val request: ExecutionRequest, val process: Process, val token: String,
        val queuedAt: Instant, val startedAt: Instant, val spool: OutputSpool, val command: String,
    ) {
        val events = MutableSharedFlow<ExecutionEvent>(replay = 256, extraBufferCapacity = 256, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
        @Volatile var state: ExecutionState = ExecutionState.RUNNING
        @Volatile var reason: String? = null
        @Volatile var since: Instant = startedAt
        @Volatile var cancelRequested = false
        @Volatile var overrun: String? = null
        @Volatile var receipt: ExecutionReceipt? = null
    }

    private val prepared = ConcurrentHashMap<String, ExecutionRequest>()
    private val runs = ConcurrentHashMap<String, Run>()
    private val byToken = ConcurrentHashMap<String, String>()

    override suspend fun prepare(request: ExecutionRequest): PreparedExecution {
        require(request.operation.command.isNotBlank()) { "LocalProcessExecutionProvider.prepare: empty command." }
        require(request.secretHandles.isEmpty()) { "The local process provider cannot inject secrets." }
        request.operation.workingDirectory?.let { dir ->
            val f = File(dir)
            require(f.isDirectory) { "working directory does not exist: $dir" }
            require(allowedRoots.isEmpty() || allowedRoots.any { within(f, it) }) { "working directory is outside the directories this app may run commands in" }
        }
        request.environment.envVars.keys.forEach { require(Regex("[A-Za-z_][A-Za-z0-9_]{0,63}").matches(it)) { "invalid environment variable name" } }
        prepared[request.id] = request
        return PreparedExecution(requestId = request.id, targetId = request.targetId, preparedAtUtc = now())
    }

    override suspend fun start(prepared: PreparedExecution): ExecutionHandle {
        val request = this.prepared.remove(prepared.requestId) ?: error("LocalProcessExecutionProvider.start: no prepare()d request for id '${prepared.requestId}' -- prepare() must run first.")
        val op = request.operation
        val argv = if (op.args.isEmpty()) listOf(shell, "-c", WRAP, "fb", shell, "-c", op.command) else listOf(shell, "-c", WRAP, "fb", op.command) + op.args
        val pb = ProcessBuilder(argv).redirectErrorStream(true)
        op.workingDirectory?.let { pb.directory(File(it)) }
        pb.environment().putAll(request.environment.envVars)
        val startedAt = now()
        val process = pb.start()
        process.outputStream.close()          // no stdin: a command that reads input sees EOF instead of hanging
        val handleId = idGenerator()
        val spillFile = spillDir?.let { it.mkdirs(); File(it, "$handleId.log") }
        val spool = OutputSpool(spill = spillFile?.outputStream()?.buffered(), spillLimit = 8L * 1024 * 1024)
        val run = Run(handleId, request, process, "rt_" + IdGenerator.generate(), prepared.preparedAtUtc, startedAt, spool, (if (op.args.isEmpty()) op.command else op.command + " " + op.args.joinToString(" ")).take(200))
        runs[handleId] = run; byToken[run.token] = handleId
        runCatching { journal?.put(entry(run)) } // the command runs already; only the note of it is lost
        startReader(run); startSupervisor(run)
        return handleOf(run, reconnected = false)
    }

    private fun startReader(run: Run) = Thread({
        val buf = ByteArray(8192)
        try {
            run.process.inputStream.use { ins ->
                while (true) {
                    val n = ins.read(buf); if (n < 0) break
                    run.spool.append(buf, 0, n)
                    run.events.tryEmit(ExecutionEvent.OutputChunk(run.handleId, now(), String(buf, 0, n, Charsets.UTF_8)))
                    val max = run.request.budget.maxOutputBytes
                    if (max != null && run.spool.totalBytes > max && run.overrun == null) { run.overrun = "printed more than the $max byte output limit"; run.process.destroy() }
                }
            }
        } catch (_: java.io.IOException) { /* process gone */ }
    }, "local-run-reader-${run.handleId}").apply { isDaemon = true }.also { it.start() }.also { readers[run.handleId] = it }

    private val readers = ConcurrentHashMap<String, Thread>()

    private fun startSupervisor(run: Run) = Thread({
        val limit = run.request.budget.wallClockSeconds
        var timedOut = false
        while (true) {
            val wait = if (limit == null || timedOut) 250L else (limit * 1000 - Duration.between(run.startedAt, now()).toMillis()).coerceIn(1L, 250L)
            if (run.process.waitFor(wait, TimeUnit.MILLISECONDS)) break
            run.events.tryEmit(ExecutionEvent.HeartbeatReceived(run.handleId, now()))
            if (limit != null && !timedOut && Duration.between(run.startedAt, now()).seconds >= limit) {
                timedOut = true; run.overrun = "stopped after exceeding the $limit second limit"
                run.process.destroy()
                if (!run.process.waitFor(2, TimeUnit.SECONDS)) run.process.destroyForcibly()
            }
        }
        readers[run.handleId]?.join(2_000)        // let the reader finish draining what the process printed
        val code = run.process.exitValue()
        val c: RunSupervision.Conclusion = when {
            run.overrun != null -> overrunConclusion(run, limit)
            run.cancelRequested -> RunSupervision.Conclusion.Cancelled(code)
            else -> RunSupervision.Conclusion.Exited(code, signalled = code in 129..159)
        }
        conclude(run, c)
    }, "local-run-supervisor-${run.handleId}").apply { isDaemon = true }.start()

    private fun overrunConclusion(run: Run, limit: Long?): RunSupervision.Conclusion =
        if (limit != null && run.overrun!!.contains("second limit")) RunSupervision.Conclusion.TimedOut(limit) else RunSupervision.Conclusion.LimitExceeded(run.overrun!!)

    private fun conclude(run: Run, c: RunSupervision.Conclusion) {
        if (run.receipt != null) return
        val finished = now()
        val receipt = RunSupervision.receipt(
            run.request, run.request.id, run.handleId, run.request.targetId, "This phone (app sandbox)", System.getProperty("os.arch") ?: "unknown", c,
            run.spool.excerpt(4096), run.queuedAt, run.startedAt, finished, "local-process", run.request.authorityGrant.grantId, run.command,
        )
        run.state = c.state; run.reason = c.reason; run.since = finished
        // On a full phone the note is lost, and nothing else.
        runCatching { journal?.put(entry(run).copy(finalState = c.state.name, finalReason = c.reason, exitCode = (c as? RunSupervision.Conclusion.Exited)?.code, finishedAtMs = finished.toEpochMilli(), excerpt = run.spool.excerpt(2048))) }
        // Publish the receipt LAST: an observer that sees it may reconnect through a fresh provider at once, and must
        // find the final state already durable in the journal (otherwise a finished run reads as 'restarted').
        run.receipt = receipt
        run.events.tryEmit(ExecutionEvent.StateChanged(run.handleId, finished, c.state, c.reason))
        run.events.tryEmit(ExecutionEvent.ReceiptReady(run.handleId, finished, receipt))
    }

    override fun observe(handle: ExecutionHandle): Flow<ExecutionEvent> = flow {
        val run = runs[handle.handleId] ?: return@flow
        emit(ExecutionEvent.StateChanged(run.handleId, run.since, run.state, run.reason))
        run.receipt?.let {
            // A run that finished before anyone attached still owes the observer what it printed: the output was
            // drained into the replay buffer (the reader is joined before the receipt exists, so nothing is in
            // flight). Without this a fast command observed late reported success with an empty log. A very
            // large output has lost its oldest chunks to the bounded buffer; the receipt excerpt says so.
            run.events.replayCache.filterIsInstance<ExecutionEvent.OutputChunk>().forEach { chunk -> emit(chunk) }
            emit(ExecutionEvent.ReceiptReady(run.handleId, run.since, it)); return@flow
        }
        emitAll(run.events.transformWhile { emit(it); it !is ExecutionEvent.ReceiptReady })
    }

    override suspend fun cancel(handle: ExecutionHandle, mode: CancelMode): CancelResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val run = runs[handle.handleId] ?: return@withContext CancelResult(false, "no such run", ExecutionState.TARGET_STATE_UNKNOWN)
        if (run.receipt != null) return@withContext CancelResult(false, "the run had already finished (${run.state})", run.state)
        run.cancelRequested = true
        if (mode == CancelMode.FORCEFUL) run.process.destroyForcibly() else run.process.destroy()
        var stopped = run.process.waitFor(2, TimeUnit.SECONDS)
        if (!stopped && mode == CancelMode.COOPERATIVE) { run.process.destroyForcibly(); stopped = run.process.waitFor(2, TimeUnit.SECONDS) }
        if (stopped) {
            // let the supervisor conclude so the receipt exists before we answer
            val end = System.currentTimeMillis() + 2_000
            while (run.receipt == null && System.currentTimeMillis() < end) Thread.sleep(10)
            CancelResult(true, "the process was signalled and its exit was observed (mode=$mode)", ExecutionState.CANCELLED)
        } else CancelResult(true, "the stop signal was sent but the process has not been seen to exit; its state is unconfirmed", ExecutionState.TARGET_STATE_UNKNOWN)
    }

    override suspend fun reconnect(token: ReconnectTokenHandle): ExecutionHandle? {
        byToken[token.token]?.let { runs[it] }?.let { return handleOf(it, reconnected = true) }
        val notes = journal ?: return null
        val e = notes.byToken(token.token) ?: return null
        val at = Instant.ofEpochMilli(e.finishedAtMs ?: e.startedAtMs)
        val (state, reason) = when (val fs = e.finalState) {
            null -> ExecutionState.TARGET_STATE_UNKNOWN to "the app was restarted while this command was running; a command started from the app does not survive that, and its outcome was not recorded"
            else -> (runCatching { ExecutionState.valueOf(fs) }.getOrDefault(ExecutionState.TARGET_STATE_UNKNOWN)) to e.finalReason
        }
        if (e.finalState == null) runCatching { notes.put(e.copy(finalState = state.name, finalReason = reason, finishedAtMs = now().toEpochMilli())) }
        return RunSupervision.handle(e.handleId, null, e.requestId, e.targetId, state, reason, at, at, e.reconnectToken, Instant.ofEpochMilli(e.startedAtMs), CancellationMode.COOPERATIVE, true, now())
    }

    private fun handleOf(run: Run, reconnected: Boolean) = RunSupervision.handle(
        run.handleId, run.request, run.request.id, run.request.targetId, run.state, run.reason, run.since, now(), run.token, run.startedAt, CancellationMode.COOPERATIVE, reconnected, now(),
    )

    private fun entry(run: Run) = RunJournalEntry(
        run.handleId, run.request.id, run.request.targetId, run.token, run.handleId, run.queuedAt.toEpochMilli(), run.startedAt.toEpochMilli(),
        run.request.budget.wallClockSeconds, run.request.authorityGrant.grantId, Digest.ofUtf8(run.command).digestHex, run.command,
    )

    companion object {
        /**
         * Runs its arguments as a background child and forwards TERM/INT to it, so cancelling the
         * wrapper stops the command (and the wrapper reports the command's own exit status).
         */
        const val WRAP = "\"\$@\" & c=\$!; trap 'kill -TERM \"\$c\" 2>/dev/null' TERM INT; while :; do wait \"\$c\"; rc=\$?; kill -0 \"\$c\" 2>/dev/null || break; done; exit \"\$rc\""

        /** Android ships the system shell at `/system/bin/sh`; hosts have `/bin/sh`. */
        fun defaultShell(): String = listOf("/system/bin/sh", "/bin/sh").firstOrNull { File(it).canExecute() } ?: "/system/bin/sh"

        private fun within(dir: File, root: File): Boolean = try {
            val d = dir.canonicalFile; val r = root.canonicalFile
            d == r || d.path.startsWith(r.path + File.separator)
        } catch (_: java.io.IOException) { false }
    }
}
