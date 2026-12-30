package dev.fonebrew.data.organise

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import dev.fonebrew.data.MessageTreeRepository
import dev.fonebrew.data.OnPhoneWriter
import dev.fonebrew.data.SessionStore
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.organise.ChatFacts
import dev.fonebrew.domain.net.Trouble
import dev.fonebrew.domain.organise.Organise
import dev.fonebrew.domain.organise.Tidying
import dev.fonebrew.domain.tree.MessageTree
import dev.fonebrew.service.JobIds
import dev.fonebrew.service.QuietJobService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Suggests names, tags and groups for chats, and puts old ones forward for the archive. It only ever
 * suggests: keeping one writes beside the chat, a name a person gave is never touched, and the last thing
 * kept can be undone. By itself it uses a model on this phone and only one that is already loaded.
 */
class Organiser(
    private val scope: CoroutineScope,
    private val repository: MessageTreeRepository,
    private val session: SessionStore,
    val store: OrganiseStore,
    private val writer: OnPhoneWriter,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** [reading] is how many chats are left to read; [undo] what the last Keep changed. */
    data class Work(val reading: Int = 0, val canUndo: Boolean = false, val problem: String? = null)
    private class Before(val t: Tidying, val title: String?, val tags: List<String>, val group: String?, val wasArchived: Boolean)

    private val _work = MutableStateFlow(Work())
    val work: StateFlow<Work> = _work.asStateFlow()
    private var last: List<Before> = emptyList()
    /** Chats that only the simple rules have looked at, and when they were last active then. */
    private val looked = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var waiting: Job? = null
    private var tidying: Job? = null
    @Volatile private var chatting = false

    /** A chat got an answer. If nothing more happens in it for a while, it gets read once. */
    fun chatWentQuiet(rootId: String) {
        waiting?.cancel()
        if (!store.state.value.on) return
        waiting = scope.launch {
            delay(QUIET_MS)
            if (!store.state.value.on) return@launch
            val all = facts(repository.tree())
            val chat = all.firstOrNull { it.rootId == rootId } ?: return@launch
            if (settled(chat) || (chat.named && chat.group != null)) return@launch
            suggest(chat, all, spec = null, load = false)
        }
    }

    /** Watches for answers finishing, for as long as the app runs. [openChat] is the leaf that is open then. */
    fun watch(busy: Flow<Boolean>, openChat: () -> String?) {
        scope.launch {
            var was = false
            busy.collect { now ->
                chatting = now
                if (now) waiting?.cancel()
                else if (was) openChat()?.let { leaf -> repository.tree().pathToRoot(leaf).firstOrNull()?.let { chatWentQuiet(it.id) } }
                was = now
            }
        }
    }

    /**
     * Once a day while the phone charges and nobody is using it: reads what is still untidy. This one may load
     * a model, because nothing is waiting for the phone then. It stops as soon as a chat needs the model.
     */
    suspend fun whileItCharges(busy: () -> Boolean = { chatting }) {
        if (!store.state.value.on || busy() || tidying?.isActive == true) return
        tidyUp()
        val job = tidying ?: return
        try {
            while (job.isActive) { if (busy() || !store.state.value.on) { job.cancel(); break }; delay(LOOK_MS) }
            job.join()
        } finally { job.cancel() }
    }

    /** Has Android look once a day, for as long as this is on. */
    fun schedule(context: Context) {
        val jobs = context.applicationContext.getSystemService(JobScheduler::class.java) ?: return
        if (!store.state.value.on) { jobs.cancel(JobIds.TIDY); return }
        if (jobs.getPendingJob(JobIds.TIDY) != null) return
        jobs.schedule(
            JobInfo.Builder(JobIds.TIDY, ComponentName(context.applicationContext, QuietJobService::class.java))
                .setPeriodic(24L * 60 * 60 * 1000).setRequiresCharging(true).setRequiresDeviceIdle(true).build(),
        )
    }

    /** Reads every chat that has no name, tags or group yet. [spec] is a model the person picked for this; null uses one on this phone. */
    fun tidyUp(spec: ModelSpec? = null) {
        if (tidying?.isActive == true) return
        tidying = scope.launch {
            val all = facts(repository.tree())
            // Those the simple rules had nothing for already come last, or they would stand in the way of the rest.
            val todo = all.filter { !it.archived && !settled(it) }.sortedWith(compareBy<ChatFacts> { looked[it.rootId] == it.lastActiveAt }.thenByDescending { it.lastActiveAt }).take(MOST_AT_ONCE)
            _work.value = _work.value.copy(problem = null)
            var ask = true
            try {
                for ((i, chat) in todo.withIndex()) {
                    _work.value = _work.value.copy(reading = todo.size - i)
                    val trouble = suggest(chat, all, spec, load = ask) ?: continue
                    val who = (spec ?: writer.here())?.displayName?.removePrefix("\u2601")?.trim() ?: "The model"
                    _work.value = _work.value.copy(problem = Trouble.of(trouble, "$who didn't answer. Try again later."))
                    if (spec != null) return@launch // each further try may cost
                    ask = false
                }
            } finally { _work.value = _work.value.copy(reading = 0) }
        }
    }

    fun stop() { tidying?.cancel() }

    fun keep(list: List<Tidying>) {
        last = list.map { t ->
            val id = t.rootId
            val before = Before(t, session.conversationTitles.value[id], store.state.value.tags[id].orEmpty(), session.conversationProjects.value[id], id in session.archivedRoots.value)
            // Asked again here, not only when it was suggested: a person may have named it since.
            t.title?.takeIf { before.title == null }?.let { session.setConversationTitle(id, it) }
            if (t.tags.isNotEmpty() && before.tags.isEmpty()) store.setTags(id, t.tags)
            t.group?.takeIf { before.group == null }?.let { session.setConversationProject(id, it) }
            if (t.archive && !before.wasArchived) session.toggleArchived(id)
            settle(id)
            before
        }
        _work.value = _work.value.copy(canUndo = last.isNotEmpty())
    }

    fun refuse(t: Tidying) { settle(t.rootId); last = emptyList(); _work.value = _work.value.copy(canUndo = false) }

    /** Puts back what the last Keep changed, and the suggestions with it. */
    fun undo() {
        for (b in last) {
            val id = b.t.rootId
            // Only what this wrote is taken back; a name typed since then stays.
            if (b.title == null && session.conversationTitles.value[id] == b.t.title) session.setConversationTitle(id, "")
            store.setTags(id, b.tags)
            if (b.group == null && session.conversationProjects.value[id] == b.t.group) session.setConversationProject(id, null)
            if (!b.wasArchived && b.t.archive && id in session.archivedRoots.value) session.toggleArchived(id)
            store.unsettle(b.t)
        }
        last = emptyList()
        _work.value = _work.value.copy(canUndo = false)
    }

    private fun settle(id: String) = store.settle(id, clock())
    private fun settled(c: ChatFacts) = (store.state.value.settled[c.rootId] ?: -1) >= c.lastActiveAt

    /** What kept a model from reading it, or null. The simple rules stand in then, and it is read another time. */
    private suspend fun suggest(chat: ChatFacts, all: List<ChatFacts>, spec: ModelSpec?, load: Boolean): Throwable? {
        val rules = Organise.byRules(chat, all, clock())
        val groups = all.mapNotNull { it.group }.distinct().sorted()
        val needsReading = !chat.named || chat.tags.isEmpty()
        var trouble: Throwable? = null
        val said = if (!needsReading) null else writer.write(Organise.question(chat, groups), maxTokens = 60, spec = spec, load = load) { trouble = it }
        val t = if (said == null) rules else Organise.read(said.text, chat, groups, rules, said.by)
        // One in the cloud that had nothing to say about it has read it all the same, and was paid for it. One that gave way to a chat hasn't.
        val read = said != null || !needsReading || spec != null && trouble == null && !chatting
        if (!t.isEmpty) store.suggest(t) else if (read) settle(chat.rootId) else looked[chat.rootId] = chat.lastActiveAt
        return trouble
    }

    private fun facts(tree: MessageTree): List<ChatFacts> {
        val titles = session.conversationTitles.value; val groups = session.conversationProjects.value
        val starred = session.bookmarkedRoots.value; val archived = session.archivedRoots.value; val tags = store.state.value.tags
        val rootOf = HashMap<String, String>()
        val byRoot = LinkedHashMap<String, MutableList<dev.fonebrew.domain.MessageNode>>()
        for (n in tree.allNodes().sortedBy { it.createdAt }) {
            // Parents come first in time, so each one's root is already known.
            val root = n.parentId?.let { p -> rootOf[p] ?: tree.pathToRoot(n.id).firstOrNull()?.id } ?: n.id
            rootOf[n.id] = root
            byRoot.getOrPut(root) { mutableListOf() } += n
        }
        return byRoot.mapNotNull { (root, nodes) ->
            val mine = nodes.filter { it.role == Role.USER }.map { it.content }.ifEmpty { return@mapNotNull null }
            ChatFacts(
                root, mine,
                nodes.filter { it.role != Role.SYSTEM && it.content.isNotBlank() }.take(4).joinToString("\n") { (if (it.role == Role.USER) "Me: " else "Answer: ") + it.content.take(500) },
                nodes.maxOf { it.createdAt }, !titles[root].isNullOrBlank(), groups[root], tags[root].orEmpty(), root in starred, root in archived,
            )
        }
    }

    private companion object {
        const val QUIET_MS = 90_000L
        const val LOOK_MS = 500L
        const val MOST_AT_ONCE = 40
    }
}
