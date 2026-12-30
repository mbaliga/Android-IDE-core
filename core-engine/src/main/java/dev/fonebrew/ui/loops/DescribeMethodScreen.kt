// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.DocumentFetcher
import dev.fonebrew.data.docs.DocRecord
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.docs.DocumentExcerpt
import dev.fonebrew.domain.loop.DistillResult
import dev.fonebrew.domain.loop.Distiller
import dev.fonebrew.domain.loop.DocumentExtract
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.net.Trouble
import dev.fonebrew.inference.EngineGenerator
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetHeading
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.chat.appendSpoken
import dev.fonebrew.ui.chat.rememberDictation
import dev.fonebrew.ui.docs.AddingLine
import dev.fonebrew.ui.docs.DocumentAdder
import dev.fonebrew.ui.docs.rememberDocumentAdder
import dev.fonebrew.ui.rooms.OverRoomPage
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** What the method is read from: a document on this phone, or what was typed, said or pasted. */
private data class MethodSource(val doc: DocRecord?, val typed: String) {
    val address: Boolean get() = doc == null && (typed.startsWith("http://") || typed.startsWith("https://")) && typed.none(Char::isWhitespace)
    val name: String get() = doc?.title ?: if (address) typed else "your description"
    val empty: Boolean get() = doc == null && typed.isBlank()
}

/**
 * Copies the shape of a described way of working into a loop: who does what, in which order, and what
 * is checked. The model only says which shape it is; the loop itself is built here, so it always opens.
 * What comes out waits to be read, and an address is fetched only because it was typed and the button pressed.
 */
@Composable
internal fun DescribeMethodScreen(runnable: List<ModelSpec>, onBack: () -> Unit, onMade: (Loop) -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val scope = rememberCoroutineScope()
    val documents by container.documentStore.documents.collectAsState()
    val active by container.sessionStore.activeModelId.collectAsState()
    var typed by rememberSaveable { mutableStateOf("") }
    var docId by rememberSaveable { mutableStateOf<String?>(null) }
    var modelId by rememberSaveable { mutableStateOf<String?>(null) }
    var saying by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var choosingFile by remember { mutableStateOf(false) }
    var choosingModel by remember { mutableStateOf(false) }
    val adder = rememberDocumentAdder(container.documentStore) { docId = it.id; problem = null }
    val source = MethodSource(documents.firstOrNull { it.id == docId }, typed.trim())
    // The model the chat uses, then anything on this phone: a cloud model only when it was picked.
    val spec = runnable.firstOrNull { it.id == modelId } ?: runnable.firstOrNull { it.id == active } ?: runnable.firstOrNull { it.isOnDevice } ?: runnable.firstOrNull()

    fun make() {
        val with = spec ?: return
        problem = null
        job = scope.launch {
            try {
                makeFrom(container, source, with, { saying = it }).fold(onMade) { problem = it.message }
            } finally {
                saying = null
            }
        }
    }

    OverRoomPage("Describe a method", onBack) {
        SettingsSection(
            "How does it work?",
            info = "A method section, a recipe, a way your team works: anything that says who does what and in which order. " +
                "The model works out its shape and you get a loop with the same one, to read and change before it runs.",
        ) {
            MethodField(source, typed, { typed = it; problem = null }, { docId = null }, adder, enabled = saying == null, onFile = { choosingFile = true }, onProblem = { problem = it })
        }
        Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (spec != null) ModelLine(spec, if (source.doc != null) "The document" else "What you give it") { choosingModel = true }
            val said = saying ?: problem
            if (said != null) Text(said, style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textHigh, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (saying != null) HylePill("Stop", { job?.cancel() }, secondary = true, glyph = HyleGlyph.STOP)
            else HylePill(if (problem != null) "Try again" else "Make the loop", ::make, enabled = spec != null && !source.empty && !adder.reading, height = 56.dp)
        }
    }

    if (choosingFile) ChatSheet({ choosingFile = false }) {
        SheetRow("Choose a file", HyleGlyph.ADD, "PDF, Word, slides, sheets, books, web pages, text", onClick = { choosingFile = false; adder.pick() })
        if (documents.isNotEmpty()) SheetHeading("On this phone")
        documents.take(20).forEach { d -> SheetRow(d.title, HyleGlyph.DOCUMENT, d.size, onClick = { docId = d.id; choosingFile = false }) }
    }
    if (choosingModel) ModelChoices(runnable, "What you give it goes to it", { modelId = it }) { choosingModel = false }
}

/** The words themselves, or the document they are in. */
@Composable
private fun MethodField(
    source: MethodSource, typed: String, onTyped: (String) -> Unit, onDropDocument: () -> Unit, adder: DocumentAdder,
    enabled: Boolean, onFile: () -> Unit, onProblem: (String) -> Unit,
) {
    val c = LocalHyleColors.current
    val dictation = rememberDictation({ onTyped(appendSpoken(typed, it)) }, onProblem)
    if (source.doc != null) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HyleGlyphIcon(HyleGlyph.DOCUMENT, c.textMid)
            Column(Modifier.weight(1f)) {
                Text(source.doc.title, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(source.doc.size, style = MaterialTheme.typography.bodySmall, color = c.textMid)
            }
            HyleGlyphButton(HyleGlyph.CLOSE, "Don't use ${source.doc.title}", onDropDocument, enabled = enabled, tint = c.textMid)
        }
        return
    }
    HyleField(typed, onTyped, label = "Write it, paste it, or give a web address", singleLine = false, enabled = enabled, modifier = Modifier.fillMaxWidth())
    if (dictation.listening) SettingsNote(dictation.heard.ifBlank { "Listening" }, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    AddingLine(adder)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        HylePill("From a file", onFile, tone = HylePillTone.TEXT, glyph = HyleGlyph.DOCUMENT, enabled = enabled && !adder.reading)
        // Only where the phone can hear offline: words are never sent away to be recognised.
        if (dictation.available) {
            HylePill(
                if (dictation.listening) "Stop listening" else "Say it", dictation::toggle, tone = HylePillTone.TEXT,
                glyph = if (dictation.listening) HyleGlyph.STOP else HyleGlyph.MIC, enabled = enabled,
            )
        }
    }
}

/** Reads [source] and has [with] work out its shape. A failure's message is a finished sentence for the page. */
private suspend fun makeFrom(container: AppContainer, source: MethodSource, with: ModelSpec, say: (String) -> Unit): Result<Loop> {
    fun no(why: String) = Result.failure<Loop>(IllegalStateException(why))
    val jobId = container.backgroundJobs.start("A loop from ${source.name.take(60)}", "distill")
    var done = false
    try {
        val room = roomToRead(with.contextWindow)
        say(if (source.address) "Getting the page" else "Opening it")
        val text = when {
            source.doc != null -> {
                val document = container.documentStore.search(source.doc.id)?.document ?: return no("That document is no longer on this phone.")
                val part = DocumentExcerpt.of(document, room)
                say(if (part.whole) "Reading it" else "Reading the first ${maxOf(part.read, 1)} of ${part.total} places, which is what this model has room for")
                part.text
            }
            source.address -> {
                val page = DocumentFetcher().fetch(source.typed).getOrElse { return no(Trouble.of(it, "That page couldn't be reached.")) }
                say("Reading it")
                DocumentExcerpt.cut(DocumentExtract.plainText(page), room)
            }
            else -> { say("Reading it"); DocumentExcerpt.cut(source.typed, room) }
        }
        if (text.isBlank()) return no("There are no words in it to read.")
        val engine = container.engineProvider.engineFor(with) ?: return no("${with.displayName} can't run right now.")
        val made = Distiller(EngineGenerator(engine, with.modelPath, with.contextWindow, counted = { container.countCloud(with, engine, "reading") })).distill(
            source = text, sourceLabel = source.name, distilledBy = with.displayName,
            distilledOn = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()), id = UUID.randomUUID().toString(), now = System.currentTimeMillis(),
        )
        return when (made) {
            is DistillResult.Ok -> { done = true; Result.success(made.loop) }
            is DistillResult.Failed -> no("${with.displayName} couldn't find steps in that. Say who does what and in which order, or try a larger model.")
        }
    } catch (e: CancellationException) {
        done = true
        throw e
    } catch (e: Exception) {
        return no(Trouble.of(e, "The model stopped before it finished."))
    } finally {
        container.backgroundJobs.finish(jobId, failed = !done)
    }
}
