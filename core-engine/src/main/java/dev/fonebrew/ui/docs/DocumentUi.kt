package dev.fonebrew.ui.docs

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.hyle.theme.LocalHyleRoles
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role as TurnRole
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.data.docs.DocRecord
import dev.fonebrew.data.docs.DocumentStore
import dev.fonebrew.data.docs.PdfPictures
import dev.fonebrew.domain.council.SeveralModels
import dev.fonebrew.domain.docs.DocKind
import dev.fonebrew.domain.docs.DocPlace
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.docs.DocSection
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.ReadDocument
import dev.fonebrew.domain.text.Thinking
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetHeading
import dev.fonebrew.ui.chat.SheetRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Picks a file, reads it, and says how that is going. */
class DocumentAdder internal constructor(
    private val launch: () -> Unit,
    private val state: () -> State,
    private val clear: () -> Unit,
    private val stop: () -> Unit,
    /** Reads a file that is already picked, as one shared from another app. */
    val take: (Uri) -> Unit = {},
) {
    internal data class State(val reading: Boolean = false, val problem: String? = null)

    val reading: Boolean get() = state().reading
    val problem: String? get() = state().problem

    fun pick() = launch()
    fun dismissProblem() = clear()
    fun cancel() = stop()
}

@Composable
fun rememberDocumentAdder(store: DocumentStore, onAdded: (DocRecord) -> Unit): DocumentAdder {
    val context = LocalContext.current
    val here = rememberCoroutineScope()
    // Reading goes on when somebody leaves this page; the document is then in the list of documents.
    val scope = (context.applicationContext as dev.fonebrew.FonebrewApp).container.syncScope
    var state by remember { mutableStateOf(DocumentAdder.State()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val added by rememberUpdatedState(onAdded)
    fun take(uri: Uri) {
        job = scope.launch(Dispatchers.Main.immediate) {
            state = DocumentAdder.State(reading = true)
            state = when (val r = store.add(context, uri)) {
                is AddResult.Added -> { if (here.isActive) added(r.record); DocumentAdder.State() }
                is AddResult.Failed -> DocumentAdder.State(problem = r.reason)
            }
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) take(uri) }
    return remember(store) {
        DocumentAdder(
            launch = { state = DocumentAdder.State(); launcher.launch(arrayOf("*/*")) },
            state = { state },
            clear = { state = DocumentAdder.State() },
            stop = { job?.cancel(); state = DocumentAdder.State() },
            take = ::take,
        )
    }
}

fun DocRecord.ref() = DocRef(id, title)

/** A chat as something a loop can work from: each message is a place, under who said it. */
internal fun chatAsDocument(name: String, path: List<MessageNode>): ReadDocument {
    val said = path.filter { it.role == TurnRole.USER || it.role == TurnRole.ASSISTANT }
    return ReadDocument(
        name.ifBlank { "This chat" }, DocKind.CHAT,
        said.mapIndexedNotNull { i, n ->
            val text = Thinking.answer(n.content).trim()
            if (text.isEmpty()) null else DocSection("Message ${i + 1}", (if (n.role == TurnRole.USER) "You: " else "Answer: ") + text)
        },
        said.size,
    )
}

/** The documents on this phone: pick one to use, or add another. */
@Composable
fun DocumentsSheet(
    documents: List<DocRecord>,
    inUse: Set<String>,
    onUse: (DocRecord) -> Unit,
    onAdd: () -> Unit,
    onMakeLoop: ((DocRecord) -> Unit)?,
    onDelete: (DocRecord) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by remember { mutableStateOf<DocRecord?>(null) }
    var deleting by remember { mutableStateOf<DocRecord?>(null) }
    val c = LocalHyleColors.current
    ChatSheet(onDismiss) {
        val going = deleting
        val chosen = picked
        when {
            going != null -> Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    "Delete ${going.title} from Fonebrew?", style = MaterialTheme.typography.headlineSmall, color = c.textHigh,
                    textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
                )
                Text(
                    "Chats and loops that use it won't be able to read it any more. The file it came from stays where it is.",
                    style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center,
                )
                HylePill("Delete", { deleting = null; picked = null; onDelete(going) }, tone = HylePillTone.DANGER, height = 56.dp)
                HylePill("Take me back", { deleting = null }, tone = HylePillTone.TEXT)
            }
            chosen != null -> {
                SheetHeading(chosen.title)
                SheetRow(if (chosen.id in inUse) "Already in this chat" else "Use it in this chat", HyleGlyph.CHECK, enabled = chosen.id !in inUse, onClick = { onUse(chosen) })
                if (onMakeLoop != null) SheetRow("Make a loop from it", HyleGlyph.LOOP, onClick = { onMakeLoop(chosen) })
                SheetRow("Delete it", HyleGlyph.DELETE, onClick = { deleting = chosen })
            }
            else -> {
                SheetRow("Choose a file", HyleGlyph.ADD, "PDF, Word, slides, sheets, books, web pages, text", onClick = onAdd)
                if (documents.isNotEmpty()) SheetHeading("On this phone")
                documents.forEach { d ->
                    SheetRow(
                        d.title, HyleGlyph.DOCUMENT, d.size + if (d.id in inUse) "  ·  in this chat" else "",
                        trailing = { HyleGlyphButton(HyleGlyph.MORE, "More for ${d.title}", { picked = d }) },
                        onClick = { if (d.id in inUse) onDismiss() else onUse(d) },
                    )
                }
            }
        }
    }
}

/** What this chat answers from, above the composer, with the way to take it off. [cloud] names who in the cloud reads it. */
@Composable
fun ChatDocuments(documents: List<DocRef>, cloud: List<String>, onOpen: () -> Unit, onRemove: (String) -> Unit) {
    val c = LocalHyleColors.current
    val goes = SeveralModels.ofDocument(cloud)
    documents.forEach { doc ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 24.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HyleGlyphIcon(HyleGlyph.DOCUMENT, if (goes != null) LocalHyleRoles.current.cloudText else c.textMid, size = 18.dp)
            Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Documents", onClick = onOpen)) {
                Text(doc.title, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Which side of the glass the passages are on is always said, never only coloured.
                if (goes != null) Text(goes, style = MaterialTheme.typography.bodySmall, color = c.textMid)
            }
            HyleGlyphButton(HyleGlyph.CLOSE, "Stop using ${doc.title}", { onRemove(doc.id) }, size = 40.dp, glyphSize = 16.dp, tint = c.textMid)
        }
    }
}

/** Adding a file takes a moment, and sometimes fails: one line for either. */
@Composable
fun AddingLine(adder: DocumentAdder) {
    val c = LocalHyleColors.current
    val problem = adder.problem
    if (!adder.reading && problem == null) return
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 24.dp, end = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HyleGlyphIcon(HyleGlyph.DOCUMENT, c.textMid, size = 18.dp)
        Text(problem ?: "Reading it on this phone", style = MaterialTheme.typography.bodyMedium, color = if (problem != null) c.textHigh else c.textMid, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        HyleGlyphButton(HyleGlyph.CLOSE, if (problem != null) "Dismiss" else "Stop reading", { if (problem != null) adder.dismissProblem() else adder.cancel() }, size = 40.dp, glyphSize = 16.dp, tint = c.textMid)
    }
}

/** Under a reply: the places the model was given to read. Tap to read them yourself. */
@Composable
fun PlacesFooter(places: List<DocPlace>, missing: List<DocRef>, onOpen: (List<DocPlace>) -> Unit) {
    val c = LocalHyleColors.current
    places.groupBy { it.docId }.values.forEach { inDoc ->
        Text(
            "Read ${lowerFirst(Grounding.placesText(inDoc.map { it.label }))} of ${inDoc.first().docTitle}",
            style = MaterialTheme.typography.bodySmall, color = c.textMid,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClickLabel = "Read these places") { onOpen(inDoc) }
                .heightIn(min = 40.dp).padding(vertical = 10.dp),
        )
    }
    missing.forEach {
        Text("${it.title} is no longer on this phone, so this was answered without it", style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.padding(vertical = 6.dp))
    }
}

/** "Page 3" reads "page 3" inside a sentence; a heading keeps its own capital. */
internal fun lowerFirst(places: String): String =
    if (Regex("(Pages?|Slides?|Chapters?|Parts?|Messages?|Lines|Picture)\\b.*").matches(places)) places.replaceFirstChar { it.lowercase() } else "\u201C$places\u201D"

/** The places themselves: a PDF's page as it was printed, and the words that were read from it. */
@Composable
fun PlacesSheet(store: DocumentStore, places: List<DocPlace>, onDismiss: () -> Unit) {
    val c = LocalHyleColors.current
    val first = places.first()
    val records by store.documents.collectAsState()
    val pdf = records.firstOrNull { it.id == first.docId }?.kind == DocKind.PDF
    val found by produceState<List<Pair<DocPlace, String>>?>(null, places) {
        val sections = store.search(first.docId)?.document?.sections
        value = places.mapNotNull { p -> sections?.getOrNull(p.section)?.let { p to it.text } }
    }
    ChatSheet(onDismiss) {
        Text(first.docTitle, style = MaterialTheme.typography.headlineSmall, color = c.textHigh, modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() })
        val list = found
        if (list != null && list.isEmpty()) {
            Text("It is no longer on this phone.", style = MaterialTheme.typography.bodyLarge, color = c.textMid, modifier = Modifier.padding(24.dp))
        }
        list?.forEach { (place, text) ->
            SheetHeading(place.label)
            if (pdf) PagePicture(store, place)
            SelectionContainer {
                Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun PagePicture(store: DocumentStore, place: DocPlace) {
    val page = place.label.removePrefix("Page ").toIntOrNull() ?: return
    val picture by produceState<Bitmap?>(null, place) {
        value = withContext(Dispatchers.IO) { store.original(place.docId)?.let { PdfPictures.page(it, page - 1, 1080) } }
    }
    picture?.let {
        Image(
            it.asImageBitmap(), "${place.label} as it was printed", contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)),
        )
    }
}
