package dev.fonebrew.ui.rooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.project.CommitLine

/** The Tree's Commits tab: the real history of a project cloned to this phone, newest first. */
@Composable
internal fun CommitsView() {
    val c = LocalHyleColors.current
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val projects by container.projectRegistry.projects.collectAsState()
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val project = projects.firstOrNull { it.id == chosen } ?: projects.firstOrNull()
    if (project == null) {
        SettingsNote("Clone a project in Develop, and its commits show up here.", Modifier.padding(horizontal = 24.dp))
        return
    }
    val log by produceState<Result<List<CommitLine>>?>(null, project.id) {
        value = null
        value = runCatching { container.projectGit.log(container.projectRegistry.directoryOf(project).path) }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (projects.size > 1) {
            item { SettingsChoice(null, projects.map { it.id to it.name }, project.id) { chosen = it } }
        }
        val got = log
        when {
            got == null -> item { SettingsNote("Reading ${project.name}") }
            got.isFailure -> item { SettingsNote("Couldn't read ${project.name}. " + dev.fonebrew.domain.net.Trouble.of(got.exceptionOrNull(), "Open it under Develop to see what is wrong.")) }
            got.getOrThrow().isEmpty() -> item { SettingsNote("${project.name} has no commits yet.") }
            else -> items(got.getOrThrow(), key = { it.id }) { commit ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(commit.subject, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(commit.id.take(7), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = c.textMid)
                        Text(
                            listOfNotNull(relativeTime(commit.atMs), commit.author, if (commit.isMerge) "merge" else null).joinToString("  ·  "),
                            style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
