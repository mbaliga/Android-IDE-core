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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.audit.AuditCheck
import dev.fonebrew.domain.audit.AuditChecklist
import dev.fonebrew.domain.audit.AuditStatus
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.ui.rooms.SettingsChoice
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import kotlinx.coroutines.flow.update

/**
 * Audit: things worth checking about a project, not a scanner. For a project here the check is handed to the
 * agent, which can read the files and run the real tool; for anything else a model in Chat can only say how
 * it is done, and is asked for that. The person writes down how it went. Nothing here says that a check
 * passed on its own. What is written down belongs to one project and lasts as long as the app runs
 * ([dev.fonebrew.domain.audit.AuditBook]). [onRunPrompt] hands the words to Chat, [onGiveAgent] opens the project's agent with them.
 */
@Composable
fun AuditFacet(onRunPrompt: (String) -> Unit, onGiveAgent: (ProjectRecord, String) -> Unit) {
    // The one place here where Run means a real command on a real target; see [RunPanel].
    RunPanel()

    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val projects by container.projectRegistry.projects.collectAsState()
    val open by container.projectDesk.selected.collectAsState()
    val book by container.auditBook.collectAsState()
    // "" is work that isn't one of the projects here.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val project = projects.firstOrNull { it.id == (chosen ?: open?.id ?: projects.firstOrNull()?.id) }
    val checks = book.checksFor(project?.id)
    val counts = AuditChecklist.summary(checks)
    val done = counts.passed + counts.failed + counts.skipped
    val now = System.currentTimeMillis()

    SettingsSection(
        "Checks",
        info = "Things worth checking, not a scanner. Give it to the agent opens your project with the question filled in. The agent can read the files and run commands there, and asks you first. " +
            "What only shows on a screen you have to look at yourself. For something that isn't a project here, your model in Chat can only tell you how to check it. You record how it went. It is kept for each project until the app closes.",
        trailing = {
            Text(
                if (done == 0) "${counts.total} to go" else "$done of ${counts.total}" + if (counts.failed > 0) ", ${counts.failed} failed" else "",
                style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid,
            )
        },
    ) {
        if (projects.isNotEmpty()) SettingsChoice(null, projects.map { it.id to it.name } + ("" to "Something else"), project?.id ?: "", { chosen = it })
        book.lastAt(project?.id)?.let { SettingsNote("Last written down ${whenWas(it, now)}.") }
        checks.forEach { check ->
            CheckRow(
                check, book.markOf(project?.id, check.id)?.let { whenWas(it.atMs, now) },
                onAsk = {
                    container.auditBook.update { it.mark(project?.id, check.id, AuditStatus.RUNNING, System.currentTimeMillis()) }
                    if (project != null) onGiveAgent(project, AuditChecklist.promptFor(check, project.name)) else onRunPrompt(AuditChecklist.howTo(check))
                },
                ask = if (project != null) "Give it to the agent" else "Ask how",
            ) { outcome -> container.auditBook.update { it.mark(project?.id, check.id, outcome, System.currentTimeMillis()) } }
        }
        if (book.lastAt(project?.id) != null) HylePill("Clear these", { container.auditBook.update { it.forget(project?.id) } }, tone = HylePillTone.TEXT)
    }
}

/** "3 minutes ago", or the date once that is long past. */
internal fun whenWas(atMs: Long, nowMs: Long): String =
    LocaleFormat.relativeOrAbsolute(atMs, nowMs, java.time.ZoneId.systemDefault(), java.util.Locale.getDefault())

/** One check: what it is, asking for it, and how it went. The outcome is a word, never only a color. */
@Composable
private fun CheckRow(check: AuditCheck, marked: String?, onAsk: () -> Unit, ask: String, onOutcome: (AuditStatus) -> Unit) {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(check.title, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
        Text(check.description, style = MaterialTheme.typography.bodySmall, color = c.textMid)
        if (marked != null) Text(outcomeWord(check.status) + ", $marked", style = MaterialTheme.typography.bodySmall, color = c.textHigh)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WireButton(ask, onClick = onAsk)
            for ((status, word) in listOf(AuditStatus.PASSED to "Passed", AuditStatus.FAILED to "Failed", AuditStatus.SKIPPED to "Skip")) {
                WireButton(word, selected = check.status == status, onClick = { onOutcome(status) })
            }
        }
    }
}

private fun outcomeWord(s: AuditStatus): String = when (s) {
    AuditStatus.PENDING -> "Not looked at"
    AuditStatus.RUNNING -> "Asked"
    AuditStatus.PASSED -> "Passed"
    AuditStatus.FAILED -> "Failed"
    AuditStatus.SKIPPED -> "Skipped"
}
