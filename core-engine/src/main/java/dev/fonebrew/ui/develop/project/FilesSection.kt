// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop.project

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.project.ProjectFinder
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.Trashed
import dev.fonebrew.domain.project.WsEntry
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetHeading
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.develop.AskSheet
import dev.fonebrew.ui.develop.Hint
import dev.fonebrew.ui.develop.whenWas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The project's files: find one, go through the folders, make, rename and delete, and the trash. */
@Composable
internal fun FilesSection(c: ProjectController, ws: ProjectWorkspace, finder: ProjectFinder, dir: String) {
    val changed by c.filesChanged.collectAsState()
    val status by c.status.collectAsState()
    // The list of names is made when the tab opens and again after files changed.
    var listed by remember { mutableStateOf(false) }
    LaunchedEffect(finder, changed) { listed = withContext(Dispatchers.IO) { runCatching { finder.refresh() }.getOrDefault(false) } }
    fun open(spot: FileSpot) { finder.opened(spot.path, System.currentTimeMillis()); c.openFile(spot) }

    var typed by rememberSaveable { mutableStateOf("") }
    HyleField(typed, { typed = it }, label = "", placeholder = "Find a file, or words inside one", modifier = Modifier.fillMaxWidth())
    if (typed.isNotBlank()) {
        if (listed) FindResults(finder, typed, onOpen = { open(FileSpot(it, 0, 0, 0)) }, onOpenAt = ::open) else Hint("Listing this project's files")
        return
    }
    JustDeleted(c)
    Spacer(Modifier.height(8.dp))
    if (dir.isNotEmpty()) FolderHeader(dir) { c.showFolder(dir.substringBeforeLast('/', "")) }

    var trash by rememberSaveable { mutableStateOf(false) }
    if (trash) { TrashSection(c, changed) { trash = false }; return }

    var entries by remember { mutableStateOf<List<WsEntry>?>(null) }
    // The status is read again after a pull, a branch switch or the agent, and all of those can change what is here.
    LaunchedEffect(dir, changed, status) { entries = withContext(Dispatchers.IO) { runCatching { ws.list(dir) }.getOrDefault(emptyList()) } }
    var about by remember { mutableStateOf<WsEntry?>(null) }
    entries?.forEach { e -> FileRow(e, onOpen = { if (e.isDirectory) c.showFolder(e.path) else open(FileSpot(e.path, 0, 0, 0)) }, onMore = { about = e }) }
    if (entries?.isEmpty() == true) Hint("This folder is empty.")

    var making by remember { mutableStateOf<Boolean?>(null) } // true for a folder
    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HylePill("New file", { making = false }, glyph = HyleGlyph.ADD, secondary = true, height = 44.dp)
        HylePill("New folder", { making = true }, tone = HylePillTone.TEXT, height = 44.dp)
        HylePill("Trash", { trash = true }, tone = HylePillTone.TEXT, height = 44.dp)
    }
    making?.let { folder ->
        NameSheet(if (folder) "New folder" else "New file", "", "Make it", { making = null }) { name -> making = null; if (folder) c.newFolder(dir, name) else c.newFile(dir, name) }
    }
    about?.let { FileActions(c, it) { about = null } }
}

/** The folder that is open, and the way out of it. */
@Composable
private fun FolderHeader(dir: String, onUp: () -> Unit) {
    BackHandler(onBack = onUp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        HyleGlyphButton(HyleGlyph.BACK, "Up one folder", onUp)
        Text(dir, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.StartEllipsis)
    }
}

@Composable
private fun FileRow(e: WsEntry, onOpen: () -> Unit, onMore: () -> Unit) {
    val c = LocalHyleColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpen).heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(e.name + if (e.isDirectory) "/" else "", style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (e.isDirectory) HyleGlyphIcon(HyleGlyph.FORWARD, c.textMid, size = 18.dp)
        }
        HyleGlyphButton(HyleGlyph.MORE, "Rename or delete ${e.name}", onMore, tint = c.textMid, glyphSize = 18.dp)
    }
}

/** What went to the trash a moment ago, with the way to take it back. */
@Composable
private fun JustDeleted(c: ProjectController) {
    val it = c.justDeleted.collectAsState().value ?: return
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${it.first} is in the trash.", style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textHigh, modifier = Modifier.weight(1f))
        HylePill("Undo", { c.putBack(it.second) }, glyph = HyleGlyph.UNDO, tone = HylePillTone.TEXT, height = 44.dp)
        HyleGlyphButton(HyleGlyph.CLOSE, "Hide this", { c.forgetDeleted() }, glyphSize = 18.dp)
    }
}

@Composable
private fun FileActions(c: ProjectController, e: WsEntry, onDone: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var tooBig by remember { mutableStateOf<String?>(null) }
    val big = tooBig
    when {
        big != null -> AskSheet(
            "Delete ${e.name} for good?", "$big It can't be brought back unless it was committed.",
            "Delete it", { c.deleteForGood(e.path); onDone() }, onDone,
        )
        renaming -> NameSheet("Rename ${e.name}", e.name, "Rename", onDone) { name -> c.rename(e.path, name); onDone() }
        else -> ChatSheet(onDone) {
            SheetHeading(e.path)
            SheetRow("Rename", HyleGlyph.EDIT, onClick = { renaming = true })
            SheetRow("Delete", HyleGlyph.DELETE, "Goes to the trash for a week, along with anything you hadn't saved in it", onClick = { c.trash(e.path, tooBig = { tooBig = it }, done = onDone) })
        }
    }
}

@Composable
private fun NameSheet(title: String, now: String, yes: String, onBack: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf(now) }
    ChatSheet(onBack) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            HyleField(name, { name = it }, label = title, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HylePill(yes, { onName(name) }, enabled = name.isNotBlank() && name.trim() != now)
                HylePill("Take me back", onBack, tone = HylePillTone.TEXT)
            }
        }
    }
}

/** What was deleted here in the last week: put back one at a time, or let all of it go. */
@Composable
private fun TrashSection(c: ProjectController, changed: Int, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val colors = LocalHyleColors.current
    var items by remember { mutableStateOf<List<Trashed>?>(null) }
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(changed) { items = c.trashed() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        HyleGlyphButton(HyleGlyph.BACK, "Back to the files", onClose)
        Text("Trash", style = MaterialTheme.typography.titleSmall)
    }
    val list = items ?: return
    Hint(if (list.isEmpty()) "Nothing here. What you delete waits here for a week." else "Each thing goes for good after a week, or sooner when the trash is full.")
    val now = System.currentTimeMillis()
    list.forEach { t ->
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.path + if (t.isFolder) "/" else "", style = MaterialTheme.typography.bodyLarge, color = colors.textHigh, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                Hint("Deleted ${whenWas(t.atMs, now)}, ${LocaleFormat.bytes(t.bytes, java.util.Locale.getDefault())}")
            }
            HylePill("Put back", { c.putBack(t.token) }, tone = HylePillTone.TEXT, height = 44.dp)
        }
    }
    if (list.isNotEmpty()) HylePill("Empty the trash", { asking = true }, tone = HylePillTone.DANGER)
    if (asking) AskSheet(
        "Empty the trash?", (if (list.size == 1) "${list.first().name} is" else "${list.size} things are") + " gone for good, unsaved words included.",
        "Empty it", { asking = false; c.emptyTrash() }, { asking = false },
    )
}
