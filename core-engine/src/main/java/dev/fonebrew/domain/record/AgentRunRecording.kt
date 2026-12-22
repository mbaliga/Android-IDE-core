package dev.fonebrew.domain.record

import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CallStatus
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.SessionOutcome
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.diff.ChangeOp
import dev.fonebrew.domain.diff.ChangeSet

/** The model behind a run, as a record names it. */
data class ModelIdentity(val model: String, val provider: String?, val place: Place, val host: String? = null)

/**
 * Stands between the agent's loop and whoever is watching it, and writes down what goes past. A step is
 * written in the order it happened: the answer, who allowed what, the tools, and what of their results the
 * model got to see.
 */
class AgentRunRecording(
    private val recorder: RunRecorder,
    private val model: ModelIdentity,
    private val currency: () -> String?,
    private val watching: AgentObserver,
    private val clock: () -> Long = System::currentTimeMillis,
    /** A tool's effect by its name, from the registry the run uses. */
    private val effectOf: (String) -> String? = { null },
) : AgentObserver {
    private var startedAt = clock()
    private val shown = ArrayList<RunEvent>()

    override fun onStepStart(number: Int) {
        startedAt = clock()
        shown.clear()
        watching.onStepStart(number)
    }

    override fun onEvent(event: RunEvent) {
        when (event) {
            is RunEvent.ModelTurn -> recorder.record(answered(event))
            // Told after the tools they come from, though both are only known once the step is over.
            is RunEvent.ContextPart -> shown += event.copy(at = event.at ?: clock())
            else -> recorder.record(event)
        }
        watching.onEvent(event)
    }

    private fun answered(t: RunEvent.ModelTurn): RunEvent.ModelTurn {
        val phone = model.place == Place.DEVICE
        return t.copy(
            model = t.model ?: model.model, provider = t.provider ?: model.provider, place = if (t.place == Place.UNKNOWN) model.place else t.place, host = t.host ?: model.host,
            // On the phone the count comes from the tokenizer of the model that ran.
            tokens = if (phone && t.tokens == TokenSource.ESTIMATED) TokenSource.COUNTED else t.tokens,
            cost = if (phone) Cost.FREE else if (t.cost.minor != null) t.cost.copy(currency = t.cost.currency ?: currency()) else t.cost,
            durationMs = t.durationMs ?: (clock() - startedAt),
        )
    }

    override fun onStep(step: AgentStep, totals: RunTotals) {
        for (c in step.calls) {
            recorder.record(
                RunEvent.ToolUse(
                    step = step.number, name = c.tool, effect = effectOf(c.tool),
                    arguments = c.argsSummary.takeIf { it.isNotEmpty() }?.let(Words::of),
                    status = when (c.status) { CallStatus.OK -> ToolStatus.OK; CallStatus.ERROR -> ToolStatus.ERROR; CallStatus.REFUSED -> ToolStatus.REFUSED },
                    result = Words.of(c.summary),
                ),
            )
        }
        step.note?.let { recorder.record(RunEvent.Note(Words.of("Step ${step.number}: $it"))) }
        shown.forEach(recorder::record)
        shown.clear()
        watching.onStep(step, totals)
    }

    /** What the run read and wants to change, then how it ended. */
    fun finish(outcome: SessionOutcome, read: Map<String, String>) {
        for ((path, text) in read) recorder.record(RunEvent.FileTouch(path, FileAct.READ, afterSha256 = Sha.hex(text)))
        proposals(outcome.changeSet).forEach(recorder::record)
        recorder.record(
            RunEvent.Ended(
                when (outcome.stop) {
                    StopReason.FINISHED -> "finished"
                    StopReason.CANCELLED -> "stopped"
                    StopReason.ENGINE_ERROR -> "error"
                    else -> "limit"
                },
                detail = Words.of(outcome.stopDetail), summary = outcome.summary?.let(Words::of),
            ),
        )
    }

    fun failed(why: String?) = recorder.record(RunEvent.Ended("error", detail = why?.let(Words::of)))
    fun stopped() = recorder.record(RunEvent.Ended("stopped"))

    companion object {
        fun proposals(changes: ChangeSet): List<RunEvent.FileTouch> = changes.effective.map { fc ->
            RunEvent.FileTouch(
                fc.path, FileAct.PROPOSED,
                beforeSha256 = if (fc.op == ChangeOp.CREATE) null else Sha.hex(fc.oldText),
                afterSha256 = if (fc.op == ChangeOp.DELETE) null else Sha.hex(fc.newText),
                diff = Words.of(fc.unifiedDiff()),
            )
        }

        /** What a person approved and what then became of each file. */
        fun written(changes: ChangeSet): List<RunEvent.FileTouch> = changes.effective.zip(proposals(changes)).map { (fc, p) ->
            p.copy(act = when (fc.op) { ChangeOp.CREATE -> FileAct.CREATED; ChangeOp.MODIFY -> FileAct.MODIFIED; ChangeOp.DELETE -> FileAct.DELETED })
        }
    }
}
