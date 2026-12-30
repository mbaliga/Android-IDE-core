package dev.fonebrew.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.data.BackgroundJobs
import dev.fonebrew.data.DownloadCenter
import dev.fonebrew.ui.theme.Radium
import kotlinx.coroutines.delay

/** The one line that says work is going on elsewhere, or null when there is nothing to say. Pure. */
fun runningLine(downloads: Collection<DownloadCenter.State>, jobs: List<BackgroundJobs.Job>): String? {
    val runningJobs = jobs.filter { it.finishedAt == null }
    val live = downloads.filter { it.running }
    val stopped = downloads.filter { !it.running }
    return when {
        live.size == 1 && runningJobs.isEmpty() -> "${if (live.first().request.picked != null) "Copying" else "Downloading"}, ${(live.first().progress.fraction * 100).toInt()}%"
        live.isEmpty() && runningJobs.size == 1 -> runningJobs.first().label
        live.size + runningJobs.size > 1 -> "${live.size + runningJobs.size} things running"
        stopped.any { it.failed } -> "A download stopped"
        stopped.isNotEmpty() -> "A download is paused"
        else -> null
    }
}

/** Under the header, only while something runs or needs you. Opens [RunningSheet]. */
@Composable
fun RunningStrip(line: String?, onOpen: () -> Unit) {
    if (line == null) return
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HyleGlyphIcon(HyleGlyph.LOOP, c.textMid, size = 18.dp)
        Text(line, style = MaterialTheme.typography.bodyMedium, color = c.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        HyleGlyphIcon(HyleGlyph.FORWARD, c.textMid, size = 16.dp)
    }
}

/** What is running, and what just finished: downloads you can pause, loops and agent runs. */
@Composable
fun RunningSheet(
    downloads: Collection<DownloadCenter.State>,
    jobs: List<BackgroundJobs.Job>,
    nameOf: (DownloadCenter.State) -> String,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    /** To where the run asks its question; null where there is no way there. */
    onAnswer: ((BackgroundJobs.Job) -> Unit)? = null,
    onDismiss: () -> Unit,
) = ChatSheet(onDismiss) {
    val c = LocalHyleColors.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val running = jobs.filter { it.finishedAt == null }
    val finished = jobs.filter { it.finishedAt != null }.sortedByDescending { it.finishedAt }
    if (downloads.isEmpty() && jobs.isEmpty()) SheetRow("Nothing is running", onClick = null)
    downloads.forEach { s ->
        val id = s.request.id
        Column(Modifier.padding(horizontal = 24.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(nameOf(s), style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(
                progress = { s.progress.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(4.dp),
                color = Radium, trackColor = c.inset, gapSize = 0.dp, drawStopIndicator = {},
            )
            Text(
                when {
                    s.failed -> "Stopped: ${s.progress.error}"
                    s.paused -> "Paused at ${(s.progress.fraction * 100).toInt()}%"
                    else -> "${(s.progress.fraction * 100).toInt()}%"
                },
                style = MaterialTheme.typography.bodySmall, color = c.textMid,
            )
            Row {
                if (s.running) HylePill("Pause", { onPause(id) }, secondary = true)
                else HylePill(if (s.failed) "Try again" else "Resume", { onResume(id) }, secondary = true)
                HylePill("Cancel", { onCancel(id) }, tone = HylePillTone.TEXT)
            }
        }
    }
    running.forEach { SheetRow(it.label, jobGlyph(it.kind), if (it.waiting) waitingLine(it.kind) else "Running for ${((now - it.startedAt) / 1000).coerceAtLeast(0)} s", onClick = onAnswer?.takeIf { _ -> it.waiting }?.let { go -> { go(it) } }) }
    if (finished.isNotEmpty()) SheetHeading("Finished")
    finished.forEach { SheetRow(it.label, jobGlyph(it.kind), if (it.failed) "Did not finish" else "Done", onClick = null) }
}

internal fun waitingLine(kind: String): String = if (kind == "loop") "Waiting for your answer, in Loops" else "Waiting for your answer, in Develop"

private fun jobGlyph(kind: String): HyleGlyph = when (kind) {
    "agent", "agent-project", "agent-suggest" -> HyleGlyph.EDIT
    "distill" -> HyleGlyph.DOCUMENT
    else -> HyleGlyph.LOOP
}
