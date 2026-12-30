package dev.fonebrew.ui.rooms

import dev.fonebrew.domain.git.title
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HylePill
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow
import com.asystemofcells.hyle.cells.HyleFocusLens
import com.asystemofcells.hyle.cells.HyleLensActions
import com.asystemofcells.hyle.cells.HyleLensHeading
import com.asystemofcells.hyle.component.HyleContextMenu
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.thread.ThreadChains
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.TreeOutline
import dev.fonebrew.ui.ChatViewModel
import kotlinx.coroutines.launch

/**
 * The z-axis view (§5): the current conversation abstracted into its branching
 * structure — same data, different zoom level. Reached by pinching out on the
 * thread; pinch in (or tap a node) to descend back into the flow at that point.
 */
@Composable
fun TreeRoom(
    viewModel: ChatViewModel,
    onNodeChosen: () -> Unit,
) {
    val rows by viewModel.treeOutline.collectAsState()
    val chains by viewModel.threadChains.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val container = (context.applicationContext as dev.fonebrew.FonebrewApp).container
    val hosts by container.gitHostStore.hosts.collectAsState()
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var handoff by remember { mutableStateOf<String?>(null) }
    // THREAD_TOPOLOGY_PLAN.md WP10: whether the native GraphRoom overlay is open — function-scope
    // (not inside the Column below) so the `if (showGraphRoom)` launch at the bottom of this
    // composable, alongside `handoff?.let { ... }`, can see it.
    var showGraphRoom by remember { mutableStateOf(false) }

    // Brief §6.1: the Tree is tabbed over one git-like tree — conversation branches, commits
    // branch, builds branch. Builds moved here from Develop. "Chain" (WP6) is the
    // cross-conversation view: every root grouped into its Fork/Spawn mega-thread. "Graph"
    // (WP10) opens the native living-graph room on top, rather than swapping tab content — it
    // launches `GraphRoom` as its own full-screen overlay and returns here (tab 0) when it closes,
    // so selecting it never advances `treeTab`.
    var treeTab by rememberSaveable { mutableStateOf(0) }
    val contentBlock: @Composable () -> Unit = {
        when (treeTab) {
            0 -> {
                note?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                }
                if (rows.isEmpty()) {
                    Text(
                        "This chat has no messages yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        items(rows, key = { it.node.id }) { row ->
                            TreeNodeRow(
                                row = row,
                                enabled = !state.isGenerating,
                                onTap = {
                                    viewModel.branchFrom(row.node.id)
                                    onNodeChosen()
                                },
                            )
                        }
                    }
                }
            }
            1 -> CommitsView()
            2 -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                // Builds live in the Tree now (§6.1): the build branch, tied to its commit.
                dev.fonebrew.ui.develop.BuildsFacet()
            }
            else -> ChainListView(
                chains = chains,
                onOpen = { rootId -> viewModel.openConversation(rootId); onNodeChosen() },
            )
        }
    }

    // Back means "return to the thread": SpatialRoot wires [onNodeChosen] to closing every room.
    RoomWithTabs(
        title = "Tree",
        tabs = listOf("This chat", "Family", "Map", "Commits", "Builds"),
        selected = TREE_ORDER.indexOf(treeTab),
        onSelect = { i -> if (TREE_ORDER[i] == TREE_GRAPH) showGraphRoom = true else treeTab = TREE_ORDER[i] },
        onBack = onNodeChosen,
        actions = { HyleGlyphButton(HyleGlyph.MORE, "More for this chat's tree", { more = true }) },
    ) { contentBlock() }

    val saveFiles = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { to ->
        if (to != null) container.syncScope.launch {
            note = dev.fonebrew.data.kept {
                val n = context.contentResolver.openOutputStream(to, "wt")!!.use { dev.fonebrew.domain.sync.TreeZip.write(container.nodePages, it) { done -> note = "Saving, $done messages so far" } }
                "Saved $n messages."
            }.getOrElse { "That didn't save. " + dev.fonebrew.domain.net.Trouble.of(it, "Choose another place and try again.") }
        }
    }
    val gate = rememberChatSendGate()
    gate.Sheet()
    if (more) {
        val host = hosts.firstOrNull()
        ChatSheet({ more = false }) {
            SheetRow(
                "Back up to your Git host", HyleGlyph.UP,
                host?.title ?: "Connect one in Settings, Dev",
                enabled = host != null,
                onClick = {
                    more = false
                    if (host != null && !container.gitHostStore.canSignIn(host)) note = "Your sign-in for ${host.repo} is missing. Add it again in Settings, Dev."
                    else if (host != null) gate.before(host, { note = it }) {
                        container.syncScope.launch {
                            note = container.gitBackup.backUp(host, container.gitHostStore.token(host.id).orEmpty()) { note = "Backing up, $it messages so far" }
                                .fold({ dev.fonebrew.domain.sync.GitSyncWords.sent(it, 0) }, { dev.fonebrew.domain.sync.GitSyncWords.stopped(it) })
                        }
                    }
                },
            )
            SheetRow("Hand this chat to another assistant", HyleGlyph.COPY, "A plain text summary to share", enabled = rows.isNotEmpty(), onClick = { more = false; handoff = buildHandoff(rows) })
            SheetRow("Save every chat as files", HyleGlyph.DOCUMENT, "A zip with one open file for each message", onClick = { more = false; saveFiles.launch("fonebrew-chats.zip") })
        }
    }

    handoff?.let { text ->
        HyleFocusLens(visible = true, onDismiss = { handoff = null }) {
            HyleLensHeading("Handoff summary")
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
            HyleLensActions {
                HylePill("Close", secondary = true, onClick = { handoff = null })
                Spacer(Modifier.width(8.dp))
                HylePill("Share", onClick = { shareText(context, "Fonebrew handoff", text); handoff = null })
            }
        }
    }

    if (showGraphRoom) {
        dev.fonebrew.ui.graph.GraphRoom(
            viewModel = viewModel,
            onOpenNode = { nodeId -> viewModel.branchFrom(nodeId); onNodeChosen() },
            onClose = { showGraphRoom = false },
        )
    }
}

/** The graph opens over the room, so choosing it never becomes the tab underneath. */
private const val TREE_GRAPH = 4

/** Tab ids in the order they show: what is about this chat first, then code. */
private val TREE_ORDER = listOf(0, 3, TREE_GRAPH, 1, 2)

/** A plain-text digest of the active path — for handing the thread to another agent/AI (§F4). */
private fun buildHandoff(rows: List<TreeOutline.Row>): String = buildString {
    appendLine("# Conversation handoff")
    val active = rows.filter { it.onActivePath }
    appendLine("Turns on the active path: ${active.size} (of ${rows.size} total nodes).")
    val models = active.mapNotNull { it.node.modelId }.distinct()
    if (models.isNotEmpty()) appendLine("Models: ${models.joinToString(", ") { it.substringAfter(':') }}")
    appendLine()
    active.forEach { r ->
        val who = when (r.node.role) {
            Role.USER -> "User"
            Role.ASSISTANT -> "Assistant"
            Role.SYSTEM -> "System"
        }
        val body = r.node.content.ifBlank {
            if (r.node.metadata.containsKey(Conversations.IMAGE_KEY)) "(image)" else "…"
        }
        appendLine("## $who")
        appendLine(if (body.length <= 1500) body else body.take(1500) + "\n(cut here, ${body.length - 1500} more characters)")
        appendLine()
    }
}

private fun shareText(context: android.content.Context, title: String, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_SUBJECT, title)
        putExtra(android.content.Intent.EXTRA_TEXT, text)
    }
    context.startActivity(
        android.content.Intent.createChooser(send, title).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/**
 * THREAD_TOPOLOGY_PLAN.md WP6's "Chain" chip: every conversation grouped into its Fork/Spawn
 * mega-thread ([dev.fonebrew.domain.thread.ThreadChains]), cross-conversation (unlike the
 * "Conversation" tab above, which is scoped to the active root). A chain with no fork/spawn
 * history renders as one compact row; a multi-root chain expands into its family, oldest first,
 * each link tagged with how it joined ([TreeFork.LineageKind]) and how many chapter/compaction
 * markers it carries.
 */
@Composable
private fun ChainListView(chains: List<ThreadChains.Chain>, onOpen: (String) -> Unit) {
    if (chains.isEmpty()) {
        Text(
            "Fork a chat, or start one from a message, and the family shows up here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        items(chains, key = { it.originRootId }) { chain -> ChainCard(chain, onOpen) }
    }
}

@Composable
private fun ChainCard(chain: ThreadChains.Chain, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (chain.isMultiRoot) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(
                    "${chain.rootCount} chats, one family",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (chain.totalChapters > 0 || chain.totalCompactions > 0) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        buildString {
                            if (chain.totalChapters > 0) append("${chain.totalChapters} chapters")
                            if (chain.totalChapters > 0 && chain.totalCompactions > 0) append(" · ")
                            if (chain.totalCompactions > 0) append("${chain.totalCompactions} compactions")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            chain.links.forEach { link -> ChainLinkRow(link, indent = true, onOpen) }
        } else {
            ChainLinkRow(chain.links.single(), indent = false, onOpen)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChainLinkRow(link: ThreadChains.ChainLink, indent: Boolean, onOpen: (String) -> Unit) {
    // Desktop-class kit §3: long-press (+ a TalkBack custom action) opens a HyleContextMenu —
    // see [chainLinkMenuItems]. The row's own tap-to-open stays exactly as it was.
    var menuOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { onOpen(link.rootId) },
                    onLongClick = { menuOpen = true },
                )
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Open chain link actions") { menuOpen = true; true },
                    )
                }
                .padding(start = if (indent) 16.dp else 0.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    link.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val lineage = link.lineage
                if (lineage != null) {
                    Text(
                        // TreeFork.LineageKind.name is lowercased for display; an unrecognised/absent
                        // kind (a future WP's lineage source, or a malformed payload) still shows the
                        // link exists — "linked from …" — rather than hiding it.
                        "${lineage.lineageKind?.name?.lowercase() ?: "linked"} from a prior turn",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (link.chapterCount > 0) {
                Text(
                    "${link.chapterCount} ch",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (menuOpen) {
            HyleContextMenu(
                expanded = true,
                onDismissRequest = { menuOpen = false },
                items = chainLinkMenuItems(),
                onItemClick = { id -> if (id == "open") onOpen(link.rootId) },
            )
        }
    }
}

@Composable
private fun TreeNodeRow(row: TreeOutline.Row, enabled: Boolean, onTap: () -> Unit) {
    val c = LocalHyleColors.current
    // One step in per fork and not per message, or a long chat would march off the screen.
    val who = when (row.node.role) {
        Role.USER -> "You"
        Role.ASSISTANT -> "Model"
        Role.SYSTEM -> "System"
    }
    val image = row.node.metadata.containsKey(Conversations.IMAGE_KEY)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .clickable(enabled = enabled, onClick = onTap)
            .semantics { stateDescription = if (row.onActivePath) "In this chat" else "Another branch" }
            .padding(start = 12.dp * minOf(row.forks, 6)),
    ) {
        // The thread itself: solid and marked where this chat runs, faint where a branch left it.
        Canvas(Modifier.width(20.dp).fillMaxHeight()) {
            val x = 5.dp.toPx()
            val y = 22.dp.toPx()
            drawLine(if (row.onActivePath) c.violet.copy(alpha = 0.5f) else c.hairline, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5.dp.toPx())
            drawCircle(c.ink, radius = 6.dp.toPx(), center = Offset(x, y))
            if (row.onActivePath) drawCircle(c.violet, radius = 4.dp.toPx(), center = Offset(x, y))
            else drawCircle(c.textMid, radius = 3.5.dp.toPx(), center = Offset(x, y), style = Stroke(1.5.dp.toPx()))
        }
        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
            Text(
                buildString {
                    append(who)
                    if (image) append(", image")
                    if (row.isBranchPoint) append(" · ${row.childCount} ways on from here")
                },
                style = MaterialTheme.typography.bodySmall, color = c.textMid,
            )
            Text(
                row.node.content.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: if (image) "Image" else "…",
                style = MaterialTheme.typography.bodyMedium,
                color = if (row.onActivePath) c.textHigh else c.textMid,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
