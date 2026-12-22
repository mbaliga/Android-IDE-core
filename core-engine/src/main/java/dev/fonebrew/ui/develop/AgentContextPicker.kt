package dev.fonebrew.ui.develop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.component.HyleOnOffToggle
import dev.fonebrew.domain.agent.AgentRepo
import dev.fonebrew.domain.agent.ContextMeter
import dev.fonebrew.domain.agent.ContextPick
import dev.fonebrew.domain.agent.RepoEntry
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.format.LocaleFormat

/**
 * Pick files or folders from the repo tree to seed the agent's context, with a live size meter
 * ([ContextMeter]: glyph + label, token figure flagged as an estimate). Read-only: it lists
 * through [repo] and never writes. Folder sizes are unknown until the run, and the meter says so.
 */
@Composable
fun AgentContextPicker(
    repo: AgentRepo?,
    picks: SnapshotStateList<ContextPick>,
    windowTokens: Int,
) {
    var dir by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<RepoEntry>>(emptyList()) }
    var problem by remember { mutableStateOf<String?>(null) }
    val sizes = remember { mutableMapOf<String, Long>() }

    LaunchedEffect(repo, dir) {
        problem = null
        if (repo == null) { entries = emptyList(); return@LaunchedEffect }
        when (val r = repo.list(dir)) {
            is RepoOutcome.Ok -> { entries = r.value.sortedWith(compareBy({ !it.isDir }, { it.name })); r.value.forEach { e -> e.size?.let { sizes[e.path] = it } } }
            is RepoOutcome.Missing -> { entries = emptyList(); problem = "that folder isn't there" }
            is RepoOutcome.Failed -> { entries = emptyList(); problem = r.reason }
        }
    }

    val known = picks.filter { !it.isDir }.sumOf { sizes[it.path] ?: 0L }
    val unknownFolders = picks.count { it.isDir } + picks.count { !it.isDir && sizes[it.path] == null }
    Text("Files it should read first, if any", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
    Hint(ContextMeter.assess(known, unknownFolders, windowTokens).text)
    if (dir.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
        HyleGlyphButton(HyleGlyph.BACK, "Up one folder", { dir = dir.substringBeforeLast('/', "") })
        Text(dir, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
    }
    problem?.let { Hint("The folder could not be shown: $it") }
    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
        entries.forEach { e ->
            val picked = picks.any { it.path == e.path && it.isDir == e.isDir }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable(enabled = e.isDir) { dir = e.path }.heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
                    Text(if (e.isDir) e.name + "/" else e.name, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                    e.size?.let { Hint(LocaleFormat.bytes(it, java.util.Locale.getDefault())) }
                }
                HyleOnOffToggle(picked, { on -> ContextPick(e.path, e.isDir).let { p -> if (on) picks.add(p) else picks.remove(p) } }, description = "Read ${e.name} first")
            }
        }
    }
    if (picks.isNotEmpty()) Hint("It reads these first: " + picks.joinToString(", ") { it.path + if (it.isDir) "/" else "" })
}
