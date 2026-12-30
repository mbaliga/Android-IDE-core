package dev.fonebrew.ui.rooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.organise.Tidying
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetHeading
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.chat.modelName
import dev.fonebrew.ui.theme.ModelMark

/** Suggested names, tags and groups, each to keep or not. [titles] are the names the chats go by now. */
@Composable
internal fun TidyScreen(titles: Map<String, String>, onClose: () -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val organiser = container.organiser
    val app = LocalContext.current.applicationContext
    val c = LocalHyleColors.current
    val state by organiser.store.state.collectAsState()
    val work by organiser.work.collectAsState()
    var choosing by remember { mutableStateOf(false) }
    val here = remember { container.onPhoneWriter.here() }
    // Opening this page is the ask; coming back to it after a turn of the phone isn't a second one.
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!asked && state.waiting.isEmpty()) organiser.tidyUp(); asked = true }

    val list = state.waiting.values.filter { it.rootId in titles }
    val filing = list.filter { !it.archive || it.title != null || it.tags.isNotEmpty() || it.group != null }
    val old = list.filter { it.archive }
    OverRoomPage("Tidy up", onClose) {
        Text(
            when {
                work.reading > 0 -> "Reading your chats, ${work.reading} to go."
                work.problem != null -> work.problem.orEmpty()
                list.isEmpty() && here == null -> "Nothing to suggest. With a model on this phone it could read them too."
                list.isEmpty() -> "Your chats are tidy."
                else -> "Nothing changes until you keep it."
            },
            style = MaterialTheme.typography.bodyLarge, color = c.textMid, modifier = Modifier.padding(top = 8.dp),
        )
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.size > 1 && work.reading == 0) HylePill("Keep all ${list.size}", { organiser.keep(list) })
            if (work.canUndo) HylePill("Undo", organiser::undo, glyph = HyleGlyph.UNDO, secondary = true)
            if (work.reading > 0) HylePill("Stop", organiser::stop, secondary = true)
        }
        filing.forEach { t -> Suggestion(t, titles[t.rootId].orEmpty(), { organiser.keep(listOf(t)) }, { organiser.refuse(t) }) }
        val onlyOld = old - filing.toSet()
        if (onlyOld.isNotEmpty()) SettingsSection("Not opened in two months", info = "Archiving hides a chat from the list. It is still on this phone, still found by search and still in the copies you save, and comes back from the Archived tab.") {
            onlyOld.forEach { t -> Suggestion(t, titles[t.rootId].orEmpty(), { organiser.keep(listOf(t)) }, { organiser.refuse(t) }) }
        }
        SettingsSection("Who reads them") {
            SettingsNote(here?.let { "${modelName(it.displayName)}, on this phone." } ?: "There is no model on this phone, so simple rules look at the words you use most.")
            HylePill("Read them again", { organiser.tidyUp() }, enabled = work.reading == 0, secondary = true)
            if (container.modelRegistry.allSpecs().any { it.watched && container.engineProvider.isRunnable(it) }) {
                HylePill("Ask a cloud model this once", { choosing = true }, enabled = work.reading == 0, tone = HylePillTone.TEXT)
            }
            SettingsSwitch(
                "Suggest by itself", state.on, { organiser.store.setOn(it); organiser.schedule(app) },
                info = "A minute or so after a chat goes quiet, a model already loaded on this phone reads its start. Once a day, while the phone charges and nobody uses it, it also goes through what is left. It never uses the cloud and never changes anything.",
            )
        }
    }
    if (choosing) ChatSheet({ choosing = false }) {
        SheetHeading("The start of each untidy chat leaves this phone")
        container.modelRegistry.allSpecs().filter { it.watched && container.engineProvider.isRunnable(it) }.forEach { m ->
            SheetRow(modelName(m.displayName), lead = { ModelMark(cloud = true, size = 11.dp) }, onClick = { choosing = false; organiser.tidyUp(m) })
        }
    }
}

@Composable
private fun Suggestion(t: Tidying, now: String, onKeep: () -> Unit, onRefuse: () -> Unit) {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(t.title ?: now, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = c.textHigh)
        if (t.title != null && t.title != now) Text("Now: $now", style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = 1)
        listOfNotNull(
            t.tags.takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = "Tags: "), t.group?.let { "Put with $it" }, "Archive it".takeIf { t.archive },
            t.by?.let { "Read by $it" },
        ).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = c.textMid) }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HylePill("Keep", onKeep, secondary = true, height = 44.dp)
            HylePill("Leave it", onRefuse, tone = HylePillTone.TEXT, height = 44.dp)
        }
    }
}
