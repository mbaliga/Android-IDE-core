package dev.fonebrew.ui.rooms

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.record.RunFormat
import dev.fonebrew.domain.record.RunKind
import dev.fonebrew.domain.record.RunRecord
import dev.fonebrew.domain.record.RunRecordView
import dev.fonebrew.domain.record.RunSummary
import dev.fonebrew.domain.report.AnswerReport
import dev.fonebrew.flavor.InvocationFeatures
import dev.fonebrew.ui.FlagOutputDialog
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

/** The line under a run in the list: what kind, how it went, where it was answered, and when. */
internal fun runDetail(r: RunSummary, ago: (Long) -> String = ::relativeTime): String = listOfNotNull(
    r.importedFrom?.substringBefore(" session") ?: r.kind?.label,
    when (r.reason) { "finished" -> null; "stopped" -> "stopped"; "limit" -> "reached a limit"; "error" -> "failed"; null -> "didn't finish"; else -> null },
    r.inCloud?.takeIf { it > 0 }?.let { if (it == r.turns) "in the cloud" else "partly in the cloud" },
    ago(r.startedAt),
).joinToString("  ·  ")

/**
 * Every run this phone keeps, and one of them opened up. Loops, the agent and a chat's own menu all lead
 * here, so there is one place that says what ran where.
 */
@Composable
internal fun RunsScreen(onBack: () -> Unit, openAt: String? = null, onOpenChat: ((rootId: String) -> Unit)? = null) {
    val app = LocalContext.current.applicationContext as FonebrewApp
    val container = app.container
    val runs by container.runRecords.runs.collectAsState()
    var open by rememberSaveable { mutableStateOf(openAt) }
    var problem by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    val scope: CoroutineScope = container.workScope
    LaunchedEffect(Unit) { container.runRecords.refresh() }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            reading = true; problem = null
            scope.launch {
                try {
                    val got = container.runRecords.import(app.contentResolver.openInputStream(uri) ?: error("That file couldn't be opened."))
                    problem = if (got.unreadable > 0) "${got.unreadable} lines of that file couldn't be read, so they aren't here." else null
                    open = got.id
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    problem = dev.fonebrew.domain.net.Trouble.of(e, "That file couldn't be read.")
                } finally {
                    reading = false
                }
            }
        }
    }

    val id = open
    if (id != null) {
        RunPage(
            id, note = problem,
            onBack = { problem = null; if (openAt != null) onBack() else open = null },
            onOpenChat = onOpenChat,
        )
        return
    }
    BackHandler(onBack = onBack)
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxSize().background(c.ink)) {
        CompositionLocalProvider(LocalOpenMap provides null) {
            RoomHeader("Runs", onBack = onBack, actions = { HyleGlyphButton(HyleGlyph.ADD, "Bring in a session", { pick.launch(arrayOf("*/*")) }, enabled = !reading) })
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val note = if (reading) "Reading that file" else problem
            if (note != null) item { SettingsNote(note, Modifier.padding(horizontal = 12.dp)) }
            if (runs?.isEmpty() == true) item {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("What ran, and where", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, modifier = Modifier.semantics { heading() })
                    Text(
                        "Each time the agent or a loop works, what it did is kept here. You can also bring in a session from Claude Code or Codex.",
                        style = MaterialTheme.typography.bodyLarge, color = c.textMid,
                    )
                }
            }
            items(runs.orEmpty(), key = { it.id }) { r ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button) { open = r.id }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    HyleGlyphIcon(
                        when { r.importedFrom != null -> HyleGlyph.DOWN; r.kind == RunKind.LOOP -> HyleGlyph.LOOP; r.kind == RunKind.AGENT -> HyleGlyph.EDIT; else -> HyleGlyph.TREE },
                        c.textMid,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(r.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(runDetail(r), style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** One run: the few facts, then everything that happened, in order. A line with more to it opens on a tap. */
@Composable
private fun RunPage(id: String, note: String?, onBack: () -> Unit, onOpenChat: ((String) -> Unit)?) {
    BackHandler(onBack = onBack)
    val app = LocalContext.current.applicationContext as FonebrewApp
    val container = app.container
    val runs by container.runRecords.runs.collectAsState()
    // Read again when the list changes: a run may still be going, or a commit may have joined it.
    val record by produceState<RunRecord?>(null, id, runs) { value = container.runRecords.open(id) }
    var more by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var words by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf<AnswerReport.Made?>(null) }
    var said by remember(id) { mutableStateOf(note) }
    val c = LocalHyleColors.current
    val view = remember {
        RunRecordView(money = { minor, currency -> LocaleFormat.currencyMinor(minor, currency ?: container.pricingStore.currencyCode.value, Locale.getDefault()) })
    }
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(RunFormat.MIME)) { uri ->
        if (uri != null) container.workScope.launch {
            said = try {
                container.runRecords.save(id, words, app.contentResolver.openOutputStream(uri, "wt") ?: error("That place couldn't be opened."))
                "Saved" + if (words) "." else ", without the words."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                dev.fonebrew.domain.net.Trouble.of(e, "It couldn't be saved. Choose another place.")
            }
        }
    }

    Column(Modifier.fillMaxSize().background(c.ink)) {
        val title = runs?.firstOrNull { it.id == id }?.title ?: "Run"
        CompositionLocalProvider(LocalOpenMap provides null) {
            RoomHeader(title, onBack = onBack, actions = { HyleGlyphButton(HyleGlyph.MORE, "More for this run", { more = true }, enabled = record != null) })
        }
        val r = record ?: return@Column
        val facts = remember(r) { view.facts(r) }
        val lines = remember(r) { view.lines(r) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 48.dp)) {
            listOfNotNull(said, r.problem).forEach { item { SettingsNote(it) } }
            items(facts, key = { it.first }) { (name, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.width(112.dp))
                    Text(value, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.weight(1f))
                }
            }
            item {
                Text(
                    "What happened", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = c.textHigh,
                    modifier = Modifier.padding(top = 24.dp, bottom = 8.dp).semantics { heading() },
                )
            }
            itemsIndexed(lines) { _, line -> RunLine(line) }
        }
    }

    if (more) ChatSheet({ more = false }) {
        SheetRow("Save as a file", HyleGlyph.DOWN, "An open format any tool can read", onClick = { more = false; saving = true })
        if (onOpenChat != null && record?.contentsLeftOut == false) SheetRow("Carry on as a chat", HyleGlyph.TREE, "Starts from what its model still knew", onClick = {
            more = false
            container.workScope.launch {
                val root = try { container.chatRecords.carryOn(id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { said = dev.fonebrew.domain.net.Trouble.of(e, "The chat couldn't be made. Try again."); return@launch }
                if (root == null) said = "There are no words in this one to carry on from." else onOpenChat(root)
            }
        })
        ReportRow(record) { more = false; reporting = it }
        SheetRow("Delete", HyleGlyph.DELETE, onClick = { more = false; deleting = true })
    }
    reporting?.let { FlagOutputDialog(it.words, it.model) { reporting = null } }
    if (saving) ChatSheet({ saving = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Save this run", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, modifier = Modifier.semantics { heading() })
            if (record?.contentsLeftOut == false) SettingsSwitch("Include the words", words, { words = it })
            Text(
                if (words && record?.contentsLeftOut == false) "The file will hold what you asked, what the models wrote, and parts of your files. Keys this phone knows are taken out."
                else "The file will say what ran, where, on which files and at what cost, without what anyone wrote or what the files held. File names stay in.",
                style = MaterialTheme.typography.bodyMedium, color = c.textMid,
            )
            HylePill("Choose where", { saving = false; saveTo.launch("fonebrew-run-${id.take(8)}${RunFormat.EXTENSION}") }, modifier = Modifier.align(Alignment.CenterHorizontally), height = 56.dp)
        }
    }
    if (deleting) ChatSheet({ deleting = false }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Delete this record?", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center)
            Text("What the run changed stays as it is.", style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center)
            HylePill("Delete", { deleting = false; onBack(); container.workScope.launch { container.runRecords.delete(id) } }, tone = HylePillTone.DANGER, height = 56.dp)
            HylePill("Take me back", { deleting = false }, tone = HylePillTone.TEXT)
        }
    }
}

/** Only where reports are offered and the models' words are still in the record. */
@Composable
private fun ReportRow(record: RunRecord?, onReport: (AnswerReport.Made) -> Unit) {
    if (!InvocationFeatures.FLAG_OUTPUT_ENABLED || record == null) return
    val made = remember(record) { AnswerReport.ofRecord(record) }
    if (made.words.isNotBlank()) SheetRow("Report these answers", onClick = { onReport(made) })
}

@Composable
private fun RunLine(line: RunRecordView.Line) {
    val c = LocalHyleColors.current
    var open by remember(line) { mutableStateOf(false) }
    val more = line.more?.takeIf { it.isNotBlank() && it.trim() != line.detail?.trim() }
    Column(
        Modifier.fillMaxWidth()
            .then(if (more != null) Modifier.clickable(role = Role.Button, onClickLabel = if (open) "Show less" else "Show it all") { open = !open } else Modifier)
            .heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(line.title, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
        line.detail?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis) }
        if (open && more != null) Text(more, style = MaterialTheme.typography.bodySmall, color = c.textHigh, modifier = Modifier.padding(top = 6.dp))
    }
}
