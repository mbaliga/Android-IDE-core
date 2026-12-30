// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import dev.fonebrew.domain.docs.Procedure
import dev.fonebrew.domain.docs.DocumentProcedures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.DocumentFetcher
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.data.docs.DocRecord
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.docs.DocumentLoopPlanner
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.PlanResult
import dev.fonebrew.domain.docs.ProposedLoop
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.net.Trouble
import dev.fonebrew.inference.EngineGenerator
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.docs.AddingLine
import dev.fonebrew.ui.docs.lowerFirst
import dev.fonebrew.ui.docs.ref
import dev.fonebrew.ui.docs.rememberDocumentAdder
import dev.fonebrew.ui.rooms.RoomHeader
import dev.fonebrew.ui.theme.ModelMark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Tokens of document a model is handed per request, leaving room for its instructions and answer. */
internal fun roomToRead(contextWindow: Int): Int = (contextWindow - 1_500).coerceIn(700, 24_000)

/** "Make this loop", "Make 2 loops". */
internal fun makeLabel(count: Int): String = if (count == 1) "Make this loop" else "Make $count loops"

/** "3 steps, from pages 3 to 5", or just the steps when it uses the whole document. */
internal fun proposalDetail(loop: ProposedLoop, labels: List<String>): String {
    val steps = if (loop.steps.size == 1) "1 step" else "${loop.steps.size} steps"
    val places = Grounding.placesText(loop.sections.mapNotNull(labels::getOrNull))
    return if (places.isEmpty()) steps else "$steps, from ${lowerFirst(places)}"
}

/**
 * Turns a document into loops: choose it, say what you want or leave that to the model, keep the
 * suggestions you like. Nothing runs from here; what is made waits in the library to be read first.
 */
@Composable
internal fun DocumentLoopScreen(
    runnable: List<ModelSpec>,
    initialDocId: String?,
    onBack: () -> Unit,
    onMade: (List<Loop>) -> Unit,
    onAsk: ((DocRef) -> Unit)?,
    /** The other way in: describe a method and have its shape copied. */
    onDescribe: () -> Unit,
) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val store = container.documentStore
    val documents by store.documents.collectAsState()
    var docId by rememberSaveable { mutableStateOf(initialDocId) }
    LaunchedEffect(initialDocId) { if (initialDocId != null) docId = initialDocId }
    val doc = documents.firstOrNull { it.id == docId }

    Column(Modifier.fillMaxSize()) {
        if (doc == null) {
            RoomHeader("A loop from a document", onBack = onBack)
            ChooseDocument(documents, onChosen = { docId = it.id }, onDescribe = onDescribe)
        } else {
            RoomHeader("A loop from a document", onBack = { if (initialDocId != null) onBack() else docId = null })
            PlanFromDocument(doc, runnable, onMade, onAsk)
        }
    }
}

/** The last loops a model suggested, for as long as the app runs. */
private object Suggested {
    var last: Pair<String, PlanResult.Ok>? = null
    fun of(docId: String) = last?.takeIf { it.first == docId }?.second
}

@Composable
private fun ColumnScope.ChooseDocument(documents: List<DocRecord>, onChosen: (DocRecord) -> Unit, onDescribe: () -> Unit) {
    val c = LocalHyleColors.current
    val store = (LocalContext.current.applicationContext as FonebrewApp).container.documentStore
    val scope = rememberCoroutineScope()
    val adder = rememberDocumentAdder(store, onChosen)
    var pasted by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val address = pasted.trim().let { it.startsWith("http://") || it.startsWith("https://") } && pasted.trim().none(Char::isWhitespace)

    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        Text(
            "Give it something to work from", style = MaterialTheme.typography.headlineMedium, color = c.textHigh,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).semantics { heading() },
        )
        SheetRow("Choose a file", HyleGlyph.ADD, "PDF, Word, slides, sheets, books, web pages, text", enabled = !adder.reading, onClick = adder::pick)
        AddingLine(adder)
        if (documents.isNotEmpty()) {
            Text("On this phone", style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.padding(start = 24.dp, top = 20.dp, bottom = 4.dp).semantics { heading() })
            documents.take(20).forEach { d -> SheetRow(d.title, HyleGlyph.DOCUMENT, d.size, onClick = { onChosen(d) }) }
        }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HyleField(
                pasted, { pasted = it; problem = null }, "Or paste text, or a web address",
                singleLine = false, enabled = !busy, error = problem, modifier = Modifier.fillMaxWidth(),
            )
            if (pasted.isNotBlank()) {
                HylePill(
                    when { busy && address -> "Getting the page"; busy -> "Reading it"; address -> "Get this page"; else -> "Use this text" },
                    {
                        val text = pasted.trim()
                        busy = true
                        scope.launch {
                            val got = if (address) DocumentFetcher().fetch(text) else Result.success(text)
                            val page = got.getOrNull()
                            if (page == null) problem = Trouble.of(got.exceptionOrNull(), "That page couldn't be reached.")
                            else when (val r = store.addText(page, if (address) "${text.substringAfter("://").substringBefore('/')}.html" else firstWords(text))) {
                                is AddResult.Added -> { pasted = ""; onChosen(r.record) }
                                is AddResult.Failed -> problem = r.reason
                            }
                            busy = false
                        }
                    },
                    enabled = !busy,
                )
            }
        }
        HylePill("Describe a method instead", onDescribe, tone = HylePillTone.TEXT, modifier = Modifier.padding(start = 12.dp, top = 16.dp))
    }
}

/** Pasted text has no name, so it goes by how it starts. */
internal fun firstWords(text: String): String =
    text.trim().lineSequence().first().split(Regex("\\s+")).take(6).joinToString(" ").trimEnd('.', ',', ':', ';').take(48).ifEmpty { "Pasted text" }

private sealed interface Planning {
    data object Idle : Planning
    data class Working(val saying: String) : Planning
    data class Done(val result: PlanResult.Ok) : Planning
    data class Failed(val reason: String) : Planning
}

@Composable
private fun ColumnScope.PlanFromDocument(
    doc: DocRecord,
    runnable: List<ModelSpec>,
    onMade: (List<Loop>) -> Unit,
    onAsk: ((DocRef) -> Unit)?,
) {
    val c = LocalHyleColors.current
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val scope = rememberCoroutineScope()
    var wish by rememberSaveable(doc.id) { mutableStateOf("") }
    // Suggestions cost time or money to make, so they are still here after a look somewhere else.
    var planning by remember(doc.id) { mutableStateOf(Suggested.of(doc.id)?.let(Planning::Done) ?: Planning.Idle) }
    var kept by remember(doc.id) { mutableStateOf(Suggested.of(doc.id)?.loops?.indices?.toSet().orEmpty()) }
    var labels by remember(doc.id) { mutableStateOf(emptyList<String>()) }
    var choosingModel by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val active by container.sessionStore.activeModelId.collectAsState()
    var modelId by rememberSaveable { mutableStateOf<String?>(null) }
    // The model the chat uses, then anything on this phone: a cloud model only when it was picked.
    val spec = runnable.firstOrNull { it.id == modelId } ?: runnable.firstOrNull { it.id == active } ?: runnable.firstOrNull { it.isOnDevice } ?: runnable.firstOrNull()

    // The document's own numbered procedures, found without a model.
    var procedures by remember(doc.id) { mutableStateOf(emptyList<Procedure>()) }
    var picked by remember(doc.id) { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(doc.id) {
        val document = container.documentStore.search(doc.id)?.document ?: return@LaunchedEffect
        procedures = withContext(Dispatchers.Default) { DocumentProcedures.find(document) }
        labels = document.sections.map { it.label }
    }
    fun make(loops: List<ProposedLoop>, by: String) {
        scope.launch {
            val document = container.documentStore.search(doc.id)?.document ?: return@launch
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val at = System.currentTimeMillis()
            onMade(loops.map { DocumentLoopPlanner.build(it, doc.id, document, UUID.randomUUID().toString(), by, today, at) })
        }
    }

    fun suggest() {
        val with = spec ?: return
        job = scope.launch {
            planning = Planning.Working("Opening it")
            val jobId = container.backgroundJobs.start("Loops from ${doc.title}", "distill")
            planning = try {
                val search = container.documentStore.search(doc.id)
                val engine = container.engineProvider.engineFor(with)
                when {
                    search == null -> Planning.Failed("That document is no longer on this phone.")
                    engine == null -> Planning.Failed("${with.displayName} can't run right now.")
                    else -> {
                        labels = search.document.sections.map { it.label }
                        val planner = DocumentLoopPlanner(EngineGenerator(engine, with.modelPath, with.contextWindow, counted = { container.countCloud(with, engine, "reading") }), roomToRead(with.contextWindow))
                        when (val r = planner.plan(search, wish) { planning = Planning.Working(it) }) {
                            is PlanResult.Ok -> { Suggested.last = doc.id to r; kept = r.loops.indices.toSet(); Planning.Done(r) }
                            is PlanResult.Failed -> Planning.Failed(r.reason)
                        }
                    }
                }
            } catch (e: CancellationException) {
                container.backgroundJobs.finish(jobId)
                planning = Planning.Idle
                throw e
            } catch (e: Exception) {
                Planning.Failed(Trouble.of(e, "The model stopped before it finished."))
            }
            container.backgroundJobs.finish(jobId, failed = planning is Planning.Failed)
        }
    }

    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(doc.title, style = MaterialTheme.typography.headlineMedium, color = c.textHigh, modifier = Modifier.semantics { heading() })
            Text("${doc.size}, read on this phone", style = MaterialTheme.typography.bodyMedium, color = c.textMid)
        }
        when (val p = planning) {
            Planning.Idle, is Planning.Failed -> {
                if (procedures.isNotEmpty()) {
                    Column {
                        Text(
                            if (procedures.size == 1) "It sets out one procedure" else "It sets out ${procedures.size} procedures",
                            style = MaterialTheme.typography.titleMedium, color = c.textHigh, modifier = Modifier.semantics { heading() },
                        )
                        Text("Each one you pick becomes a loop with the document's own steps.", style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
                        procedures.forEachIndexed { i, proc ->
                            Proposal(
                                proc.name, null, "${proc.steps.size} steps" + Grounding.placesText(proc.sections.mapNotNull(labels::getOrNull)).let { if (it.isEmpty() || it == proc.name) "" else ", from ${lowerFirst(it)}" },
                                i in picked,
                            ) { on -> picked = if (on) picked + i else picked - i }
                        }
                    }
                    Text("Or have a model read it", style = MaterialTheme.typography.titleMedium, color = c.textHigh, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
                }
                HyleField(
                    wish, { wish = it }, "What should it do?", singleLine = false, modifier = Modifier.fillMaxWidth(),
                    supportingText = "Leave it empty and it will suggest a few",
                )
                if (spec != null) ModelLine(spec) { choosingModel = true }
                if (p is Planning.Failed) Text(p.reason, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                HylePill(if (p is Planning.Failed) "Try again" else if (wish.isBlank()) "Suggest loops" else "Draft the loop", ::suggest, enabled = spec != null, height = 56.dp)
            }
            is Planning.Working -> {
                Text(p.saying, style = MaterialTheme.typography.titleMedium, color = c.textHigh, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                HylePill("Stop", { job?.cancel() }, secondary = true, glyph = HyleGlyph.STOP)
            }
            is Planning.Done -> {
                p.result.loops.forEachIndexed { i, loop ->
                    Proposal(loop.name, loop.goal, proposalDetail(loop, labels), i in kept) { on -> kept = if (on) kept + i else kept - i }
                }
                if (p.result.sectionsRead < p.result.sectionsTotal) {
                    Text(
                        "It read ${p.result.sectionsRead} of ${p.result.sectionsTotal} places to suggest these. When a loop runs, each step looks things up in all of them.",
                        style = MaterialTheme.typography.bodySmall, color = c.textMid,
                    )
                }
            }
        }
        if (planning !is Planning.Working && onAsk != null) {
            HylePill("Ask it something instead", { onAsk(doc.ref()) }, tone = HylePillTone.TEXT, modifier = Modifier.padding(start = 0.dp))
        }
    }
    val done = planning as? Planning.Done
    if (done != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HylePill(
                makeLabel(maxOf(kept.size, 1)),
                { make(kept.sorted().map(done.result.loops::get), spec?.displayName.orEmpty()) },
                enabled = kept.isNotEmpty(), height = 56.dp,
            )
            HylePill("Start over", { Suggested.last = null; planning = Planning.Idle }, tone = HylePillTone.TEXT)
        }
    }
    if (done == null && planning !is Planning.Working && picked.isNotEmpty()) {
        HylePill(
            makeLabel(picked.size), { make(picked.sorted().map { DocumentProcedures.loop(procedures[it]) }, "Fonebrew") },
            height = 56.dp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
    }
    if (choosingModel) ModelChoices(runnable, "The document goes to it", { modelId = it }) { choosingModel = false }
}

/** The models that can read something here, with [cloudNote] on each that would be sent it. */
@Composable
internal fun ModelChoices(runnable: List<ModelSpec>, cloudNote: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ChatSheet(onDismiss) {
        runnable.forEach { m ->
            SheetRow(
                m.displayName, detail = if (m.isOnDevice) "On this phone" else "In the cloud. $cloudNote",
                lead = { ModelMark(cloud = !m.isOnDevice, size = 11.dp) }, onClick = { onPick(m.id); onDismiss() },
            )
        }
    }
}

/** Which model reads it, where, and the way to another. [what] is what a cloud model would be sent. */
@Composable
internal fun ModelLine(spec: ModelSpec, what: String = "The document", onChange: () -> Unit) {
    val c = LocalHyleColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ModelMark(cloud = !spec.isOnDevice, size = 11.dp)
        Column(Modifier.weight(1f)) {
            Text(spec.displayName, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
            Text(
                if (spec.isOnDevice) "Reads it on this phone" else "$what goes to this cloud model",
                style = MaterialTheme.typography.bodySmall, color = c.textMid,
            )
        }
        HylePill("Change", onChange, tone = HylePillTone.TEXT)
    }
}

@Composable
private fun Proposal(name: String, goal: String?, detail: String, kept: Boolean, onKeep: (Boolean) -> Unit) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).toggleable(kept, role = Role.Checkbox, onValueChange = onKeep).heightIn(min = 72.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Kept or not is a tick or an empty place, never a colour alone.
        HyleGlyphIcon(if (kept) HyleGlyph.CHECK else HyleGlyph.ADD, if (kept) c.violet else c.textMid, modifier = Modifier.padding(top = 4.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.titleLarge, color = if (kept) c.textHigh else c.textMid)
            if (goal != null) Text(goal, style = MaterialTheme.typography.bodyMedium, color = if (kept) c.textHigh else c.textMid)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textMid)
        }
    }
}
