@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.fonebrew.ui.rooms

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.FileImage
import com.asystemofcells.hyle.cells.HyleChoicePill
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.cells.rememberHyleHaptics
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.library.BulkSelection
import dev.fonebrew.domain.library.ConvSort
import dev.fonebrew.domain.library.ConversationProjection
import dev.fonebrew.domain.search.query.ChatsPreset
import dev.fonebrew.domain.search.query.ConversationFacetFilter
import dev.fonebrew.domain.search.query.QueryParser
import dev.fonebrew.domain.thread.ThreadChains
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.TreeFork
import dev.fonebrew.ui.ChatViewModel
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.ui.docs.chatAsDocument
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.chat.SheetTitle
import dev.fonebrew.domain.library.Conversations as LibConversations
import kotlinx.coroutines.launch

private enum class ChatsTab(val label: String) {
    ALL("All"), STARRED("Starred"), PROJECTS("Projects"), IMAGES("Images"), ARCHIVED("Archived")
}

/** The user-facing sort options, backed by the JVM-tested [LibConversations.sort]. */
private val SORT_LABELS: List<Pair<ConvSort, String>> = listOf(
    ConvSort.RECENT to "Latest first",
    ConvSort.CREATED to "Date started",
    ConvSort.TITLE to "Name",
    ConvSort.MOST_USED to "Opened most",
    ConvSort.MOST_BRANCHED to "Most branches",
)

/** What a long press is about: a chat, or one image turn (which has no name and no archive). */
private sealed interface Picked {
    data class Chat(val summary: Conversations.Summary) : Picked
    data class Image(val node: MessageNode) : Picked
}

/**
 * The room parked off the LEFT edge (IA §A): every conversation, newest first, as plain rows. A tap
 * opens one; a long press (or the row's spoken action) stars, renames, files or archives it. Image
 * turns are nodes on the same tree (§6), shown here as their own tab, not a separate place.
 */
@Composable
fun ChatsRoom(
    viewModel: ChatViewModel,
    onClose: () -> Unit,
    onOpenSearch: () -> Unit = {},
    /** Opens the loop maker on a document; null hides the way there. */
    onLoopFromDocument: ((docId: String) -> Unit)? = null,
) {
    val session = (LocalContext.current.applicationContext as FonebrewApp).container.sessionStore
    val conversations by viewModel.conversations.collectAsState()
    val imageNodes by viewModel.imageNodes.collectAsState()
    val threadChains by viewModel.threadChains.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val starred by session.bookmarkedRoots.collectAsState()
    val archived by session.archivedRoots.collectAsState()
    val projects by session.conversationProjects.collectAsState()
    val opens by session.conversationOpens.collectAsState()
    // THREAD_TOPOLOGY_PLAN.md WP6: which chat each forked or spawned one came from, and its name.
    val lineage = remember(threadChains) {
        threadChains.flatMap { it.links }.mapNotNull { link -> link.lineage?.let { link.rootId to it } }.toMap()
    }
    val titles = remember(conversations) { conversations.associate { it.rootId to it.title } }

    var tab by rememberSaveable { mutableStateOf(ChatsTab.ALL) }
    var sort by rememberSaveable { mutableStateOf(ConvSort.RECENT) }
    var sorting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Picked?>(null) }
    var renaming by remember { mutableStateOf<Conversations.Summary?>(null) }
    var filing by remember { mutableStateOf<String?>(null) }
    /** Not null while several chats are being chosen. */
    var several by remember { mutableStateOf<BulkSelection?>(null) }
    var runOpen by rememberSaveable { mutableStateOf<String?>(null) }
    val phone = LocalContext.current.applicationContext
    val container = (phone as FonebrewApp).container

    runOpen?.let { run ->
        RunsScreen(onBack = { runOpen = null }, openAt = run, onOpenChat = { root -> runOpen = null; viewModel.openConversation(root); onClose() })
        return
    }

    // Reorders through the JVM-tested library path; RECENT is already the list's own order.
    val organiser = container.organiser
    val organised by organiser.store.state.collectAsState()
    var tidying by rememberSaveable { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    if (tag != null && organised.tags.none { (id, l) -> tag in l && id in titles && id !in archived }) tag = null
    if (tidying) { TidyScreen(titles) { tidying = false }; return }

    fun sorted(list: List<Conversations.Summary>): List<Conversations.Summary> {
        if (sort == ConvSort.RECENT) return list
        val order = LibConversations.sort(
            list.map { ConversationProjection.from(it, it.rootId in starred, projects[it.rootId], opens[it.rootId] ?: 0) },
            sort,
        )
        val byId = list.associateBy { it.rootId }
        return order.mapNotNull { byId[it.id] }
    }

    val current = state.steps.firstOrNull()?.node?.id
    val busy = state.genPhase != dev.fonebrew.ui.GenPhase.IDLE
    // Who is writing now, which isn't the chat's own model when several answer or this phone chose.
    val watched = state.answeringInCloud
    val tabs = ChatsTab.entries.filter { it != ChatsTab.ARCHIVED || archived.isNotEmpty() }
    // Bringing the last archived chat back takes the tab with it.
    if (tab !in tabs) tab = ChatsTab.ALL
    val shown = conversations.filter { (it.rootId in archived) == (tab == ChatsTab.ARCHIVED) }

    fun LazyListScope.rows(list: List<Conversations.Summary>) = items(list, key = { it.rootId }) { conv ->
        val from = lineage[conv.rootId]
        ChatRow(
            title = conv.title,
            detail = chatDetail(conv, projects[conv.rootId].takeIf { tab != ChatsTab.PROJECTS }, from, from?.let { titles[it.srcRootId] }, tags = organised.tags[conv.rootId].orEmpty()),
            mark = when {
                conv.branchCount > 1 -> ConversationMark.BRANCHED
                conv.nodeCount <= 1 -> ConversationMark.EMPTY
                else -> ConversationMark.LINEAR
            },
            pulse = when {
                conv.rootId != current || !busy -> ConversationPulse.NONE
                watched -> ConversationPulse.WATCHED
                else -> ConversationPulse.LOCAL
            },
            active = conv.rootId == current,
            starred = conv.rootId in starred,
            enabled = !busy,
            chosen = several?.let { conv.rootId in it.selected },
            onOpen = { val s = several; if (s != null) several = s.toggle(conv.rootId) else { viewModel.openConversation(conv.rootId); onClose() } },
            onMore = { if (several == null) picked = Picked.Chat(conv) },
        )
    }
    BackHandler(enabled = several != null) { several = null }

    RoomWithTabs(
        title = "Chats",
        tabs = tabs.map { it.label },
        selected = tabs.indexOf(tab),
        onSelect = { tab = tabs[it]; several = null },
        actions = {
            HyleGlyphButton(HyleGlyph.SEARCH, "Search everything", onOpenSearch)
            if (conversations.isNotEmpty()) HyleGlyphButton(HyleGlyph.EDIT, "Tidy up", { tidying = true })
            // Images are browsed newest first and projects by name, so an order doesn't apply there.
            if (tab != ChatsTab.IMAGES && tab != ChatsTab.PROJECTS && shown.size > 1) {
                HyleGlyphButton(HyleGlyph.FILTER, "Sort chats", { sorting = true })
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            val list = when (tab) {
                // Doc §6.4: a tab is a preset over the shared query language.
                ChatsTab.STARRED -> shown.filterByPreset(ChatsPreset.STARRED, starred, projects)
                else -> shown.filter { tab != ChatsTab.ALL || tag == null || tag in organised.tags[it.rootId].orEmpty() }
            }
            val empty = when {
                tab == ChatsTab.IMAGES && imageNodes.isEmpty() -> "Pictures you make in a chat show up here."
                tab == ChatsTab.STARRED && list.isEmpty() -> "Hold a chat to star it, and it stays here."
                tab != ChatsTab.IMAGES && list.isEmpty() -> "Your chats show up here."
                else -> null
            }
            if (empty != null) {
                Text(
                    empty, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textMid,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    state = rememberLazyListState(),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = if (several == null) 104.dp else 160.dp),
                    verticalArrangement = Arrangement.spacedBy(if (tab == ChatsTab.IMAGES) 20.dp else 2.dp),
                ) {
                    if (busy) item(key = "busy") {
                        Text(
                            "Something is still being made in the open chat. The others open when it is done, or when you stop it.",
                            style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    if (tab == ChatsTab.ARCHIVED) item(key = "archived") {
                        Text(
                            "Hidden from your list. They are still on this phone, in search and in the copies you save.",
                            style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    when (tab) {
                        ChatsTab.IMAGES -> items(imageNodes, key = { it.id }) { node ->
                            ImageRow(
                                node, projects[node.id], node.id in starred, enabled = !busy,
                                onOpen = { viewModel.branchFrom(node.id); onClose() },
                                onMore = { picked = Picked.Image(node) },
                            )
                        }
                        ChatsTab.PROJECTS -> list.groupBy { projects[it.rootId] }
                            .toSortedMap(compareBy(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it })
                            .forEach { (project, members) ->
                                item(key = "project-${project.orEmpty()}") { GroupName(project ?: "Not in a project") }
                                rows(members)
                            }
                        else -> {
                            if (tab == ChatsTab.ALL) item(key = "tidy") {
                                val waiting = organised.waiting.keys.count { it in titles }
                                if (waiting > 0) HylePill(if (waiting == 1) "One chat could be tidied" else "$waiting chats could be tidied", { tidying = true }, tone = HylePillTone.TEXT)
                                Tags(organised.tags.filterKeys { it in titles && it !in archived }.values.flatten(), tag) { tag = if (tag == it) null else it }
                            }
                            rows(sorted(list))
                        }
                    }
                }
            }
            several?.let { s ->
                val inView = list.map { it.rootId }
                SeveralBar(
                    s.within(inView), inView, starred, archived = tab == ChatsTab.ARCHIVED,
                    projects = projects, modifier = Modifier.align(Alignment.BottomCenter),
                    onChange = { several = it },
                    onStar = { ids -> ids.forEach(session::toggleBookmark) },
                    onArchive = { ids -> ids.forEach(session::toggleArchived); several = null },
                    onProject = { ids, name -> ids.forEach { session.setConversationProject(it, name) }; several = null },
                )
            }
            if (several == null) Row(Modifier.align(Alignment.BottomEnd).padding(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HylePill("Incognito", container::openIncognito, enabled = !busy, secondary = true, height = 56.dp)
                HylePill("New chat", { viewModel.newChat(); onClose() }, enabled = !busy, glyph = HyleGlyph.ADD, height = 56.dp)
            }
        }
    }

    if (sorting) {
        ChatSheet({ sorting = false }) {
            SORT_LABELS.forEach { (key, label) ->
                SheetRow(
                    label,
                    trailing = if (key == sort) {
                        { HyleGlyphIcon(HyleGlyph.CHECK, LocalHyleColors.current.textHigh) }
                    } else null,
                    onClick = { sort = key; sorting = false },
                )
            }
        }
    }

    picked?.let { p ->
        val id = when (p) { is Picked.Chat -> p.summary.rootId; is Picked.Image -> p.node.id }
        val source = lineage[id]
        val actions = conversationCardMenuItems(id in starred, hasLineageSource = source != null, archived = id in archived, canMakeLoop = onLoopFromDocument != null)
            .filter { p is Picked.Chat || it.id == "toggle_star" || it.id == "assign_project" }
        ChatSheet({ picked = null }) {
            if (p is Picked.Chat) SheetTitle(p.summary.title)
            actions.forEach { a ->
                SheetRow(a.label, glyphFor(a.id), onClick = {
                    picked = null
                    when (a.id) {
                        "toggle_star" -> session.toggleBookmark(id)
                        "rename" -> renaming = (p as Picked.Chat).summary
                        "assign_project" -> filing = id
                        "open_source" -> source?.let { viewModel.openConversation(it.srcRootId); onClose() }
                        "several" -> several = BulkSelection(setOf(id))
                        "record" -> container.workScope.launch { runOpen = container.chatRecords.write(id, (p as Picked.Chat).summary.title) }
                        "loop" -> container.workScope.launch {
                            val tree = container.repository.tree()
                            val path = tree.descendToLeaf(id)?.let(tree::pathToRoot).orEmpty()
                            when (val r = container.documentStore.add(chatAsDocument((p as Picked.Chat).summary.title, path))) {
                                is AddResult.Added -> onLoopFromDocument?.invoke(r.record.id)
                                is AddResult.Failed -> android.widget.Toast.makeText(phone, r.reason, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                        "archive" -> session.toggleArchived(id)
                    }
                })
            }
        }
    }
    renaming?.let { conv ->
        NameSheet(
            title = "Rename this chat", initial = conv.title, existing = emptyList(), clearLabel = "Use its first message",
            onSet = { session.setConversationTitle(conv.rootId, it.orEmpty()); renaming = null },
            onDismiss = { renaming = null },
        )
    }
    filing?.let { id ->
        NameSheet(
            title = "Put it in a project", initial = projects[id].orEmpty(),
            existing = projects.values.distinct().sorted(), clearLabel = "Take it out".takeIf { projects[id] != null },
            onSet = { session.setConversationProject(id, it); filing = null },
            onDismiss = { filing = null },
        )
    }
}

/** Evaluates [preset]'s query through [ConversationFacetFilter]. */
private fun List<Conversations.Summary>.filterByPreset(
    preset: ChatsPreset,
    bookmarked: Set<String>,
    projects: Map<String, String>,
): List<Conversations.Summary> {
    val root = QueryParser.parse(preset.query).root
    return filter { ConversationFacetFilter.matches(it, it.rootId in bookmarked, projects[it.rootId], root) }
}

/** The one line under a chat's name: when, where it is filed and what it grew from. */
internal fun chatDetail(
    conv: Conversations.Summary,
    project: String?,
    from: ThreadChains.LineagePointer?,
    fromTitle: String?,
    whenText: String = relativeTime(conv.lastUpdatedAt),
    tags: List<String> = emptyList(),
): String = listOfNotNull(
    whenText,
    project,
    tags.takeIf { it.isNotEmpty() }?.joinToString(", "),
    if (conv.branchCount > 1) "${conv.branchCount} branches" else null,
    from?.let {
        val verb = if (it.lineageKind == TreeFork.LineageKind.SPAWN) "Started" else "Forked"
        "$verb from ${fromTitle ?: "an earlier chat"}"
    },
).joinToString("  ·  ")

/** The tags chats carry, most used first. Tapping one shows only its chats; tapping it again shows all. */
@Composable
private fun Tags(all: List<String>, chosen: String?, onPick: (String) -> Unit) {
    val top = all.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(10)
    if (top.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        top.forEach { t -> HyleChoicePill(t == chosen, { onPick(t) }, t) }
    }
}

private fun glyphFor(action: String): HyleGlyph = when (action) {
    "toggle_star" -> HyleGlyph.BOOKMARK
    "rename" -> HyleGlyph.EDIT
    "assign_project" -> HyleGlyph.DOCUMENT
    "open_source" -> HyleGlyph.TREE
    "record" -> HyleGlyph.INFO
    "loop" -> HyleGlyph.LOOP
    "several" -> HyleGlyph.CHECK
    else -> HyleGlyph.DOWN
}

/** What can be done with several chats at once. Only chats on the screen's list are ever counted or changed. */
@Composable
private fun SeveralBar(
    chosen: BulkSelection,
    inView: List<String>,
    starred: Set<String>,
    archived: Boolean,
    projects: Map<String, String>,
    modifier: Modifier,
    onChange: (BulkSelection?) -> Unit,
    onStar: (Set<String>) -> Unit,
    onArchive: (Set<String>) -> Unit,
    onProject: (Set<String>, String?) -> Unit,
) {
    val c = LocalHyleColors.current
    var filing by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(28.dp)).background(c.raised).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (chosen.isEmpty) "Tap the chats you want" else "${chosen.count} chosen",
                style = MaterialTheme.typography.bodyLarge, color = c.textHigh, modifier = Modifier.weight(1f),
            )
            if (chosen.count < inView.size) HylePill("All", { onChange(chosen.selectAll(inView)) }, tone = HylePillTone.TEXT)
            HylePill("Done", { onChange(null) }, tone = HylePillTone.TEXT)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val unstar = !chosen.isEmpty && starred.containsAll(chosen.selected)
            HylePill(if (unstar) "Remove star" else "Star", { onStar(chosen.toSwitch(starred)) }, enabled = !chosen.isEmpty, secondary = true)
            HylePill("Put in a project", { filing = true }, enabled = !chosen.isEmpty, secondary = true)
            HylePill(if (archived) "Bring back" else "Archive", { onArchive(chosen.selected) }, enabled = !chosen.isEmpty, secondary = true)
        }
    }
    if (filing) NameSheet(
        title = if (chosen.count == 1) "Put it in a project" else "Put ${chosen.count} chats in a project", initial = "",
        existing = projects.values.distinct().sorted(), clearLabel = "Take them out".takeIf { chosen.selected.any(projects::containsKey) },
        onSet = { onProject(chosen.selected, it); filing = false },
        onDismiss = { filing = false },
    )
}

@Composable
private fun ChatRow(
    title: String,
    detail: String,
    mark: ConversationMark,
    pulse: ConversationPulse,
    active: Boolean,
    starred: Boolean,
    enabled: Boolean,
    /** While several are being chosen: whether this one is. */
    chosen: Boolean? = null,
    onOpen: () -> Unit,
    onMore: () -> Unit,
) {
    val c = LocalHyleColors.current
    val haptics = rememberHyleHaptics()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(20.dp))
            .combinedClickable(enabled = enabled, role = Role.Button, onClick = onOpen, onLongClick = { haptics.tap(); onMore() })
            .semantics {
                selected = chosen ?: active
                if (chosen != null) stateDescription = if (chosen) "Chosen" else "Not chosen"
                else customActions = listOf(CustomAccessibilityAction("Star, rename or file") { onMore(); true })
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (chosen != null) Box(
            Modifier.size(24.dp).clip(CircleShape).background(if (chosen) c.textHigh else c.inset), contentAlignment = Alignment.Center,
        ) { if (chosen) HyleGlyphIcon(HyleGlyph.CHECK, c.ink, size = 16.dp) }
        else ConversationMarker(mark, pulse, active)
        Column(Modifier.weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis,
                // The open chat says so in weight as well as in its mark, never by colour alone.
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                if (active) "Open now  ·  $detail" else detail,
                style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (starred) HyleGlyphIcon(HyleGlyph.BOOKMARK, c.textHigh, size = 18.dp, solid = true)
    }
}

@Composable
private fun ImageRow(node: MessageNode, project: String?, starred: Boolean, enabled: Boolean, onOpen: () -> Unit, onMore: () -> Unit) {
    val c = LocalHyleColors.current
    val haptics = rememberHyleHaptics()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .combinedClickable(enabled = enabled, role = Role.Button, onClick = onOpen, onLongClick = { haptics.tap(); onMore() })
            .semantics { customActions = listOf(CustomAccessibilityAction("Star or file") { onMore(); true }) }
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        node.metadata[Conversations.IMAGE_KEY]?.let {
            FileImage(it, Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(20.dp)))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(relativeTime(node.createdAt), project).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.weight(1f),
            )
            if (starred) HyleGlyphIcon(HyleGlyph.BOOKMARK, c.textHigh, size = 18.dp, solid = true)
        }
    }
}

@Composable
private fun GroupName(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = LocalHyleColors.current.textHigh,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** One name to type or pick. [onSet] gets null when the name is taken away. */
@Composable
private fun NameSheet(
    title: String,
    initial: String,
    existing: List<String>,
    clearLabel: String?,
    onSet: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    ChatSheet(onDismiss) {
        SheetTitle(title)
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            HyleField(value = text, onValueChange = { text = it }, label = "Name", singleLine = true, modifier = Modifier.fillMaxWidth())
            if (existing.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    existing.forEach { HyleChoicePill(text == it, { text = it }, it) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HylePill("Save", { onSet(text.trim().ifBlank { null }) }, enabled = text.isNotBlank())
                if (clearLabel != null) HylePill(clearLabel, { onSet(null) }, tone = HylePillTone.TEXT)
            }
        }
    }
}

// Relative time through the JVM-tested LocaleFormat: "just now / N minutes ago / …" with
// locale-localized digits, falling back to the locale's absolute date past a week.
internal fun relativeTime(millis: Long): String =
    dev.fonebrew.domain.format.LocaleFormat.relativeOrAbsolute(
        epochMillis = millis,
        nowMillis = System.currentTimeMillis(),
        zone = java.time.ZoneId.systemDefault(),
        locale = java.util.Locale.getDefault(),
    )
