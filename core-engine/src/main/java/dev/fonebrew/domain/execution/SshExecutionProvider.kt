package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.common.CapabilityManifest
import dev.fonebrew.contracts.common.CapabilitySubjectKind
import dev.fonebrew.contracts.common.CapabilityVersions
import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.CancelResult
import dev.fonebrew.contracts.execution.CancellationMode
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionHandle
import dev.fonebrew.contracts.execution.ExecutionLogs
import dev.fonebrew.contracts.execution.ExecutionProvenance
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionProviderDescriptor
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.contracts.execution.ExecutionRequest
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.ExecutionTargetType
import dev.fonebrew.contracts.execution.Heartbeat
import dev.fonebrew.contracts.execution.PreparedExecution
import dev.fonebrew.contracts.execution.ReceiptVerification
import dev.fonebrew.contracts.execution.ReconnectAttempt
import dev.fonebrew.contracts.execution.ReconnectOutcome
import dev.fonebrew.contracts.execution.ReconnectToken
import dev.fonebrew.contracts.execution.ReconnectTokenHandle
import dev.fonebrew.contracts.execution.ResourceSummary
import dev.fonebrew.contracts.execution.TargetSnapshot
import dev.fonebrew.contracts.execution.TargetTrust
import dev.fonebrew.contracts.execution.TerminationCause
import dev.fonebrew.contracts.execution.Timings
import dev.fonebrew.contracts.execution.VerificationState
import dev.fonebrew.domain.contracts.Digest
import dev.fonebrew.domain.contracts.IdGenerator
import dev.fonebrew.domain.remote.ExecChunk
import dev.fonebrew.domain.remote.ExecRequest
import dev.fonebrew.domain.remote.Identity
import dev.fonebrew.domain.remote.KnownHosts
import dev.fonebrew.domain.remote.RemoteHost
import dev.fonebrew.domain.remote.RemoteSessionDriver
import dev.fonebrew.domain.remote.RemoteTransport
import dev.fonebrew.domain.remote.Trust
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * The `SSH_HOST` / `RASPBERRY_PI` [ExecutionProvider] (WP-5) -- an **adapter over the already-real
 * SSH spine** (`domain/remote/RemoteSessionDriver`/`RemoteTransport`/`KnownHosts`, WP0_SURVEY.md
 * §1(h)), not a reimplementation. `RASPBERRY_PI` shares this provider with `SSH_HOST` rather than
 * getting its own class: per this codebase's existing "Arduino-via-Pi" precedent (CLAUDE.md's
 * Devices surface), a Pi target IS an SSH-reachable host -- the distinction is which
 * [ExecutionTargetType] a caller declares, not a different transport.
 *
 * Every connection goes through [RemoteSessionDriver.open]'s real trust gate
 * (`KnownHosts.classify` -> [approveTrust] for Unknown/Changed keys, silent proceed only for
 * Vetted) -- this class adds no shortcut around it. [transportFactory] produces one
 * [RemoteTransport] per execution (a fresh SSH connection per request, not a shared pool this
 * pass) via [dev.fonebrew.data.remote.SshjTransport] in production; JVM tests inject a fake
 * transport, the same pattern `domain/remote`'s own doc comments already establish
 * ("Tests drive a fake implementation, so the whole session/trust/exec flow is JVM-verifiable
 * without a socket") -- this pass does NOT have a real loopback sshd available in this sandbox
 * (checked: no `sshd` binary), so "over a loopback sshd" from the WP-5 brief is honestly not what
 * is achieved here; see the gate report.
 */
class SshExecutionProvider(
    private val transportFactory: () -> RemoteTransport,
    private val hostResolver: (targetId: String) -> RemoteHost,
    private val identityResolver: (targetId: String) -> Identity,
    initialKnownHosts: KnownHosts = KnownHosts(),
    private val approveTrust: suspend (Trust) -> Boolean = { false },
    private val idGenerator: () -> String = { "exec_" + IdGenerator.generate() },
    private val now: () -> Instant = Instant::now,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : ExecutionProvider {

    @Volatile var knownHosts: KnownHosts = initialKnownHosts
        private set

    override val descriptor = ExecutionProviderDescriptor(
        providerId = "ssh-remote",
        supportedTargetTypes = listOf(ExecutionTargetType.SSH_HOST, ExecutionTargetType.RASPBERRY_PI),
        capabilityManifest = CapabilityManifest(
            manifestId = "cap_ssh-execution-provider", subjectKind = CapabilitySubjectKind.EXECUTION,
            supportedOperations = listOf("ONE_SHOT_COMMAND"), limits = emptyMap(),
            versions = CapabilityVersions(subjectVersion = "1.0.0")
        )
    )

    private class Run(
        val requestId: String, val targetId: String, val handleId: String,
        val driver: RemoteSessionDriver, val queuedAtUtc: Instant, val startedAtUtc: Instant,
        val reconnectToken: String, val stdout: StringBuilder = StringBuilder(),
        @Volatile var state: ExecutionState = ExecutionState.RUNNING,
        @Volatile var lastHeartbeatUtc: Instant = Instant.EPOCH,
    ) {
        val events = MutableSharedFlow<ExecutionEvent>(replay = 1024, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        @Volatile var receipt: ExecutionReceipt? = null
    }

    private val preparedRequests = ConcurrentHashMap<String, ExecutionRequest>()
    private val runsByHandle = ConcurrentHashMap<String, Run>()
    private val handleByReconnectToken = ConcurrentHashMap<String, String>()

    override suspend fun prepare(request: ExecutionRequest): PreparedExecution {
        require(request.operation.command.isNotBlank()) { "SshExecutionProvider.prepare: empty command." }
        preparedRequests[request.id] = request
        return PreparedExecution(requestId = request.id, targetId = request.targetId, preparedAtUtc = now())
    }

    override suspend fun start(prepared: PreparedExecution): ExecutionHandle {
        val request = preparedRequests[prepared.requestId]
            ?: error("SshExecutionProvider.start: no prepare()d request for id '${prepared.requestId}'.")

        val handleId = idGenerator()
        val startedAt = now()
        val driver = RemoteSessionDriver(transportFactory(), knownHosts)
        val reconnectTok = "rt_" + IdGenerator.generate()
        val run = Run(
            requestId = request.id, targetId = request.targetId, handleId = handleId, driver = driver,
            queuedAtUtc = prepared.preparedAtUtc, startedAtUtc = startedAt, reconnectToken = reconnectTok, lastHeartbeatUtc = startedAt
        )
        runsByHandle[handleId] = run
        handleByReconnectToken[reconnectTok] = handleId

        val host = hostResolver(request.targetId)
        val identity = identityResolver(request.targetId)
        var met: Trust? = null
        driver.open(host, identity) { met = it; approveTrust(it) }
        knownHosts = driver.knownHosts // pick up any newly-pinned/re-pinned key from this open()

        // RemoteSessionDriver.open() throws on a real connect/auth failure (propagates naturally),
        // but a REJECTED trust decision is the one path that returns normally without reaching
        // Ready -- it just leaves the driver Closed. Must not report RUNNING for that case.
        if (driver.state !is dev.fonebrew.domain.remote.SessionState.Ready) {
            runsByHandle.remove(handleId)
            handleByReconnectToken.remove(reconnectTok)
            if (met is Trust.Changed) error("This machine shows another key than the one you trusted, so nothing was sent. Connect to it from the terminal and read the warning there before you go on.")
            error("Fonebrew doesn't know this machine's key yet. Connect to it once from the terminal, check the key, and then run it here.")
        }

        follow(run, request)
        return ExecutionHandle(
            handleId = handleId, requestId = request.id, targetId = request.targetId, state = ExecutionState.RUNNING,
            enteredStateAtUtc = startedAt,
            heartbeat = Heartbeat(heartbeatIntervalSeconds = 2, lastHeartbeatUtc = startedAt, missedConsecutive = 0),
            cancellationMode = CancellationMode.COOPERATIVE,
            reconnectToken = ReconnectToken(token = reconnectTok, issuedAtUtc = startedAt)
        )
    }

    /** The command runs once, from [start], however many look on. Each of them gets what was said before it came, too. */
    private fun follow(run: Run, request: ExecutionRequest) = scope.launch {
        fun finish(exit: ExecutionExitState, state: ExecutionState, why: String) {
            val at = now()
            run.state = state
            val receipt = buildReceipt(run, exit, at)
            run.receipt = receipt
            run.events.tryEmit(ExecutionEvent.StateChanged(run.handleId, at, state, why))
            run.events.tryEmit(ExecutionEvent.ReceiptReady(run.handleId, at, receipt))
        }
        try {
            val said = run.driver.exec(ExecRequest(command = request.operation.command, env = request.environment.envVars)) { chunk: ExecChunk ->
                val text = String(chunk.bytes)
                synchronized(run.stdout) { if (run.stdout.length < KEPT) run.stdout.append(text) }
                run.events.tryEmit(ExecutionEvent.OutputChunk(run.handleId, now(), text))
            }
            runCatching { run.driver.close() }
            when {
                said.ok -> finish(ExecutionExitState.SUCCEEDED_UNVERIFIED, ExecutionState.SUCCEEDED_UNVERIFIED, "exec exited with code 0")
                said.exitCode < 0 -> finish(ExecutionExitState.TARGET_STATE_UNKNOWN, ExecutionState.TARGET_STATE_UNKNOWN, UNSEEN)
                else -> finish(ExecutionExitState.FAILED_SAFE, ExecutionState.FAILED_SAFE, "exec exited with code ${said.exitCode}")
            }
        } catch (t: Throwable) {
            // The connection is gone, not the command: it may well go on there.
            finish(ExecutionExitState.TARGET_STATE_UNKNOWN, ExecutionState.TARGET_STATE_UNKNOWN, UNSEEN)
            runCatching { run.driver.close() }
            if (t is kotlinx.coroutines.CancellationException) throw t
        }
    }

    override fun observe(handle: ExecutionHandle): Flow<ExecutionEvent> = flow {
        val run = runsByHandle[handle.handleId] ?: return@flow
        emitAll(run.events.transformWhile { emit(it); it !is ExecutionEvent.ReceiptReady })
    }

    override suspend fun cancel(handle: ExecutionHandle, mode: CancelMode): CancelResult {
        val run = runsByHandle[handle.handleId]
            ?: return CancelResult(accepted = false, knownStoppedDescription = "no such handle", resultingState = ExecutionState.TARGET_STATE_UNKNOWN)
        run.receipt?.let { return CancelResult(accepted = false, knownStoppedDescription = "It had ended already", resultingState = run.state) }
        run.driver.close()
        return CancelResult(accepted = true, knownStoppedDescription = "The connection is closed. Whether the command stopped there isn't known", resultingState = ExecutionState.TARGET_STATE_UNKNOWN)
    }

    /**
     * FB-RAT-EXE-004: a remote SSH command's true state after a lost connection genuinely CAN be
     * unknown (unlike [LocalProcessExecutionProvider], which always has a truthful local
     * `Process.isAlive()`) -- an unrecognized token still returns `null` (no handle ever issued),
     * but a recognized token for a run whose driver session is no longer `Ready`/`Running`
     * reports `TARGET_STATE_UNKNOWN` rather than guessing success or failure.
     */
    override suspend fun reconnect(token: ReconnectTokenHandle): ExecutionHandle? {
        val handleId = handleByReconnectToken[token.token] ?: return null
        val run = runsByHandle[handleId] ?: return null
        val sessionLost = run.driver.state.let {
            it is dev.fonebrew.domain.remote.SessionState.Failed || it is dev.fonebrew.domain.remote.SessionState.Closed
        } && run.state !in setOf(ExecutionState.SUCCEEDED_UNVERIFIED, ExecutionState.FAILED_SAFE, ExecutionState.CANCELLED)

        return if (sessionLost) {
            ExecutionHandle(
                handleId = run.handleId, requestId = run.requestId, targetId = run.targetId, state = ExecutionState.TARGET_STATE_UNKNOWN,
                enteredStateAtUtc = now(), heartbeat = Heartbeat(heartbeatIntervalSeconds = 2, lastHeartbeatUtc = run.lastHeartbeatUtc),
                cancellationMode = CancellationMode.COOPERATIVE, stateReason = "SSH session lost before a terminal receipt was produced",
                reconnectToken = ReconnectToken(token = run.reconnectToken, issuedAtUtc = run.startedAtUtc),
                reconnectAttempt = ReconnectAttempt(attemptedAtUtc = now(), outcome = ReconnectOutcome.UNREACHABLE_UNKNOWN)
            )
        } else {
            ExecutionHandle(
                handleId = run.handleId, requestId = run.requestId, targetId = run.targetId, state = run.state,
                enteredStateAtUtc = run.lastHeartbeatUtc, heartbeat = Heartbeat(heartbeatIntervalSeconds = 2, lastHeartbeatUtc = run.lastHeartbeatUtc),
                cancellationMode = CancellationMode.COOPERATIVE,
                reconnectToken = ReconnectToken(token = run.reconnectToken, issuedAtUtc = run.startedAtUtc),
                reconnectAttempt = ReconnectAttempt(attemptedAtUtc = now(), outcome = ReconnectOutcome.ESTABLISHED)
            )
        }
    }

    private fun buildReceipt(run: Run, exitState: ExecutionExitState, finishedAt: Instant): ExecutionReceipt {
        val request = preparedRequests[run.requestId]
        return ExecutionReceipt(
            receiptId = "rcpt_" + IdGenerator.generate(), requestId = run.requestId, handleId = run.handleId,
            targetSnapshot = TargetSnapshot(id = run.targetId, type = ExecutionTargetType.SSH_HOST, displayName = "ssh-remote", trust = TargetTrust.TRUSTED, arch = "unknown"),
            revision = null, capsuleDigest = Digest.ofUtf8(request?.operation?.command ?: ""),
            timings = Timings(queuedAtUtc = run.queuedAtUtc, finishedAtUtc = finishedAt, startedAtUtc = run.startedAtUtc),
            exitState = exitState, logs = ExecutionLogs(redactionApplied = false, excerpt = run.stdout.toString().take(4096)),
            resourceSummary = ResourceSummary(), outputs = emptyList(), sideEffects = emptyList(),
            verification = ReceiptVerification(state = VerificationState.NOT_PERFORMED),
            provenance = ExecutionProvenance(sourceLocation = "ssh-execution-provider", projectRevision = request?.workingRevision ?: "unknown", initiatingPrincipal = request?.authorityGrant?.grantId ?: "unknown"),
            terminationCause = if (exitState == ExecutionExitState.TARGET_STATE_UNKNOWN) TerminationCause.RECONNECT_UNKNOWN else TerminationCause.NORMAL
        )
    }

    private companion object {
        const val KEPT = 200_000
        const val UNSEEN = "The connection ended before the command did, so it may still be going there"
    }
}
