// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.portable.Here
import dev.fonebrew.data.DocumentFetcher
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.data.docs.DocRecord
import dev.fonebrew.domain.docs.DocumentExcerpt
import dev.fonebrew.domain.docs.DocumentLoopPlanner
import dev.fonebrew.domain.docs.DocumentProcedures
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.PlanResult
import dev.fonebrew.domain.docs.Procedure
import dev.fonebrew.domain.docs.ProposedLoop
import dev.fonebrew.domain.loop.DistillResult
import dev.fonebrew.domain.loop.Distiller
import dev.fonebrew.domain.loop.DocumentExtract
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.inference.EngineGenerator
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

class UiProposal(val id: Int, val name: String, val goal: String?, val detail: String, val picked: Boolean)
class DocumentsState(
    val all: List<UiRow>, val adding: String?, val problem: String?,
    val openId: String?, val title: String, val size: String, val procedures: List<UiProposal>, val proposals: List<UiProposal>, val read: String?,
    val model: UiModel?, val saying: String?, val planProblem: String?, val planned: Boolean,
)

/** Documents kept on this phone, and the loops made from them. */
class DocumentsRoom internal constructor(private val f: Fonebrew) {
    private val c = f.container; private val store = c.documentStore
    private class Page(
        val doc: DocRecord? = null, val procedures: List<Procedure> = emptyList(), val labels: List<String> = emptyList(), val picked: Set<Int> = emptySet(),
        val plan: PlanResult.Ok? = null, val kept: Set<Int> = emptySet(), val saying: String? = null, val problem: String? = null, val modelId: String? = null,
    ) {
        fun with(procedures: List<Procedure> = this.procedures, labels: List<String> = this.labels, picked: Set<Int> = this.picked, plan: PlanResult.Ok? = this.plan, kept: Set<Int> = this.kept, saying: String? = this.saying, problem: String? = this.problem, modelId: String? = this.modelId) = Page(doc, procedures, labels, picked, plan, kept, saying, problem, modelId)
    }
    private val page = MutableStateFlow(Page()); private val adding = MutableStateFlow<Pair<String?, String?>>(null to null); private var job: Job? = null

    val state: Feed<DocumentsState> = combine(store.documents, page, adding, c.localModelStore.models, c.providerStore.providers) { docs, p, (busy, problem), _, _ ->
        DocumentsState(
            docs.map { UiRow(it.id, it.title, it.size) }, busy, problem, p.doc?.id, p.doc?.title.orEmpty(), p.doc?.let { "${it.size}, read on this ${Here.kind}" }.orEmpty(),
            p.procedures.mapIndexed { i, x -> UiProposal(i, x.name, null, count(x.steps.size, "step") + places(x.sections, p.labels, x.name), i in p.picked) },
            p.plan?.loops.orEmpty().mapIndexed { i, x -> UiProposal(i, x.name, x.goal, count(x.steps.size, "step") + places(x.sections, p.labels, ""), i in p.kept) },
            p.plan?.takeIf { it.sectionsRead < it.sectionsTotal }?.let { "It read ${it.sectionsRead} of ${it.sectionsTotal} places to suggest these. When a loop runs, each step looks things up in all of them." },
            spec()?.let { f.models.row(it, true) }, p.saying, p.problem, p.plan != null,
        )
    }.feed(f.scope, DocumentsState(emptyList(), null, null, null, "", "", emptyList(), emptyList(), null, null, null, null, false))
    private fun places(sections: List<Int>, labels: List<String>, unless: String) = Grounding.placesText(sections.mapNotNull(labels::getOrNull)).let { if (it.isEmpty() || it == unless) "" else ", from ${it.replaceFirstChar { ch -> ch.lowercase() }}" }
    private fun spec(): ModelSpec? = c.loopRunner.models().let { m -> m.firstOrNull { it.id == page.value.modelId } ?: m.firstOrNull { it.id == c.sessionStore.activeModelId.value } ?: m.firstOrNull { it.isOnDevice } ?: m.firstOrNull() }

    /** Reads a file picked on this phone and keeps its text. [then] gets the document's id. */
    fun add(path: String, name: String, then: (String) -> Unit) = adding("Reading $name", then) { store.add(File(path).inputStream(), name) }
    fun addText(text: String, then: (String) -> Unit) {
        val t = text.trim(); val address = (t.startsWith("http://") || t.startsWith("https://")) && t.none(Char::isWhitespace)
        adding(if (address) "Getting the page" else "Reading it", then) {
            val body = if (address) DocumentFetcher().fetch(t).getOrNull() ?: return@adding AddResult.Failed("That page couldn't be reached.") else t
            store.addText(body, if (address) "${t.substringAfter("://").substringBefore('/')}.html" else firstWords(t))
        }
    }
    private fun firstWords(t: String) = t.lineSequence().first().split(Regex("\\s+")).take(6).joinToString(" ").trimEnd('.', ',', ':', ';').take(48).ifEmpty { "Pasted text" }
    private fun adding(says: String, then: (String) -> Unit, body: suspend () -> AddResult) {
        f.go {
            adding.value = says to null
            val r = try { body() } catch (e: CancellationException) { throw e } catch (e: Exception) { AddResult.Failed(e.message ?: "That file couldn't be read.") }
            when (r) { is AddResult.Added -> { adding.value = null to null; then(r.record.id) }; is AddResult.Failed -> adding.value = null to r.reason }
        }
    }
    fun remove(id: String) { f.go { store.remove(id); if (page.value.doc?.id == id) page.value = Page() } }

    fun open(id: String) {
        job?.cancel(); val d = store.documents.value.firstOrNull { it.id == id } ?: return
        page.value = Page(d)
        f.go {
            val doc = store.search(id)?.document ?: return@go
            val found = withContext(Dispatchers.Default) { DocumentProcedures.find(doc) }
            if (page.value.doc?.id == id) page.value = page.value.with(procedures = found, labels = doc.sections.map { it.label })
        }
    }
    fun close() { job?.cancel(); page.value = Page() }
    fun useModel(id: String) { page.value = page.value.with(modelId = id) }
    fun pick(id: Int) { page.value = page.value.let { p -> p.with(picked = if (id in p.picked) p.picked - id else p.picked + id) } }
    fun keep(id: Int) { page.value = page.value.let { p -> p.with(kept = if (id in p.kept) p.kept - id else p.kept + id) } }
    fun startOver() { page.value = page.value.with(plan = null, problem = null) }
    fun stop() { job?.cancel() }

    fun suggest(wish: String) {
        val with = spec() ?: return; val doc = page.value.doc ?: return
        job?.cancel()
        job = f.go {
            page.value = page.value.with(saying = "Opening it", problem = null, plan = null)
            val work = c.backgroundJobs.start("Loops from ${doc.title}", "distill"); var bad: String? = null
            try {
                val search = store.search(doc.id); val engine = c.engineProvider.engineFor(with)
                when {
                    search == null -> bad = "That document is no longer on this ${Here.kind}."
                    engine == null -> bad = "${with.displayName} can't run right now."
                    else -> when (val r = DocumentLoopPlanner(EngineGenerator(engine, with.modelPath, with.contextWindow), room(with.contextWindow)).plan(search, wish) { s -> page.value = page.value.with(saying = s) }) {
                        is PlanResult.Ok -> page.value = page.value.with(plan = r, kept = r.loops.indices.toSet())
                        is PlanResult.Failed -> bad = r.reason
                    }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { bad = e.message ?: "The model stopped before it finished." } finally {
                page.value = page.value.with(saying = null, problem = bad); c.backgroundJobs.finish(work, failed = bad != null)
            }
        }
    }
    private fun room(window: Int) = (window - 1_500).coerceIn(700, 24_000)

    /** Makes the picked loops; [then] gets how many. */
    fun make(then: (Int) -> Unit) {
        val p = page.value; val doc = p.doc ?: return
        val chosen: List<ProposedLoop> = p.plan?.let { r -> p.kept.sorted().map(r.loops::get) } ?: p.picked.sorted().map { DocumentProcedures.loop(p.procedures[it]) }
        val by = if (p.plan != null) spec()?.displayName.orEmpty() else "Fonebrew"
        f.go {
            val text = store.search(doc.id)?.document ?: return@go; val now = System.currentTimeMillis()
            f.loops.keep(chosen.map { DocumentLoopPlanner.build(it, doc.id, text, UUID.randomUUID().toString(), by, today(), now) })
            page.value = Page(); then(chosen.size)
        }
    }
    private fun today() = java.time.LocalDate.now().toString()

    /** A loop with the shape of a method somebody described. */
    fun describe(text: String, then: (String) -> Unit) {
        val with = spec() ?: return; job?.cancel()
        job = f.go {
            page.value = page.value.with(saying = "Reading it", problem = null); var bad: String? = null
            try {
                val t = text.trim(); val address = (t.startsWith("http://") || t.startsWith("https://")) && t.none(Char::isWhitespace)
                val source = if (address) DocumentExtract.plainText(DocumentFetcher().fetch(t).getOrNull() ?: throw IllegalStateException("That page couldn't be reached.")) else t
                val engine = c.engineProvider.engineFor(with) ?: throw IllegalStateException("${with.displayName} can't run right now.")
                when (val r = Distiller(EngineGenerator(engine, with.modelPath, with.contextWindow)).distill(source = DocumentExcerpt.cut(source, room(with.contextWindow)), sourceLabel = if (address) t else "your description", distilledBy = with.displayName, distilledOn = today(), id = UUID.randomUUID().toString(), now = System.currentTimeMillis())) {
                    is DistillResult.Ok -> { f.loops.keep(listOf(r.loop)); then(r.loop.id) }
                    is DistillResult.Failed -> bad = "${with.displayName} couldn't find steps in that. Say who does what and in which order, or try a larger model."
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { bad = e.message ?: "The model stopped before it finished." } finally { page.value = page.value.with(saying = null, problem = bad) }
        }
    }
}
