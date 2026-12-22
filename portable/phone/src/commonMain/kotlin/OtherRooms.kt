// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.data.AgentChoices
import dev.fonebrew.data.Participant
import dev.fonebrew.data.entity.TaskEntity
import dev.fonebrew.domain.tasks.TaskState
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.search.SearchKind
import dev.fonebrew.ui.search.SearchResultsPresenter
import dev.fonebrew.ui.search.AskState
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

// Incognito: a chat that is never written down.
class UiPrivateTurn(val id: Int, val mine: Boolean, val text: String, val blocks: List<UiBlock>, val stopped: Boolean, val live: Boolean)
class IncognitoState(val open: Boolean, val model: String, val cloud: Boolean, val modelId: String?, val turns: List<UiPrivateTurn>, val draft: String, val writing: Boolean, val problem: String?)

class IncognitoRoom internal constructor(private val f: Fonebrew) {
    private val c = f.container
    val state: Feed<IncognitoState> = combine(c.incognito.state, MutableStateFlow(0)) { s, _ ->
        val spec = s?.modelId?.let(c.modelRegistry::byId)
        val turns = s?.turns.orEmpty().mapIndexed { i, t -> UiPrivateTurn(i, t.mine, t.text, if (t.mine) emptyList() else Blocks.of(t.text), t.stopped, false) } +
            listOfNotNull(s?.writing?.let { UiPrivateTurn(100_000, false, it, Blocks.of(dev.fonebrew.domain.markdown.StreamingMarkdown.reconcile(it).text), false, true) })
        IncognitoState(s != null, spec?.displayName?.removePrefix("☁")?.trim() ?: "No model", spec?.isOnDevice == false, s?.modelId, turns, s?.draft.orEmpty(), s?.writing != null, s?.problem)
    }.feed(f.scope, IncognitoState(false, "", false, null, emptyList(), "", false, null))
    fun open() = c.openIncognito()
    fun close() = c.incognito.close()
    fun draft(text: String) = c.incognito.draft(text)
    fun use(modelId: String) = c.incognito.use(modelId)
    fun send() = c.incognito.send()
    fun again() = c.incognito.again()
    fun stop() = c.incognito.stop()
}

// To-do
class UiTask(val id: String, val title: String, val done: Boolean, val due: String?, val late: Boolean, val fromChat: Boolean)
class TodoState(val open: List<UiTask>, val done: List<UiTask>)
class TodoRoom internal constructor(private val f: Fonebrew) {
    private val store = f.container.taskStore
    private val all = MutableStateFlow<List<TaskEntity>>(emptyList())
    init { f.go { store.tasks.collect { all.value = it } } }
    val state: Feed<TodoState> = combine(all, MutableStateFlow(0)) { list, _ ->
        TodoState(list.filter { it.state != TaskState.DONE }.sortedBy { it.orderKey }.map(::row), list.filter { it.state == TaskState.DONE }.sortedByDescending { it.doneAt ?: 0L }.map(::row))
    }.feed(f.scope, TodoState(emptyList(), emptyList()))
    private fun row(t: TaskEntity): UiTask {
        val due = t.dueAt; val days = due?.let { dayOf(it) - dayOf(System.currentTimeMillis()) }
        return UiTask(t.id, t.title, t.state == TaskState.DONE, days?.let { when { it < 0 -> "Was due ${ago(due)}"; it == 0L -> "Due today"; it == 1L -> "Due tomorrow"; else -> "Due in $it days" } }, days != null && days < 0 && t.state != TaskState.DONE, t.source != dev.fonebrew.domain.tasks.TaskSource.MANUAL)
    }
    private fun dayOf(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
    private fun with(id: String, body: suspend (TaskEntity) -> Unit) { all.value.firstOrNull { it.id == id }?.let { t -> f.go { body(t) } } }
    fun add(title: String) { if (title.isNotBlank()) f.go { store.create(title.trim()) } }
    fun toggle(id: String) = with(id) { store.toggleDone(it) }
    fun rename(id: String, title: String) = with(id) { if (title.isNotBlank()) store.rename(it, title.trim()) }
    fun delete(id: String) = with(id) { store.delete(it) }
    /** [days] from today, or a negative number for no date. */
    fun due(id: String, days: Int) = with(id) {
        val zone = java.time.ZoneId.systemDefault()
        store.setDueAt(it, if (days < 0) null else java.time.LocalDate.now(zone).plusDays(days.toLong()).atTime(23, 59).atZone(zone).toInstant().toEpochMilli())
    }
    fun move(id: String, toIndex: Int) {
        val list = all.value.filter { it.state != TaskState.DONE }.sortedBy { it.orderKey }.toMutableList()
        val from = list.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        val t = list.removeAt(from); val at = toIndex.coerceIn(0, list.size)
        f.go { store.reorder(t, list.getOrNull(at - 1)?.orderKey, list.getOrNull(at)?.orderKey) }
    }
}

// Search
class UiHit(val id: String, val title: String, val snippet: String, val detail: String, val kind: String)
class SearchState(val words: String, val hits: List<UiHit>, val none: Boolean, val canAsk: Boolean, val askWith: String?, val askCloud: Boolean, val answer: UiAnswer?)
class UiAnswer(val blocks: List<UiBlock>, val busy: Boolean, val problem: String?, val sources: List<UiHit>)

class SearchRoom internal constructor(private val f: Fonebrew) {
    private val c = f.container
    private val words = MutableStateFlow(""); private val hits = MutableStateFlow<List<UiHit>>(emptyList()); private val looked = MutableStateFlow("")
    private val answer = MutableStateFlow<UiAnswer?>(null); private var looking: Job? = null; private var asking: Job? = null
    private val answerer = dev.fonebrew.ui.search.Answerer.from(c)
    val state: Feed<SearchState> = combine(words, hits, looked, answer, answerer.model) { w, h, l, a, m ->
        val spec = m
        SearchState(w, h, w.isNotBlank() && l == w && h.isEmpty(), spec != null && w.trim().split(' ').size > 1, spec?.displayName?.removePrefix("☁")?.trim(), spec?.isOnDevice == false, a)
    }.feed(f.scope, SearchState("", emptyList(), false, false, null, false, null))

    /** Keeps the index in step with chats, loops and to-dos. */
    internal fun start() { f.go { c.searchRepository.keepIndexFresh() } }
    fun type(text: String) {
        words.value = text; answer.value = null; asking?.cancel(); looking?.cancel()
        if (text.isBlank()) { hits.value = emptyList(); looked.value = ""; return }
        looking = f.go { delay(180); find(text) }
    }
    private suspend fun find(text: String) {
        val now = System.currentTimeMillis(); val zone = java.time.ZoneId.systemDefault()
        val q = dev.fonebrew.domain.search.query.QueryParser.parse(text, now, zone)
        var found = c.searchRepository.search(q, now, zone = zone)
        // Plain words also look through loops and to-dos, which the search itself keeps behind loop: and task:.
        val plain = text.trim().split(Regex("\\s+"))
        if (plain.none { w -> w.any { it in ":\"()/" } }) for (kind in listOf("task", "loop"))
            found = found + c.searchRepository.search(dev.fonebrew.domain.search.query.QueryParser.parse("$kind: ${plain.joinToString(" ")}", now, zone), now, 20, zone)
        hits.value = SearchResultsPresenter.present(found, now, zone, java.util.Locale.getDefault(), text).map { r ->
            UiHit(r.convId, r.title, r.snippet, listOf(kind(r.kind), r.relativeTime).filter { it.isNotEmpty() }.joinToString("  ·  "), when (r.kind) { SearchKind.LOOP -> "loop"; SearchKind.TASK -> "task"; else -> "chat" })
        }
        looked.value = text
    }
    private fun kind(k: SearchKind) = when (k) { SearchKind.LOOP -> "Loop"; SearchKind.TASK -> "To-do"; SearchKind.IMAGE -> "Picture"; else -> "Chat" }
    /** Asks a model to answer from what is on this phone, saying where each part came from. */
    fun ask() {
        val q = words.value.trim().ifEmpty { return }
        asking?.cancel()
        asking = f.go {
            answerer.answer(q).collect { s ->
                answer.value = when (s) {
                    AskState.Looking -> UiAnswer(emptyList(), true, null, emptyList())
                    AskState.NothingFound -> UiAnswer(emptyList(), false, "Nothing on this device bears on that, so no model was asked.", emptyList())
                    is AskState.Failed -> UiAnswer(emptyList(), false, s.reason, emptyList())
                    is AskState.Answer -> UiAnswer(Blocks.of(dev.fonebrew.domain.markdown.StreamingMarkdown.reconcile(s.text).text), !s.done, null, s.sources.map { x -> UiHit(x.chatId ?: x.passage.docId, x.passage.docTitle, x.passage.label, "${x.number}", if (x.chatId != null) "chat" else "document") })
                }
            }
        }
    }
    fun leaveAnswer() { asking?.cancel(); answer.value = null }
}

// Voices: who answers
class UiVoice(val id: String, val name: String, val how: String, val remembers: String, val modelId: String?, val model: String, val on: Boolean, val documents: List<UiRow>)
class VoicesState(val voices: List<UiVoice>, val models: List<UiModel>)
class VoicesRoom internal constructor(private val f: Fonebrew) {
    private val c = f.container; private val store = c.councilStore
    val state: Feed<VoicesState> = combine(store.participants, c.localModelStore.models, c.providerStore.providers) { list, _, _ ->
        VoicesState(list.map(::row), f.models.runnable())
    }.feed(f.scope, VoicesState(store.participants.value.map(::row), emptyList()))
    private fun row(p: Participant) = UiVoice(p.id, p.name, p.instructions, p.memory, p.modelId, p.modelId?.let { c.modelRegistry.byId(it)?.displayName?.removePrefix("☁")?.trim() ?: "Its model is gone" } ?: "The chat's model", p.on, p.documents.map { UiRow(it.id, it.title, null) })
    fun turn(id: String, on: Boolean) = store.turnOn(store.participants.value.filter { if (it.id == id) on else it.on }.map { it.id }.toSet())
    fun remove(id: String) = store.remove(id)
    /** An empty [id] makes a new voice. */
    fun save(id: String, name: String, how: String, remembers: String, modelId: String?, documentIds: List<String>) {
        if (name.isBlank()) return
        val had = store.participants.value.firstOrNull { it.id == id }
        val docs = documentIds.mapNotNull { d -> c.documentStore.documents.value.firstOrNull { it.id == d }?.let { DocRef(it.id, it.title) } ?: had?.documents?.firstOrNull { it.id == d } }
        store.put(Participant(had?.id ?: UUID.randomUUID().toString(), name.trim(), how.trim(), modelId?.ifEmpty { null }, remembers.trim(), docs, had?.on ?: true))
    }
}

internal fun AgentChoices.settled(cloud: Boolean, priced: Boolean) = !cloud || (spendingSettled && (priced || noSpendLimit))
