package dev.fonebrew.ui.develop

import com.asystemofcells.hyle.cells.HyleBannerTone
import com.asystemofcells.hyle.cells.HyleMeterLogic
import com.asystemofcells.hyle.cells.HyleMeterMode
import com.asystemofcells.hyle.cells.HyleStatusSpec
import com.asystemofcells.hyle.cells.HyleStatuses
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.SessionOutcome
import dev.fonebrew.domain.agent.StepLogPresenter
import dev.fonebrew.ui.components.RunStatusSpecs

/**
 * Compose-free decisions of the Agent tab and its run log: what status a run is in, what the
 * notices say, where the step cap may go, what the budget meter shows. JVM-tested; the screens
 * only draw what these return.
 */

/** Bounds of the step-cap stepper. Taken from the engine's own clamp ([AgentBudgets.effectiveSteps]), never literals. */
object StepCapBounds {
    val min: Int get() = AgentBudgets(maxSteps = Int.MIN_VALUE).effectiveSteps
    val max: Int get() = AgentBudgets(maxSteps = Int.MAX_VALUE).effectiveSteps
    val default: Int get() = AgentBudgets.DEFAULT_STEPS

    /** A value the stepper may hold: the engine's clamp. */
    fun clamp(v: Int): Int = AgentBudgets(maxSteps = v).effectiveSteps
}

/** The tab's one status line: a Hyle status (or none) and a sentence. */
data class AgentNotice(val status: HyleStatusSpec?, val text: String, val failed: Boolean = false) {
    companion object {
        fun running(text: String) = AgentNotice(HyleStatuses.RUNNING, text)
        fun plain(text: String) = AgentNotice(null, text)
        fun failed(message: String?) = AgentNotice(HyleStatuses.FAILED, message?.takeIf { it.isNotBlank() } ?: "The run failed.", failed = true)

        /** A finished session: the stop reason picks the word; the sentence names the reason and the change count. */
        fun proposed(outcome: SessionOutcome?, changes: Int): AgentNotice {
            val count = "$changes change(s) proposed"
            return if (outcome == null) AgentNotice(HyleStatuses.DONE, "done - $count")
            else AgentNotice(RunStatusSpecs.forStop(outcome.stop), "${outcome.stop.label}: ${outcome.stopDetail} - $count")
        }
    }
}

/** A banner's content (tone, status, sentence). */
data class AgentBannerSpec(val tone: HyleBannerTone, val status: HyleStatusSpec, val body: String)

object AgentBanners {
    /** The error banner for a failed notice; null for anything else. */
    fun forNotice(n: AgentNotice): AgentBannerSpec? =
        if (n.failed && n.status != null) AgentBannerSpec(HyleBannerTone.ERROR, n.status, n.text) else null

    /** The user has to act before the tab can do anything (connect a host, add a model). */
    fun needsYou(text: String) = AgentBannerSpec(HyleBannerTone.NEUTRAL, HyleStatuses.NEEDS_YOU, text)

    /** Choosing a cloud model sends the files the agent reads: a watched object, so the tone is WARNING. */
    fun cloudChoice(text: String) = AgentBannerSpec(HyleBannerTone.WARNING, HyleStatuses.NEEDS_YOU, text)
}

/** The budget meter of a run: tokens used against the cap, UNKNOWN (striped, words) when no usage was reported. */
data class AgentMeterPlan(val done: Int, val total: Int, val mode: HyleMeterMode, val twin: String)

object AgentMeter {
    fun plan(t: RunTotals, tokenBudget: Long): AgentMeterPlan {
        val total = tokenBudget.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        val unknown = t.knownTokens == 0L && t.unknownSteps > 0
        val done = t.knownTokens.coerceIn(0, total.toLong()).toInt()
        val twin = HyleMeterLogic.meterTwin(done, total, "tokens") + if (t.anyEstimated) " (estimated)" else ""
        return AgentMeterPlan(done, total, if (unknown) HyleMeterMode.UNKNOWN else HyleMeterMode.KNOWN, twin)
    }

    /**
     * The footer cost line. An on-device run has no money figure at all (estCostMinor is 0 and
     * "0.00" would read as a price). Cloud is the presenter's own wording.
     */
    fun costLine(t: RunTotals, cloud: Boolean, format: (Long) -> String): String =
        if (!cloud) "cost: none (on-device)" else StepLogPresenter.cost(t, true, format)
}
