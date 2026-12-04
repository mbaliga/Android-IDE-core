package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.execution.CancellationMode
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionHandle
import dev.fonebrew.contracts.execution.ExecutionLogs
import dev.fonebrew.contracts.execution.ExecutionProvenance
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.contracts.execution.ExecutionRequest
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.ExecutionTargetType
import dev.fonebrew.contracts.execution.Heartbeat
import dev.fonebrew.contracts.execution.ReceiptVerification
import dev.fonebrew.contracts.execution.ReconnectAttempt
import dev.fonebrew.contracts.execution.ReconnectOutcome
import dev.fonebrew.contracts.execution.ReconnectToken
import dev.fonebrew.contracts.execution.ResourceSummary
import dev.fonebrew.contracts.execution.TargetSnapshot
import dev.fonebrew.contracts.execution.TargetTrust
import dev.fonebrew.contracts.execution.TerminationCause
import dev.fonebrew.contracts.execution.Timings
import dev.fonebrew.contracts.execution.VerificationState
import dev.fonebrew.domain.contracts.Digest
import dev.fonebrew.domain.contracts.IdGenerator
import java.time.Duration
import java.time.Instant

/**
 * Shared pieces of "supervised execution" for the on-phone providers: how a finished (or lost)
 * run becomes an [ExecutionState] + [ExecutionReceipt], and how a handle describes the run RIGHT NOW.
 * The rules are the honesty rules from the audit: a timeout or an unreachable runner is never
 * called a failure while the command may still be running; cancellation is `CANCELLED` only when
 * the stop was observed; and a handle returned by reconnect reports the current state, not the one
 * the run started in.
 */
object RunSupervision {
    private val REASON_REQUIRED = setOf(ExecutionState.FAILED_SAFE, ExecutionState.FAILED_SIDE_EFFECTS_POSSIBLE, ExecutionState.TARGET_STATE_UNKNOWN, ExecutionState.CANCELLED, ExecutionState.WAITING_USER)

    /** What we concluded about how a run ended. */
    sealed interface Conclusion {
        val state: ExecutionState
        val exit: ExecutionExitState
        val cause: TerminationCause
        val reason: String?

        data class Exited(val code: Int, val signalled: Boolean = false) : Conclusion {
            override val state get() = if (code == 0) ExecutionState.SUCCEEDED_UNVERIFIED else ExecutionState.FAILED_SAFE
            override val exit get() = if (code == 0) ExecutionExitState.SUCCEEDED_UNVERIFIED else ExecutionExitState.FAILED_SAFE
            override val cause get() = TerminationCause.NORMAL
            override val reason get() = if (code == 0) null else if (signalled) "the command was terminated by a signal (exit $code)" else "the command exited with status $code"
        }
        /** The stop was OBSERVED (exit status recorded) after a cancel request. */
        data class Cancelled(val code: Int?) : Conclusion {
            override val state get() = ExecutionState.CANCELLED
            override val exit get() = ExecutionExitState.CANCELLED
            override val cause get() = TerminationCause.USER_CANCELLED
            override val reason get() = "cancelled by the user; the command was confirmed stopped" + (code?.let { " (exit $it)" } ?: "")
        }
        /** We were told to stop it because it overran its budget, and the stop was observed. */
        data class TimedOut(val limitSeconds: Long) : Conclusion {
            override val state get() = ExecutionState.FAILED_SAFE
            override val exit get() = ExecutionExitState.FAILED_SAFE
            override val cause get() = TerminationCause.NORMAL
            override val reason get() = "stopped after exceeding the $limitSeconds second limit; the command was confirmed stopped"
        }
        /** A limit other than time (output size) was exceeded; the stop was observed. */
        data class LimitExceeded(val what: String) : Conclusion {
            override val state get() = ExecutionState.FAILED_SAFE
            override val exit get() = ExecutionExitState.FAILED_SAFE
            override val cause get() = TerminationCause.NORMAL
            override val reason get() = "$what; the command was confirmed stopped"
        }
        /** Contact or evidence was lost: nothing is claimed about whether it ran, finished or is still running. */
        data class Unknown(override val reason: String, override val cause: TerminationCause = TerminationCause.RECONNECT_UNKNOWN) : Conclusion {
            override val state get() = ExecutionState.TARGET_STATE_UNKNOWN
            override val exit get() = ExecutionExitState.TARGET_STATE_UNKNOWN
        }
        /** The command was never started (so nothing ran). */
        data class NotStarted(override val reason: String) : Conclusion {
            override val state get() = ExecutionState.FAILED_SAFE
            override val exit get() = ExecutionExitState.FAILED_SAFE
            override val cause get() = TerminationCause.NORMAL
        }
    }

    fun handle(
        handleId: String, request: ExecutionRequest?, requestId: String, targetId: String,
        state: ExecutionState, reason: String?, since: Instant, lastHeartbeat: Instant,
        reconnectToken: String?, issuedAt: Instant, cancellation: CancellationMode,
        reconnected: Boolean = false, now: Instant = Instant.now(),
    ): ExecutionHandle = ExecutionHandle(
        handleId = handleId, requestId = requestId, targetId = targetId, state = state, enteredStateAtUtc = since,
        heartbeat = Heartbeat(heartbeatIntervalSeconds = 2, lastHeartbeatUtc = lastHeartbeat, missedConsecutive = 0),
        cancellationMode = cancellation,
        stateReason = reason ?: if (state in REASON_REQUIRED) "state is $state" else null,
        reconnectToken = reconnectToken?.let { ReconnectToken(token = it, issuedAtUtc = issuedAt) },
        reconnectAttempt = if (reconnected) ReconnectAttempt(attemptedAtUtc = now, outcome = if (state == ExecutionState.TARGET_STATE_UNKNOWN) ReconnectOutcome.UNREACHABLE_UNKNOWN else ReconnectOutcome.ESTABLISHED) else null,
    )

    fun receipt(
        request: ExecutionRequest?, requestId: String, handleId: String, targetId: String, displayName: String, arch: String,
        conclusion: Conclusion, excerpt: String, queuedAt: Instant, startedAt: Instant, finishedAt: Instant,
        source: String, grantId: String?, commandForDigest: String,
    ): ExecutionReceipt = ExecutionReceipt(
        receiptId = "rcpt_" + IdGenerator.generate(),
        requestId = requestId,
        handleId = handleId,
        targetSnapshot = TargetSnapshot(id = targetId, type = ExecutionTargetType.LOCAL_ANDROID, displayName = displayName, trust = TargetTrust.TRUSTED, arch = arch),
        revision = null,
        capsuleDigest = Digest.ofUtf8(commandForDigest),
        timings = Timings(queuedAtUtc = queuedAt, finishedAtUtc = finishedAt, startedAtUtc = startedAt),
        exitState = conclusion.exit,
        logs = ExecutionLogs(redactionApplied = false, excerpt = excerpt.take(4096)),
        resourceSummary = ResourceSummary(wallClockSecondsUsed = Duration.between(startedAt, finishedAt).toMillis() / 1000.0),
        outputs = emptyList(),
        sideEffects = emptyList(),
        verification = ReceiptVerification(state = VerificationState.NOT_PERFORMED),
        provenance = ExecutionProvenance(sourceLocation = source, projectRevision = request?.workingRevision ?: "unknown", initiatingPrincipal = grantId ?: "unknown"),
        terminationCause = conclusion.cause,
    )
}

/**
 * Durable memory of runs that were started, so a relaunched app can answer "what is job X doing?"
 * with the truth instead of the state it had when it was last in memory.
 */
interface RunJournal {
    fun put(entry: RunJournalEntry)
    fun get(handleId: String): RunJournalEntry?
    fun byToken(token: String): RunJournalEntry?
    fun remove(handleId: String)
    fun all(): List<RunJournalEntry>
}

data class RunJournalEntry(
    val handleId: String,
    val requestId: String,
    val targetId: String,
    val reconnectToken: String,
    /** Provider-private locator of the run (the Termux job id). */
    val jobId: String,
    val queuedAtMs: Long,
    val startedAtMs: Long,
    val wallClockSeconds: Long?,
    val grantId: String?,
    val commandDigest: String,
    /** Display text only (never an authority input). */
    val commandLabel: String,
    /** Null while running; the final [ExecutionState] name once concluded. */
    val finalState: String? = null,
    val finalReason: String? = null,
    val exitCode: Int? = null,
    val finishedAtMs: Long? = null,
    val excerpt: String? = null,
)
