// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.domain.library.ConvSort
import dev.fonebrew.domain.library.ConversationProjection
import dev.fonebrew.domain.library.Conversations as Library
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.TreeFork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

class UiChat(val id: String, val title: String, val detail: String, val starred: Boolean, val archived: Boolean, val open: Boolean, val branches: Int, val project: String?, val from: String?)
class UiChatGroup(val name: String, val chats: List<UiChat>)
class UiPicture(val id: String, val path: String, val detail: String, val starred: Boolean)
class ChatsState(
    val tab: String, val sort: String, val groups: List<UiChatGroup>, val pictures: List<UiPicture>, val empty: String?, val hasArchived: Boolean,
    val tags: List<String>, val tag: String?, val projects: List<String>, val tidy: List<UiTidy>, val busy: Boolean,
)
/** A name, project or tags this phone's own model suggests for a chat. Nothing changes until it is taken. */
class UiTidy(val id: String, val title: String, val suggestion: String)

class ChatsRoom internal constructor(private val f: Fonebrew) {
    private val vm = f.chatModel; private val c = f.container; private val session = c.sessionStore
    private val tab = MutableStateFlow("All"); private val sort = MutableStateFlow(ConvSort.RECENT); private val tag = MutableStateFlow<String?>(null)
    private class Shelf(val starred: Set<String>, val archived: Set<String>, val projects: Map<String, String>, val opens: Map<String, Int>)
    private val shelf = combine(session.bookmarkedRoots, session.archivedRoots, session.conversationProjects, session.conversationOpens) { a, b, d, e -> Shelf(a, b, d, e) }
    private val pick = combine(tab, sort, tag) { a, b, d -> Triple(a, b, d) }
    private val shown = combine(vm.conversations, vm.imageNodes, vm.threadChains, vm.uiState) { a, b, d, e -> Now(a, b.map { UiPicture(it.id, it.metadata[Conversations.IMAGE_KEY].orEmpty(), ago(it.createdAt), false) }, d.flatMap { it.links }.mapNotNull { l -> l.lineage?.let { l.rootId to it } }.toMap(), e.steps.firstOrNull()?.node?.id, e.isGenerating) }
    private class Now(val chats: List<Conversations.Summary>, val pictures: List<UiPicture>, val lineage: Map<String, dev.fonebrew.domain.thread.ThreadChains.LineagePointer>, val current: String?, val busy: Boolean)

    val sorts: List<UiRow> = listOf(UiRow("RECENT", "Latest first", null), UiRow("CREATED", "Date started", null), UiRow("TITLE", "Name", null), UiRow("MOST_USED", "Opened most", null), UiRow("MOST_BRANCHED", "Most branches", null))

    val state: Feed<ChatsState> = combine(shown, shelf, pick, c.organiser.store.state) { now, s, (tab, sort, picked), tidy ->
        val titles = now.chats.associate { it.rootId to it.title }
        val here = now.chats.filter { (it.rootId in s.archived) == (tab == "Archived") }
        val tags = tidy.tags.filterKeys { it in titles && it !in s.archived }.values.flatten().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(10)
        val tag = picked?.takeIf { it in tags }
        val list = when (tab) { "Starred" -> here.filter { it.rootId in s.starred }; "All" -> here.filter { tag == null || tag in tidy.tags[it.rootId].orEmpty() }; else -> here }
        val byId = list.associateBy { it.rootId }
        val sorted = if (sort == ConvSort.RECENT) list else Library.sort(list.map { ConversationProjection.from(it, it.rootId in s.starred, s.projects[it.rootId], s.opens[it.rootId] ?: 0) }, sort).mapNotNull { byId[it.id] }
        fun row(x: Conversations.Summary) = UiChat(
            x.rootId, x.title,
            listOfNotNull(
                "Open now".takeIf { x.rootId == now.current }, ago(x.lastUpdatedAt), s.projects[x.rootId].takeIf { tab != "Projects" }, tidy.tags[x.rootId]?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                if (x.branchCount > 1) "${x.branchCount} branches" else null,
                now.lineage[x.rootId]?.let { (if (it.lineageKind == TreeFork.LineageKind.SPAWN) "Started" else "Forked") + " from ${titles[it.srcRootId] ?: "an earlier chat"}" },
            ).joinToString("  ·  "),
            x.rootId in s.starred, x.rootId in s.archived, x.rootId == now.current, x.branchCount, s.projects[x.rootId], now.lineage[x.rootId]?.srcRootId,
        )
        val groups = when {
            tab == "Images" -> emptyList()
            tab == "Projects" -> sorted.groupBy { s.projects[it.rootId] }.entries.sortedWith(compareBy({ it.key == null }, { it.key?.lowercase() })).map { (p, l) -> UiChatGroup(p ?: "Not in a project", l.map(::row)) }
            sort == ConvSort.RECENT -> sorted.groupBy { ageGroup(it.lastUpdatedAt) }.map { (g, l) -> UiChatGroup(g, l.map(::row)) }
            else -> listOf(UiChatGroup("", sorted.map(::row)))
        }.filter { it.chats.isNotEmpty() }
        ChatsState(
            tab, sort.name, groups, now.pictures.map { UiPicture(it.id, it.path, it.detail, it.id in s.starred) },
            when { tab == "Images" && now.pictures.isEmpty() -> "Pictures you make in a chat show up here."; tab == "Images" -> null; groups.isNotEmpty() -> null; tab == "Starred" -> "Hold a chat to star it, and it stays here."; else -> "Your chats show up here." },
            s.archived.any { it in titles }, tags, tag, s.projects.values.distinct().sorted(),
            tidy.waiting.filterKeys { it in titles }.map { (id, w) -> UiTidy(id, titles.getValue(id), listOfNotNull(w.title?.let { "Name it \"$it\"" }, w.group?.let { "Put it in $it" }, w.tags.takeIf { it.isNotEmpty() }?.let { "Tag it ${it.joinToString(", ")}" }, "Put it away, as nobody has opened it in two months".takeIf { w.archive }).joinToString(". ")) },
            now.busy,
        )
    }.feed(f.scope, ChatsState("All", "RECENT", emptyList(), emptyList(), null, false, emptyList(), null, emptyList(), emptyList(), false))

    fun show(tab: String) { this.tab.value = tab }
    fun sortBy(id: String) { sort.value = ConvSort.valueOf(id) }
    fun onlyTag(tag: String?) { this.tag.value = if (this.tag.value == tag) null else tag }
    fun star(id: String) = session.toggleBookmark(id)
    fun archive(id: String) = session.toggleArchived(id)
    fun rename(id: String, name: String) = session.setConversationTitle(id, name)
    fun putInProject(id: String, project: String) = session.setConversationProject(id, project.ifBlank { null })
    fun takeSuggestion(id: String) { c.organiser.store.state.value.waiting[id]?.let { c.organiser.keep(listOf(it)) } }
    fun takeAll() = c.organiser.keep(c.organiser.store.state.value.waiting.values.toList())
    fun undoTidying() = c.organiser.undo()
    fun tidyUp() = c.organiser.tidyUp()
    fun dropSuggestion(id: String) { c.organiser.store.state.value.waiting[id]?.let(c.organiser::refuse) }
    /** Turns a chat into a document that loops can be made from; [then] gets its id. */
    fun asDocument(id: String, then: (String) -> Unit) {
        f.go {
            val tree = c.repository.tree(); val path = tree.descendToLeaf(id)?.let(tree::pathToRoot).orEmpty()
            val title = state.now.groups.flatMap { it.chats }.firstOrNull { it.id == id }?.title ?: "Chat"
            when (val r = c.documentStore.add(chatAsDocument(title, path))) {
                is dev.fonebrew.data.docs.AddResult.Added -> then(r.record.id)
                is dev.fonebrew.data.docs.AddResult.Failed -> f.say(r.reason)
            }
        }
    }
    /** Writes down what ran in a chat, and where; [then] gets the record's id. */
    fun record(id: String, then: (String) -> Unit) { f.go { c.chatRecords.write(id, state.now.groups.flatMap { it.chats }.firstOrNull { it.id == id }?.title ?: "Chat")?.let(then) } }
}

/** A chat as something a loop can work from: each message is a place, under who said it. */
private fun chatAsDocument(name: String, path: List<dev.fonebrew.domain.MessageNode>): dev.fonebrew.domain.docs.ReadDocument {
    val said = path.filter { it.role != dev.fonebrew.domain.Role.SYSTEM }
    return dev.fonebrew.domain.docs.ReadDocument(name.ifBlank { "This chat" }, dev.fonebrew.domain.docs.DocKind.CHAT, said.mapIndexedNotNull { i, n ->
        val text = dev.fonebrew.domain.text.Thinking.answer(n.content).trim()
        if (text.isEmpty()) null else dev.fonebrew.domain.docs.DocSection("Message ${i + 1}", (if (n.role == dev.fonebrew.domain.Role.USER) "You: " else "Answer: ") + text)
    }, said.size)
}
