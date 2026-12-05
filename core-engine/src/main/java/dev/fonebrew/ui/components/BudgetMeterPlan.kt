package dev.fonebrew.ui.components

import com.asystemofcells.hyle.cells.HyleMeterLogic
import com.asystemofcells.hyle.cells.HyleMeterMode
import dev.fonebrew.domain.scope.ContextAssembly

/**
 * What the context-budget meter draws, decided without Compose: how many tokens of how many, whether
 * the amount is known (a window of 0 is "AMOUNT NOT KNOWN", striped, never an empty bar that reads as 0%),
 * and the sentence that is shown and spoken beside the bar.
 */
data class BudgetMeterPlan(
    val done: Int,
    val total: Int,
    val mode: HyleMeterMode,
    val twin: String,
    /** Glyph-led warning line when pinned context pushed past the corpus budget; null otherwise. */
    val overBudgetLine: String?,
)

object BudgetMeterPlans {
    fun of(meter: ContextAssembly.BudgetMeter): BudgetMeterPlan {
        val percent = (meter.fractionUsed * 100).toInt()
        val mode = HyleMeterLogic.effectiveMode(HyleMeterMode.KNOWN, meter.totalTokens)
        val twin = "$percent% of budget · " + HyleMeterLogic.meterTwin(meter.usedTokens, meter.totalTokens, "tokens")
        return BudgetMeterPlan(
            done = meter.usedTokens,
            total = meter.totalTokens,
            mode = mode,
            twin = twin,
            overBudgetLine = if (meter.overBudget) "⚠ over budget (pins kept)" else null,
        )
    }

    /** TalkBack summary (the old wording, plus the over-budget note). */
    fun spoken(label: String, meter: ContextAssembly.BudgetMeter): String = buildString {
        append("$label: ${(meter.fractionUsed * 100).toInt()}% of budget used")
        append(", ${meter.usedTokens} of ${meter.totalTokens} tokens")
        if (meter.overBudget) append(", over budget on pinned context")
    }
}
