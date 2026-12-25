// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection

/**
 * The Purpose tab: what the loop is for, what it will ask, who does the work, and whether anything stands
 * in the way of a run. Everything but the first field is read off the loop itself, never made up.
 */
@Composable
internal fun IntentView(
    objective: String,
    onObjectiveChange: (String) -> Unit,
    onExpandObjective: () -> Unit,
    inputParams: List<String>,
    validation: StagePresenter.ValidationSummary,
    envelope: StagePresenter.AuthorityEnvelopeSummary,
    /** The limits of the last run of this loop, as long as it is still in hand; null when there was none. */
    lastRunBudget: LoopBudget?,
    money: (Long) -> String,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HyleField(objective, onObjectiveChange, label = "What is this loop for?", singleLine = false, modifier = Modifier.fillMaxWidth())
            if (objective.length > LONG_TEXT) HylePill("Write it on a full page", onExpandObjective, tone = HylePillTone.TEXT, glyph = HyleGlyph.EDIT)
        }
        SettingsSection("What it asks you", info = "Put a word in braces after a dollar sign, like \${topic}, in what the loop is for or in a step. Run then asks you to fill it in each time.") {
            SettingsNote(if (inputParams.isEmpty()) "Nothing. It has all it needs." else inputParams.joinToString(", ") { it.replace('_', ' ') })
        }
        SettingsSection("What you get") { SettingsNote("The answer of its last step.") }
        WhoDoesIt(envelope)
        SettingsSection("Limits", info = "You set them when you press Run: how many steps, how long, and how much a cloud model may spend. They are looked at before each step.") {
            SettingsNote(lastRunBudget?.let { LoopWords.limits(it, money) } ?: "Run asks for them.")
        }
        SettingsSection("Ready to run?") {
            if (validation.findings.isEmpty()) Finding(HyleGlyph.CHECK, "Nothing stands in its way.")
            validation.findings.forEach { f ->
                val stops = f.severity == StagePresenter.ValidationFinding.Severity.BLOCKER
                Finding(if (stops) HyleGlyph.CLOSE else HyleGlyph.INFO, f.message)
            }
        }
    }
}

/** Which models do the work, on which side of the glass, and what the steps say they may change. */
@Composable
private fun WhoDoesIt(e: StagePresenter.AuthorityEnvelopeSummary) {
    SettingsSection(
        "Who does the work",
        info = "A cloud model is sent everything its steps read. What a step may change is a note you can leave in the step, for whoever reads the loop. " +
            "Whatever the notes say, a run asks for your yes before it reaches an address or runs a command.",
    ) {
        if (e.onDeviceModels.isNotEmpty()) SettingsNote("⌂ On this phone: ${e.onDeviceModels.joinToString(", ")}")
        if (e.watchedCloudModels.isNotEmpty()) SettingsNote("☁ In the cloud: ${e.watchedCloudModels.joinToString(", ")}")
        if (e.onDeviceModels.isEmpty() && e.watchedCloudModels.isEmpty()) SettingsNote("No step names a model yet, so a run picks one.")
        e.sideEffectCounts.forEach { (kind, n) -> SettingsNote("${if (n == 1) "1 step" else "$n steps"} may change: ${LoopWords.mayChange(kind).replaceFirstChar { it.lowercase() }}") }
    }
}

/** One thing worth knowing before a run. Its mark and its words both say what kind it is. */
@Composable
private fun Finding(glyph: HyleGlyph, words: String) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    val c = LocalHyleColors.current
    HyleGlyphIcon(glyph, c.textMid, size = 18.dp)
    Text(words, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.weight(1f))
}
