// SPDX-License-Identifier: GPL-3.0-or-later
// Chats, to-dos, the tree, search, documents, voices, the incognito chat and making a chat shorter.
package dev.fonebrew.ubuntu

import dev.fonebrew.data.Participant
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.data.entity.TaskEntity
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.organise.Tidying
import dev.fonebrew.domain.search.SearchKind
import dev.fonebrew.domain.tasks.TaskState
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.MessageTree
import dev.fonebrew.ui.search.AskState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

internal fun Rooms.shelves(wire: Wire) {
    val c = container
    val vm = chat
    val s = c.sessionStore

    // ---- chats
    fun title(root: String, otherwise: String) = vm.chatNames.value[root]?.ifBlank { null } ?: otherwise
    fun row(it: Conversations.Summary, t: MessageTree?): JSONObject {
        val id = it.rootId
        return obj(
            "id" to id, "title" to title(id, it.title), "line" to Words.plain(t?.node(it.latestLeafId)?.content.orEmpty(), 100), "when" to ago(it.lastUpdatedAt),
            "kept" to (id in s.bookmarkedRoots.value), "here" to (id == openRoot()), "group" to s.conversationProjects.value[id],
            "tags" to c.organiser.store.state.value.tags[id].orEmpty(),
        )
    }
    fun change(t: Tidying) = listOfNotNull(
        t.title?.let { "Call it $it" }, t.group?.let { "put it with $it" }, t.tags.takeIf { it.isNotEmpty() }?.joinToString(", ", "tag it "), "put it away".takeIf { t.archive },
    ).joinToString(", ").replaceFirstChar { it.uppercase() }

    wire.topic("chats") { a ->
        val show = a.text("show").ifEmpty { "all" }
        whenAny(tree, vm.conversations, vm.chatNames, s.bookmarkedRoots, s.archivedRoots, s.conversationProjects, s.activeLeafId, c.organiser.store.state, c.organiser.work) {
            val t = tree.value
            val away = s.archivedRoots.value; val kept = s.bookmarkedRoots.value; val groups = s.conversationProjects.value
            val all = vm.conversations.value
            val list = when (show) { "kept" -> all.filter { it.rootId in kept }; "archived" -> all.filter { it.rootId in away }; else -> all.filter { it.rootId !in away } }
            val today = LocalDate.now()
            fun heading(it: Conversations.Summary): Pair<Int, String> = when {
                show != "all" -> 0 to if (show == "kept") "Kept" else "Put away"
                it.rootId in kept -> 0 to "Kept"
                groups[it.rootId] != null -> 1 to groups.getValue(it.rootId)
                dayOf(it.lastUpdatedAt) == today -> 2 to "Today"
                dayOf(it.lastUpdatedAt) > today.minusDays(7) -> 3 to "This week"
                else -> 4 to "Earlier"
            }
            val work = c.organiser.work.value
            obj(
                "show" to show, "reading" to work.reading, "canUndo" to work.canUndo,
                "groups" to list.groupBy(::heading).toSortedMap(compareBy({ it.first }, { it.second.lowercase() })).map { (h, of) -> obj("name" to h.second, "rows" to of.map { row(it, t) }) },
                "tidy" to if (show != "all") emptyList<Any>() else c.organiser.store.state.value.waiting.values.filter { w -> all.any { it.rootId == w.rootId } }
                    .map { w -> obj("id" to w.rootId, "title" to title(w.rootId, all.first { it.rootId == w.rootId }.title), "line" to change(w)) },
            )
        }
    }
    wire.op("chats.keep") { a -> val id = a.must("id"); if ((id in s.bookmarkedRoots.value) != a.on("on")) s.toggleBookmark(id) }
    wire.op("chats.archive") { a -> val id = a.must("id"); if ((id in s.archivedRoots.value) != a.on("on")) s.toggleArchived(id) }
    wire.op("chats.rename") { a -> s.setConversationTitle(a.must("id"), a.text("name").trim()) }
    wire.op("chats.group") { a -> s.setConversationProject(a.must("id"), a.text("name").trim().ifEmpty { null }) }
    wire.op("chats.tidy") { c.organiser.tidyUp() }
    wire.op("chats.tidyStop") { c.organiser.stop() }
    wire.op("chats.tidyKeep") { c.organiser.keep(c.organiser.store.state.value.waiting.values.toList()) }
    wire.op("chats.tidyRefuse") { a -> c.organiser.store.state.value.waiting[a.must("id")]?.let(c.organiser::refuse) }
    wire.op("chats.tidyUndo") { c.organiser.undo() }

    // ---- to-do
    val tasks = c.taskStore.tasks.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    suspend fun task(a: Args): TaskEntity = c.taskStore.tasks.first().firstOrNull { it.id == a.must("id") } ?: say("That to-do is gone.")
    wire.topic("todo") {
        whenAny(tasks, tree, vm.chatNames) {
            val t = tree.value
            val today = LocalDate.now()
            fun row(x: TaskEntity): JSONObject {
                val day = x.dueAt?.let(::dayOf)
                val from = x.sourceRef?.removePrefix("chat.node.")?.let { id -> t?.node(id)?.let { Conversations.rootOf(t, id) } }
                val done = x.state == TaskState.DONE
                return obj(
                    "id" to x.id, "title" to x.title, "done" to done, "due" to (day?.toString() ?: ""),
                    "when" to when {
                        day == null || done -> ""
                        day == today -> "Today"
                        day == today.plusDays(1) -> "Tomorrow"
                        day == today.plusDays(7) -> "Next week"
                        else -> day.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
                    },
                    "late" to (day != null && !done && day < today), "from" to (from?.let { title(it, firstWords(t?.node(it)?.content.orEmpty())) } ?: ""),
                )
            }
            val open = tasks.value.filter { it.state != TaskState.DONE }
            fun group(name: String, of: List<TaskEntity>) = of.takeIf { it.isNotEmpty() }?.let { obj("name" to name, "rows" to it.map(::row)) }
            fun due(x: TaskEntity) = x.dueAt?.let(::dayOf)
            obj(
                "open" to open.size,
                "days" to listOfNotNull(
                    group("Late", open.filter { x -> due(x)?.let { it < today } == true }.sortedBy { it.dueAt }),
                    group("Today", open.filter { due(it) == today }),
                    group("Coming up", open.filter { x -> due(x)?.let { it > today } == true }.sortedBy { it.dueAt }),
                    group("Any time", open.filter { it.dueAt == null }),
                    group("Done", tasks.value.filter { it.state == TaskState.DONE }.sortedByDescending { it.doneAt ?: 0 }.take(20)),
                ),
            )
        }
    }
    wire.op("todo.add") { a -> c.taskStore.create(a.must("title").trim()); null }
    wire.op("todo.done") { a -> c.taskStore.toggleDone(task(a)) }
    wire.op("todo.due") { a -> c.taskStore.setDueAt(task(a), a.text("days").toLongOrNull()?.let { LocalDate.now().plusDays(it).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }) }
    wire.op("todo.rename") { a -> c.taskStore.rename(task(a), a.must("title").trim()) }
    wire.op("todo.delete") { a -> c.taskStore.delete(task(a)) }

    // ---- the tree of the open chat
    wire.topic("tree") {
        whenAny(tree, s.activeLeafId, vm.chatNames, vm.messageBookmarks) {
            val t = tree.value; val root = openRoot()
            if (t == null || root == null) return@whenAny obj("title" to "", "rows" to emptyList<Any>())
            val path = t.pathToRoot(s.activeLeafId.value!!).map { it.id }.toSet()
            val rows = TreeLines.of(root, { id -> t.childrenOf(id).map { it.id } }, path)
            obj(
                "title" to title(root, firstWords(t.node(root)?.content.orEmpty())),
                "rows" to rows.map { r ->
                    val n = t.node(r.id)!!
                    obj(
                        "id" to n.id, "deep" to r.deep, "lanes" to r.lanes, "who" to if (n.role == Role.USER) "you" else "model", "text" to Words.plain(n.content).ifEmpty { "(nothing written)" },
                        "here" to (n.id in path), "kept" to !vm.messageBookmarks.value[n.id].isNullOrEmpty(), "forks" to t.childrenOf(n.id).size.let { if (it > 1) it else 0 },
                    )
                },
            )
        }
    }
    wire.op("tree.go") { a -> val id = a.must("id"); vm.openConversation(tree(id), id) }

    // ---- search
    wire.topic("search") {
        val f = search
        whenAny(f.uiState, f.askable, f.answer) {
            val u = f.uiState.value
            obj(
                "text" to u.queryText,
                "rows" to u.rows.map { r -> obj("id" to r.convId, "title" to r.title, "line" to r.snippet, "when" to r.relativeTime, "kind" to when (r.kind) { SearchKind.LOOP -> "loop"; SearchKind.TASK -> "todo"; else -> "chat" }) },
                "recent" to u.recentSearches, "saved" to u.savedSearches.map { obj("id" to it.id, "name" to it.name, "query" to it.query) },
                "askable" to f.askable.value,
                "hint" to when { u.isNoResults -> "Nothing has those words."; u.queryText.isNotBlank() && u.indexing -> "Still reading your chats."; else -> u.facetCaveats.firstOrNull() ?: "" },
                "answer" to f.answer.value?.let { answer(it) },
            )
        }
    }
    wire.op("search.type") { a -> search.onQueryChange(a.text("text")) }
    wire.op("search.ask") { search.ask() }
    wire.op("search.leaveAnswer") { search.leaveAnswer() }
    wire.op("search.save") { a -> search.saveCurrentQuery(a.must("name")) }
    wire.op("search.unsave") { a -> search.deleteSavedSearch(a.must("id")) }
    wire.op("search.forget") { search.clearRecentSearches() }
    wire.op("search.opened") { a -> search.onResultOpened(a.must("id")) }
    wire.op("search.left") { search.onOverlayClosed(); search.onQueryChange("") }

    // ---- documents
    val reading = MutableStateFlow<String?>(null)
    wire.topic("documents") {
        whenAny(c.documentStore.documents, vm.uiState.map { it.documents }, reading) {
            val inChat = vm.uiState.value.documents.map { it.id }.toSet()
            obj("reading" to reading.value, "rows" to c.documentStore.documents.value.map { obj("id" to it.id, "title" to it.title, "line" to it.size, "inChat" to (it.id in inChat)) })
        }
    }
    wire.op("documents.add") { a ->
        val file = File(a.must("path"))
        reading.value = file.name
        val got = try { c.documentStore.add(runCatching { file.inputStream() }.getOrNull() ?: say("That file couldn't be opened."), file.name) } finally { reading.value = null }
        when (got) {
            is AddResult.Failed -> say(got.reason)
            is AddResult.Added -> { if (a.on("toChat")) vm.addDocument(DocRef(got.record.id, got.record.title)); obj("id" to got.record.id, "title" to got.record.title) }
        }
    }
    wire.op("documents.delete") { a -> val id = a.must("id"); vm.removeDocument(id); c.documentStore.remove(id) }

    // ---- the voices of a council
    wire.topic("voices") { whenAny(c.councilStore.participants) { obj("rows" to c.councilStore.participants.value.map { obj("id" to it.id, "name" to it.name, "instructions" to it.instructions, "on" to it.on) }) } }
    wire.op("voices.put") { a ->
        val was = c.councilStore.participants.value.firstOrNull { it.id == a.text("id") } ?: Participant(UUID.randomUUID().toString(), "", "")
        c.councilStore.put(was.copy(name = if (a.has("name")) a.text("name").trim() else was.name, instructions = if (a.has("instructions")) a.text("instructions").trim() else was.instructions, on = a.optBoolean("on", was.on)))
    }
    wire.op("voices.remove") { a -> c.councilStore.remove(a.must("id")) }

    // ---- incognito
    wire.topic("incognito") {
        whenAny(c.incognito.state, c.providerStore.providers, c.localModelStore.models) {
            val i = c.incognito.state.value ?: return@whenAny obj("model" to "", "turns" to emptyList<Any>())
            val spec = i.modelId?.let(c.modelRegistry::byId)
            obj(
                "modelId" to i.modelId, "model" to (spec?.let { modelName(it.displayName) } ?: ""), "cloud" to (spec?.isOnDevice == false),
                "turns" to i.turns.map { obj("mine" to it.mine, "text" to it.text, "stopped" to it.stopped) }, "writing" to i.writing, "problem" to (i.problem ?: ""),
            )
        }
    }
    wire.op("incognito.open") { c.openIncognito() }
    wire.op("incognito.close") { c.incognito.close() }
    wire.op("incognito.send") { a -> c.incognito.draft(a.must("text")); c.incognito.send() }
    wire.op("incognito.stop") { c.incognito.stop() }
    wire.op("incognito.use") { a -> c.incognito.use(a.must("id")) }

    // ---- making a chat shorter
    val shortened = MutableStateFlow<Pair<String?, String>?>(null)
    wire.topic("compact") {
        shortened.value = null
        whenAny(vm.uiState.map { it.context }, vm.compactionRunning, shortened) {
            val x = vm.uiState.value.context
            obj(
                "line" to (x?.let { "${number(it.usedTokens.toLong())} of ${number(it.window.toLong())} tokens" } ?: "This chat hasn't been measured yet."),
                "percent" to (x?.let { (it.fraction * 100).toInt() } ?: 0), "busy" to vm.compactionRunning.value, "result" to shortened.value?.takeIf { it.first == s.activeLeafId.value }?.second,
            )
        }
    }
    wire.op("chat.compact") {
        val leaf = s.activeLeafId.value ?: say("There is nothing to shorten yet.")
        shortened.value = null
        vm.clearError(); vm.dismissCompactionFailure()
        vm.runCompaction(leaf)
        withTimeoutOrNull(2_000) { vm.compactionRunning.first { it } } ?: say(vm.uiState.value.error ?: "Choose a model that can answer first.")
        vm.compactionRunning.first { !it }
        if (vm.compactionFailure.value != null) { vm.dismissCompactionFailure(); say("The model changed words you asked it to keep exactly, so nothing was shortened. A larger model does this better.") }
        withTimeoutOrNull(300) { vm.uiState.first { it.error != null } }?.let { say(it.error!!) }
        shortened.value = leaf to "Done. From here on the model reads the short version, and the whole chat stays as it is for you."
        null
    }
}

private fun answer(a: AskState): JSONObject = when (a) {
    is AskState.Looking -> obj("busy" to true, "line" to "Looking through your chats and documents")
    is AskState.NothingFound -> obj("busy" to false, "line" to "Nothing in your chats or documents answers that.", "blocks" to Words.blocks("Nothing in your chats or documents answers that."))
    is AskState.Failed -> obj("busy" to false, "line" to a.reason, "blocks" to Words.blocks(a.reason))
    is AskState.Answer -> obj(
        "busy" to !a.done, "line" to modelName(a.model.displayName) + if (a.model.isOnDevice) ", on this phone" else ", in the cloud", "blocks" to Words.blocks(a.text),
        "sources" to a.sources.map { x -> obj("id" to (x.chatId ?: x.passage.docId), "title" to x.passage.docTitle, "line" to x.passage.label, "kind" to if (x.chatId == null) "document" else "chat") },
    )
}

/**
 * The tree as rows: the way that is open goes straight down, and every other way on from a message sits one
 * step in, above the message the open way goes on with. [Row.lanes] says what line to draw in each column of
 * a row: 0 none, 1 all the way through, 2 only its upper half, 3 only its lower half.
 */
object TreeLines {
    class Row(val id: String, val deep: Int, var lanes: List<Int> = emptyList())

    fun of(root: String, below: (String) -> List<String>, open: Set<String>): List<Row> {
        val rows = ArrayList<Row>()
        class Lane(val deep: Int, val from: Int) { var to = from }
        val lanes = ArrayList<Lane>()
        // A long chat is a deep tree, so this keeps its own list of what is left instead of calling itself.
        val left = ArrayDeque<Pair<String, Lane?>>()
        val depth = ArrayDeque<Int>()
        left.addLast(root to null); depth.addLast(0)
        while (left.isNotEmpty()) {
            val (id, on) = left.removeLast(); val deep = depth.removeLast()
            val lane = on ?: Lane(deep, rows.size).also { lanes += it }
            lane.to = rows.size
            rows += Row(id, deep)
            val kids = below(id)
            val main = kids.firstOrNull { it in open } ?: kids.lastOrNull() ?: continue
            left.addLast(main to lane); depth.addLast(deep)
            kids.filter { it != main }.asReversed().forEach { left.addLast(it to null); depth.addLast(deep + 1) }
        }
        rows.forEachIndexed { i, r ->
            r.lanes = (0..r.deep).map { d ->
                val l = lanes.firstOrNull { it.deep == d && i in it.from..it.to }
                when { l == null || l.from == l.to -> 0; i == l.from -> 3; i == l.to -> 2; else -> 1 }
            }
        }
        return rows
    }
}
