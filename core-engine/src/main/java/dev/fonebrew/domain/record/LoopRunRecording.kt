package dev.fonebrew.domain.record

import dev.fonebrew.domain.loop.GraphRunResult
import dev.fonebrew.domain.loop.GraphStep
import dev.fonebrew.domain.loop.GraphRunner
import dev.fonebrew.domain.loop.ToolUse
import dev.fonebrew.domain.loop.RunConfirmation
import dev.fonebrew.domain.loop.StepCost

/** Writes a loop's run down as it goes: the answers, the tools and where they reached, and each way it took. */
class LoopRunRecording(
    private val recorder: RunRecorder,
    /** The model that ran a step, by the id the step names (null means the loop's usual one). */
    private val identify: (String?) -> ModelIdentity,
    private val currency: () -> String?,
) {
    private var written = 0
    private var ended = false

    /** The sheet the person said yes to before the first step, if the loop reaches anything. */
    fun allowed(confirmation: RunConfirmation?) {
        val c = confirmation ?: return
        for (tool in c.toolIds) recorder.record(RunEvent.Approval(tool, argsSummary = c.hosts.sorted().joinToString(", ").ifEmpty { null }, decision = ApprovalDecision.ALLOWED_FOR_RUN))
    }

    /** What was asked in the middle of the run, and the answer. */
    fun asked(use: ToolUse, yes: Boolean) = recorder.record(
        RunEvent.Approval(use.toolId, use.sideEffect.name.lowercase(), use.argsSummary, if (yes) ApprovalDecision.ALLOWED_ONCE else ApprovalDecision.REFUSED),
    )

    fun note(event: RunEvent) { recorder.record(event) }

    fun step(s: GraphStep) {
        written++
        if (s.isTool) {
            recorder.record(
                RunEvent.ToolUse(
                    step = s.index + 1, name = s.toolId!!, effect = s.sideEffect?.name?.lowercase(), arguments = s.argsSummary?.let(Words::of),
                    status = if (s.failed) ToolStatus.ERROR else ToolStatus.OK, result = Words.of(s.output), hosts = s.hosts, shortened = s.truncated, durationMs = s.durationMs,
                ),
            )
            if (s.truncated) {
                recorder.record(
                    RunEvent.ContextPart(
                        step = s.index + 1, part = "tool_result", name = s.toolId, fate = Fate.SHORTENED,
                        bytesAfter = s.output.toByteArray().size.toLong(), why = "over the size one result may take",
                    ),
                )
            }
            return
        }
        val m = identify(s.model)
        recorder.record(
            RunEvent.ModelTurn(
                step = s.index + 1, role = s.role, model = m.model, provider = m.provider, place = m.place, host = m.host,
                inputTokens = s.tokensIn, outputTokens = s.tokensOut,
                tokens = when {
                    s.tokensIn == null -> TokenSource.UNKNOWN
                    !s.estimated -> TokenSource.REPORTED
                    m.place == Place.DEVICE -> TokenSource.COUNTED
                    else -> TokenSource.ESTIMATED
                },
                cost = when (val c = s.cost) {
                    StepCost.Free -> Cost.FREE
                    is StepCost.Priced -> Cost(CostSource.PRICE_LIST, c.minor, currency())
                    is StepCost.Unknown, StepCost.NotMeasured -> if (m.place == Place.DEVICE) Cost.FREE else Cost.UNKNOWN
                },
                durationMs = s.durationMs, output = Words.of(s.output),
            ),
        )
    }

    fun finish(result: GraphRunResult) {
        // The runner reports each step as it ends, but the last one of a failed run only in the result.
        result.steps.drop(written).forEach(::step)
        for (d in result.gatewayDecisions) recorder.record(RunEvent.Choice("the way on from ${d.nodeId}", d.edgeId, "the loop", reason = Words.of(d.reason)))
        val why = result.stoppedBecause
        end(
            when {
                result.reachedEnd -> "finished"
                why == "cancelled" || why.startsWith(GraphRunner.REFUSED) || why.startsWith(GraphRunner.KEPT_HERE) -> "stopped"
                why.startsWith(GraphRunner.OFF_COURSE) -> "limit"
                why.startsWith("error") || why.startsWith("tool error") -> "error"
                LIMIT.containsMatchIn(why) -> "limit"
                else -> "error"
            },
            why.takeIf { !result.reachedEnd },
        )
    }

    fun failed(why: String?) = end("error", why)
    fun stopped() = end("stopped", null)

    private fun end(reason: String, detail: String?) {
        if (ended) return
        ended = true
        recorder.record(RunEvent.Ended(reason, detail = detail?.let(Words::of)))
    }

    private companion object { val LIMIT = Regex("cap|budget|limit", RegexOption.IGNORE_CASE) }
}
