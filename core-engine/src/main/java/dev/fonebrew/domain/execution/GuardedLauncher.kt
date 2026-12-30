package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.authority.AuthorityDecision
import dev.fonebrew.contracts.execution.ExecutionBudget
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionHandle
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.contracts.execution.RequestEnvironment
import dev.fonebrew.contracts.execution.SessionReauthorization
import dev.fonebrew.contracts.execution.TypedOperation
import dev.fonebrew.domain.contracts.IdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.Instant

/** Who asked for the run. Recorded in the authority audit so a human tap and an agent step are distinguishable. */
enum class LaunchSource { RUN_PANEL, TERMINAL, AGENT, LOOP }

data class LaunchRequest(
    val source: LaunchSource,
    val target: RunTarget,
    val command: String,
    val args: List<String> = emptyList(),
    /** Absolute working directory on the TARGET (this phone: a project directory; Termux: set by the project runner). */
    val workDir: String? = null,
    val env: Map<String, String> = emptyMap(),
    val wallClockSeconds: Long? = null,
    val maxOutputBytes: Long? = null,
    /** The project whose tree this runs in, for the audit trail only. */
    val projectLabel: String? = null,
) {
    init { require(command.isNotBlank()) { "empty command" } }
}

/** The authority question, asked fresh at every dispatch. Adapter over the audited authority engine. */
fun interface LaunchAuthority {
    suspend fun evaluate(requestObjectId: String, target: RunTarget, source: LaunchSource): AuthorityDecision
}

fun interface ProviderResolver { fun providerFor(target: RunTarget): ExecutionProvider? }

fun interface ReceiptSink { suspend fun persist(receipt: ExecutionReceipt) }

/** A confirmation a person gave for exactly this prompt. Only UI code that showed that prompt creates one. */
data class Confirmation(val promptRef: String)

sealed interface Preflight {
    object Allowed : Preflight
    data class NeedsConfirmation(val promptRef: String) : Preflight
    data class NeedsGrant(val reasonCode: String) : Preflight
}

sealed interface Launch {
    data class Started(val handle: ExecutionHandle, val provider: ExecutionProvider) : Launch {
        fun events(): Flow<ExecutionEvent> = provider.observe(handle)
    }
    /** Authority said no (or wants a confirmation that was not given). Nothing was started. */
    data class Refused(val why: Preflight) : Launch
    /** Authority allowed it but there is nothing to run it on right now (no token, Termux not ready, ...). Nothing was started. */
    data class Unavailable(val reason: String) : Launch
}

/**
 * THE one way a command starts, whoever asks — the Develop Run panel, a terminal command, an agent
 * tool call or a Loop step. Authority is evaluated here, at dispatch, against the live grant store:
 * a caller cannot supply a grant id, replay an old decision or skip the check by holding a handle.
 * A watched target (one whose grant demands confirmation) starts only with a [Confirmation] for the
 * very prompt the engine just issued; an agent/loop caller that cannot show a prompt simply gets
 * [Launch.Refused]. Every terminal receipt is persisted by the launcher itself, whether or not the
 * caller keeps listening.
 */
class GuardedLauncher(
    private val authority: LaunchAuthority,
    private val providers: ProviderResolver,
    private val receipts: ReceiptSink,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Instant = Instant::now,
) {
    /** What would happen if this were launched now — for showing a prompt BEFORE asking. Not a permit. */
    suspend fun preflight(req: LaunchRequest): Preflight = classify(authority.evaluate(objectId(req), req.target, req.source)).first

    suspend fun launch(req: LaunchRequest, confirmation: Confirmation? = null): Launch {
        // It is written down before anything runs. Where that can't be done, nothing runs.
        val (pre, grantId) = try { classify(authority.evaluate(objectId(req), req.target, req.source)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return Launch.Unavailable(dev.fonebrew.domain.net.Trouble.of(e, "Your permission couldn't be looked up. Try again.")) }
        when (pre) {
            Preflight.Allowed -> Unit
            is Preflight.NeedsConfirmation -> if (confirmation?.promptRef != pre.promptRef) return Launch.Refused(pre)
            is Preflight.NeedsGrant -> return Launch.Refused(pre)
        }
        val provider = providers.providerFor(req.target) ?: return Launch.Unavailable("Nothing is configured to run on ${req.target.label}.")
        val request = RunRequestFactory.build(req.target, req.command, grantId!!, now = now).let {
            it.copy(
                operation = TypedOperation(it.operation.operationClass, req.command, req.args, req.workDir),
                environment = RequestEnvironment(req.env),
                budget = ExecutionBudget(SessionReauthorization(maxOf(3600L, req.wallClockSeconds ?: 0L), false), wallClockSeconds = req.wallClockSeconds, maxOutputBytes = req.maxOutputBytes),
            )
        }
        return try {
            val handle = provider.start(provider.prepare(request))
            // the launcher records the receipt itself: a caller that stops listening cannot lose it
            scope.launch { provider.observe(handle).collect { if (it is ExecutionEvent.ReceiptReady) runCatching { receipts.persist(it.receipt) } } }
            Launch.Started(handle, provider)
        } catch (e: IllegalStateException) {
            Launch.Unavailable(e.message ?: "the runtime is not ready")
        } catch (e: IllegalArgumentException) {
            Launch.Unavailable(e.message ?: "the request was refused by the runtime")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            // A machine that is off, or doesn't let you in, is an answer and not the end of the app.
            Launch.Unavailable(dev.fonebrew.domain.net.Trouble.of(e, "${req.target.label} can't be reached. Try again."))
        }
    }

    private fun objectId(req: LaunchRequest) = "launch:${req.source.name.lowercase()}:${IdGenerator.generate()}"

    private fun classify(d: AuthorityDecision): Pair<Preflight, String?> = when (val u = RunAuthorityGate.classify(d)) {
        is RunAuthorityUiState.Allowed -> Preflight.Allowed to u.grantId
        is RunAuthorityUiState.NeedsConfirmation -> Preflight.NeedsConfirmation(u.promptRef) to u.grantId
        is RunAuthorityUiState.NeedsGrant -> Preflight.NeedsGrant(u.reasonCode) to null
    }
}
