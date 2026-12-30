// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.loop.GraphRunResult
import dev.fonebrew.domain.loop.GraphStep
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.RunSummaryPresenter
import dev.fonebrew.domain.loop.RunView
import dev.fonebrew.domain.report.AnswerReport
import dev.fonebrew.ui.ReportAnswer
import dev.fonebrew.ui.rooms.SettingsNote
import java.util.Locale

/** Under the editor while a loop runs and after it: each step as it goes, how it ended and what it took. */
@Composable
internal fun RunResults(
    view: RunView,
    nowMs: Long,
    result: GraphRunResult?,
    error: String?,
    kept: String?,
    budget: LoopBudget?,
    steps: List<GraphStep>,
    currency: String,
    nameOf: (String) -> String?,
    wayOf: (String) -> String?,
) {
    val c = LocalHyleColors.current
    val used = budget?.let { b -> usedOf(b, steps) }
    if (used != null) LimitBar(used, Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
    Column(
        Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (error != null) Text(error, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        RunLivePanel(view = view, nowMs = nowMs, labelOf = nameOf, edgeLabel = wayOf)
        if (result != null) {
            Text(LoopWords.ended(result.stoppedBecause), style = MaterialTheme.typography.titleMedium, color = c.textHigh, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            RunSummaryPresenter.lines(result, budget, formatMoney = { LocaleFormat.currencyMinor(it, currency, Locale.getDefault()) }, nameOf = { nameOf(it) ?: "a choice" }).forEach { SettingsNote(it) }
            if (kept != null) SettingsNote(kept)
        }
        // A run that stopped halfway has shown answers too.
        if ((result != null || error != null) && steps.any { !it.isTool && it.output.isNotBlank() }) ReportAnswer({ AnswerReport.ofSteps(steps) })
    }
}

/** How much of the tokens or steps a run was given is used, or null when it was given neither. */
private fun usedOf(b: LoopBudget, steps: List<GraphStep>): Float? {
    val tokens = b.maxTokensTotal
    val most = b.maxSteps
    return when {
        tokens != null && tokens > 0 -> steps.sumOf { (it.tokensIn ?: 0L) + (it.tokensOut ?: 0L) }.toFloat() / tokens
        most != null && most > 0 -> steps.size.toFloat() / most
        else -> null
    }
}

/** What is used of a limit: it fills up, and a tick marks where it stops. */
@Composable
private fun LimitBar(used: Float, modifier: Modifier = Modifier) {
    val c = LocalHyleColors.current
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val r = CornerRadius(size.height / 2f)
        drawRoundRect(c.hairline, cornerRadius = r)
        val w = size.width * used.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(c.violet, size = Size(w, size.height), cornerRadius = r)
        val x = size.width - 1.dp.toPx()
        drawLine(c.textHigh, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
    }
}
