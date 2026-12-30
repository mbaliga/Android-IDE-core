package dev.fonebrew.domain.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Every cap the session loop enforces. The step cap is user-visible and clamped to
 * [HARD_MAX_STEPS] no matter what a caller passes. Defaults are conservative starting points, not
 * measurements; the owner tunes them against real models.
 */
data class AgentBudgets(
    val maxSteps: Int = DEFAULT_STEPS,
    /** Malformed or unknown calls tolerated one after another; a call that works starts the count again. */
    val maxMalformed: Int = 3,
    val maxStepOutputBytes: Int = 24_000,
    val maxStepOutputTokens: Int = 4_000,
    /** Sum of known input+output tokens over all steps (steps with unknown usage add nothing). */
    val maxTotalTokens: Long = 300_000,
    /** Total bytes of seed context plus tool results fed to the model. */
    val maxContextBytes: Int = 300_000,
    val maxResultBytes: Int = 16_000,
    val maxFileBytes: Int = 200_000,
    val maxProposedFiles: Int = 20,
    val maxProposedBytes: Int = 400_000,
    /** Most money the run may spend, in the person's smallest currency unit; null sets no limit. */
    val maxSpendMinor: Long? = null,
    /** Longest the run may take; null sets no limit. */
    val maxWallMs: Long? = null,
    /** Most characters the model is given at once. Older results make room; see [AgentMemory]. */
    val maxPromptChars: Int = Int.MAX_VALUE,
) {
    /** The step cap actually used: at least 1, never above [HARD_MAX_STEPS]. */
    val effectiveSteps: Int get() = maxSteps.coerceIn(1, HARD_MAX_STEPS)

    /**
     * The same limits, made to fit a model that can hold [contextWindow] tokens. Code takes about three
     * characters to a token, so this leaves room rather than running into the model's own cut-off.
     */
    fun fitting(contextWindow: Int): AgentBudgets {
        if (contextWindow <= 0) return this
        val answer = minOf(maxStepOutputTokens, contextWindow / 4)
        val prompt = ((contextWindow - answer).toLong() * 3).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return copy(maxStepOutputTokens = answer, maxPromptChars = minOf(maxPromptChars, prompt), maxResultBytes = minOf(maxResultBytes, prompt / 3))
    }

    companion object {
        const val DEFAULT_STEPS = 12
        /** Changing, testing and fixing takes more turns than reading and proposing. */
        const val DEFAULT_WORK_STEPS = 24
        const val HARD_MAX_STEPS = 60
        /** Tool calls executed per model turn; extra calls in one turn are refused, not run. */
        const val MAX_CALLS_PER_STEP = 4
    }
}

/** Why a run ended. Always stated in the log. */
enum class StopReason(val glyph: String, val label: String) {
    FINISHED("✓", "Agent finished"),
    STEP_LIMIT("■", "Step limit reached"),
    TOKEN_LIMIT("■", "Token budget reached"),
    BYTE_LIMIT("■", "Context byte budget reached"),
    MALFORMED_LIMIT("■", "Too many malformed tool calls"),
    CANCELLED("⊘", "Stopped by you"),
    ENGINE_ERROR("✗", "Model call failed"),
    SPEND_LIMIT("■", "Spending limit reached"),
    /** A money limit is set and a call's price isn't known, so the limit can't be kept. */
    PRICE_UNKNOWN("■", "Stopped because the price isn't known"),
    TIME_LIMIT("■", "Time limit reached"),
    OFF_COURSE("■", "Stopped because it left its course"),
}

/** Set when the person stops the run. Looked at between steps and calls, and it ends a wait for the model at once. */
class CancelToken {
    private val stopped = CompletableDeferred<Unit>()
    val isCancelled: Boolean get() = stopped.isCompleted
    fun cancel() { stopped.complete(Unit) }

    /**
     * Does [work] until it is done or the person stops the run, whichever is first. A model that says nothing
     * would otherwise never notice, since nothing comes in on which to look. What [work] throws is thrown here.
     */
    suspend fun untilStopped(work: suspend () -> Unit) {
        if (isCancelled) return
        coroutineScope {
            val doing = launch { work() }
            val watching = launch { stopped.await(); doing.cancel() }
            doing.join()
            watching.cancel()
        }
    }
}

data class AgentMessage(val role: dev.fonebrew.domain.Role, val text: String)

data class TurnLimits(
    val maxOutputBytes: Int,
    val maxOutputTokens: Int,
    /** The answer ends with the first finished block. */
    val oneCall: Boolean = false,
    /** What the answer has to fit, for an engine that can hold a model to it; see [ToolGrammar]. */
    val grammar: String? = null,
    /** The model just did the same thing again, so the next answer should be allowed to differ more. */
    val shakeUp: Boolean = false,
)

/** Token figures for one model call. [estimated] true = tokenizer counts, not provider-reported.
 *  [costMinor] null = unknown (never shown as zero); 0 = on-device. */
data class TurnUsage(val inputTokens: Long, val outputTokens: Long, val estimated: Boolean, val costMinor: Long?)

/** [ranOn]: the model was saying one thing over and over, so it was stopped and [text] ends there. */
data class TurnReply(val text: String, val usage: TurnUsage? = null, val ranOn: Boolean = false)

/** The only model seam: given the transcript so far, produce the model's next turn. */
fun interface AgentTurnSource {
    suspend fun next(messages: List<AgentMessage>, limits: TurnLimits): TurnReply
}
