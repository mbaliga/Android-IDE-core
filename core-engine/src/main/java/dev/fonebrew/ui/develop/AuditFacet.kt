package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.audit.AuditCheck
import dev.fonebrew.domain.audit.AuditChecklist
import dev.fonebrew.domain.audit.AuditStatus
import dev.fonebrew.ui.rooms.SettingsSection

/**
 * Audit (free/core): a **to-do list of checks, not a scanner**. Fonebrew deliberately does not
 * embed heavy static analysers — each row is honest advice, and its **Run** button fires a
 * chat prompt ([AuditChecklist.promptFor]) that runs the *real* tool where the model can act
 * on the repo. The owner records the outcome by hand (Pass/Fail/Skip), or an external QA app
 * surfaces it back (a stub, below). Nothing here claims a check passed on its own.
 *
 * Wireframe fidelity like the rest of the Develop room ([WireBox]/[WireButton]/[Hint]).
 * [onRunPrompt] hands the prompt text to the host (which pastes it into Chat).
 */
@Composable
fun AuditFacet(onRunPrompt: (String) -> Unit) {
    var checks by remember { mutableStateOf(AuditChecklist.default()) }

    // The one place here where Run means a real command on a real target; see [RunPanel].
    RunPanel()

    val counts = AuditChecklist.summary(checks)
    val done = counts.passed + counts.failed + counts.skipped
    SettingsSection(
        "Checks",
        info = "Things worth checking, not a scanner. Ask puts the check to your model in Chat, where it can use the real tool. You record how it went.",
        trailing = {
            Text(
                if (done == 0) "${counts.total} to go" else "$done of ${counts.total}" + if (counts.failed > 0) ", ${counts.failed} failed" else "",
                style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid,
            )
        },
    ) { checks.forEach { check -> CheckRow(check, onAsk = {
        onRunPrompt(AuditChecklist.promptFor(check))
        checks = AuditChecklist.withStatus(checks, check.id, AuditStatus.RUNNING)
    }) { checks = AuditChecklist.withStatus(checks, check.id, it) } } }
}

/** One check: what it is, asking for it, and how it went. The outcome is a word, never only a color. */
@Composable
private fun CheckRow(check: AuditCheck, onAsk: () -> Unit, onOutcome: (AuditStatus) -> Unit) {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(check.title, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
        Text(check.description, style = MaterialTheme.typography.bodySmall, color = c.textMid)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WireButton(if (check.status == AuditStatus.RUNNING) "Asked" else "Ask", onClick = onAsk)
            for ((status, word) in listOf(AuditStatus.PASSED to "Passed", AuditStatus.FAILED to "Failed", AuditStatus.SKIPPED to "Skip")) {
                WireButton(word, selected = check.status == status, onClick = { onOutcome(status) })
            }
        }
    }
}
