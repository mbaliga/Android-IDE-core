// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.thread.EdgeDerivation
import dev.fonebrew.domain.thread.GraphWords
import dev.fonebrew.ui.rooms.LocalOpenMap
import dev.fonebrew.ui.rooms.RoomHeader
import dev.fonebrew.domain.thread.ThreadEdgeKind
import dev.fonebrew.domain.thread.ThreadGraph
import dev.fonebrew.domain.thread.ThreadGraphAnalytics
import dev.fonebrew.domain.thread.ThreadGraphEdge
import dev.fonebrew.domain.thread.ThreadGraphExplainPath
import dev.fonebrew.domain.thread.ThreadGraphNode
import dev.fonebrew.domain.thread.ThreadMapLayout
import dev.fonebrew.domain.thread.ThreadNodeKind
import com.asystemofcells.hyle.cells.HyleRadialMenu
import com.asystemofcells.hyle.cells.HyleRadialMenuItem
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.ui.ChatViewModel
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val COL_SPACING = 180.dp
private val ROW_SPACING = 92.dp
private val CANVAS_PADDING = 60.dp
private val NODE_SIZE = 40.dp

/** Graph-wave lane B: how close (in content-space pixels, before pan/zoom) a tap must land to a
 *  drawn edge for [ThreadMapCanvas] to treat it as an edge tap rather than empty canvas. No
 *  device to tune this on — see this file's own "Environment honesty" precedent; the owner may
 *  want to adjust it once verified by touch. */
private val EDGE_TAP_THRESHOLD = 14.dp

/**
 * **WP10** — the living graph, native (THREAD_TOPOLOGY_PLAN.md WP10 "Native graph surfaces"):
 * every conversation/fork/spawn/marker/delegation the whole app knows about, laid out by
 * [ThreadMapLayout] (chains as columns, turn depth as rows) and rendered on a pan/zoom canvas that
 * reuses `ui/loops/LoopRoom.kt`'s `LoopCanvas` shape (dot-grid backdrop, `Canvas`-drawn edges, node
 * `Box`es with their own `pointerInput`) — the graph editor precedent the plan names for this WP.
 * Opened from TreeRoom's "Graph" chip; [onOpenNode] mirrors [dev.fonebrew.ui.ChatViewModel.branchFrom]
 * + "close everything" the same way `TreeRoom`'s own row tap already does, so jumping from the
 * graph lands exactly where tapping the same node in the flat Tree list would.
 *
 * Read-only: unlike the Loop editor, nothing here can be dragged into a different position — the
 * layout is a deterministic projection of the tree, not a user-arranged canvas (there's nothing to
 * save). Tap a node for its [NodeSheet] (kind/label/time + an "Open" button when the node
 * has somewhere to jump to); long-press fans the same two actions through [HyleRadialMenu] as a
 * faster path — never the *only* path, so the whole surface stays reachable by tap alone.
 *
 * **Binding constraint 6 (WCAG 1.4.1):** node kind is never colour-only — [glyphFor] pairs a
 * distinct **shape** with each [ThreadNodeKind], and the on-screen [Legend] spells out shape+label
 * together, so kind is legible with colour perception off entirely.
 *
 * The **observer remarks** are a separate, explicit "In words" panel that calls
 * [ChatViewModel.observerRemarks] — gated by [ChatViewModel.observerEnabled] (owner decision 5) —
 * never fetched automatically, per [dev.fonebrew.domain.thread.ObserverScript]'s "presented on
 * request, never pushed" rule.
 *
 * **WP11** adds the "Large view" entry point next to it: once [graph] has loaded and
 * [dev.fonebrew.domain.disclosure.Surface.GRAPH_DEEP] is revealed at the session's current
 * [dev.fonebrew.domain.disclosure.DisclosureTier], a second button opens [GraphWebRoom] — the same
 * [ThreadGraph] snapshot, rendered by G6 in a locked-down WebView (`docs/design`'s hybrid-
 * rendering decision) as a second full-screen overlay on top of this one.
 */
@Composable
fun GraphRoom(
    viewModel: ChatViewModel,
    onOpenNode: (String) -> Unit,
    onClose: () -> Unit,
) {
    var graph by remember { mutableStateOf<ThreadGraph?>(null) }
    // The graph holds no message text, so names come from the messages themselves.
    var said by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    var loadError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        said = runCatching { container.repository.tree().allNodes().associate { it.id to it.content.take(200) } }.getOrDefault(emptyMap())
        runCatching { viewModel.loadThreadGraph() }.fold(
            onSuccess = { graph = it },
            onFailure = { loadError = "The graph could not be opened. Go back and try again." },
        )
    }

    var selectedNodeId by remember { mutableStateOf<String?>(null) }
    var selectedEdge by remember { mutableStateOf<ThreadGraphEdge?>(null) }
    var radialNodeId by remember { mutableStateOf<String?>(null) }
    // One panel at a time sits under the map, and tapping its pill again puts it away.
    var panel by remember { mutableStateOf<GraphPanel?>(null) }
    var showDeepView by remember { mutableStateOf(false) }
    val explainMode = panel == GraphPanel.LINK
    var explainFromId by remember { mutableStateOf<String?>(null) }
    var explainToId by remember { mutableStateOf<String?>(null) }
    val disclosureTier by viewModel.disclosureTier.collectAsState()
    // WP11's G6 deep-view entry point — Surface.GRAPH_DEEP is POWER-tier, same "surface + tier"
    // gate every other disclosure-controlled entry point uses (Disclosure.isRevealed).
    val deepViewRevealed = dev.fonebrew.domain.disclosure.Disclosure.isRevealed(
        dev.fonebrew.domain.disclosure.Surface.GRAPH_DEEP,
        dev.fonebrew.domain.disclosure.Disclosure.tierOf(disclosureTier),
    )
    val nodesById = remember(graph) { graph?.nodes.orEmpty().associateBy { it.id } }
    val nameOf: (String) -> String = { GraphWords.name(nodesById[it], said[it]) }

    // Graph-wave lane B — descriptive analytics over whatever [graph] this room already loaded,
    // recomputed only when the graph itself (or, for the explain-path picker, the picked node
    // pair) changes; every one of these is a plain pure-function call over already-loaded facts,
    // never a second store read. Empty/EMPTY_ROLLUP while [graph] hasn't loaded yet — never a
    // fabricated non-zero placeholder.
    val decisionRollup = remember(graph) { graph?.let(ThreadGraphAnalytics::decisionOutcomeRollup) ?: ThreadGraphAnalytics.EMPTY_ROLLUP }
    val hotPathCount = remember(graph) { graph?.let { ThreadGraphAnalytics.hotPaths(it).size } ?: 0 }
    val orphanedBranchCount = remember(graph) { graph?.let { ThreadGraphAnalytics.orphanedBranches(it).size } ?: 0 }
    val explainResult = remember(explainFromId, explainToId, graph) {
        val g2 = graph
        val from = explainFromId
        val to = explainToId
        if (g2 != null && from != null && to != null) {
            // INFERRED edges (hot-path siblings) are folded in here too — ThreadGraphExplainPath's
            // own two-pass contract means they only ever surface as [inferredAlternative], never
            // silently substituted for a recorded path (see that object's own KDoc).
            ThreadGraphExplainPath.explain(g2.copy(edges = g2.edges + ThreadGraphAnalytics.hotPathEdges(g2)), from, to)
        } else {
            null
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalOpenMap provides null) { RoomHeader("Graph", onBack = onClose) }
                GraphPills(
                    panel = panel,
                    onPanel = { panel = it.takeIf { p -> p != panel }; explainFromId = null; explainToId = null },
                    // The same graph, handed over whole: GraphWebRoom only draws.
                    onLargeView = { showDeepView = true }.takeIf { deepViewRevealed && graph != null },
                )

                BoxWithConstraints(Modifier.weight(1f).fillMaxSize()) {
                    val density = LocalDensity.current
                    val roomCenter = with(density) { Offset(maxWidth.toPx() / 2f, maxHeight.toPx() / 2f) }
                    val g = graph
                    when {
                        loadError != null -> Text(
                            loadError ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        )
                        g == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        g.nodes.isEmpty() -> Text(
                            "Your chats show up here as you write, and split where you fork one or start one from a message.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        )
                        else -> {
                            // Graph-wave lane B: hot-path INFERRED edges are merged onto the
                            // rendered graph here (never mutating [g]/[graph] itself, and never fed
                            // back through ThreadGraphProjector) — ThreadMapLayout ignores any edge
                            // kind it doesn't itself use for column/row placement (FORK/SPAWN/REPLY
                            // only, per its own KDoc), so this is layout-neutral, purely additive.
                            val displayGraph = remember(g) { g.copy(edges = g.edges + ThreadGraphAnalytics.hotPathEdges(g)) }
                            val layout = remember(displayGraph) { ThreadMapLayout.compute(displayGraph) }
                            val nodeStatsById = remember(g) { ThreadGraphAnalytics.nodeStats(g).associateBy { it.nodeId } }
                            ThreadMapCanvas(
                                graph = displayGraph,
                                layout = layout,
                                nodeStatsById = nodeStatsById,
                                spoken = { "${GraphWords.kind(it.kind)}, ${GraphWords.says(it, said[it.id]) ?: GraphWords.time(it.at)}" },
                                onTapNode = { id ->
                                    if (explainMode) {
                                        when {
                                            explainFromId == null -> explainFromId = id
                                            explainToId == null && id != explainFromId -> explainToId = id
                                            else -> {
                                                explainFromId = id
                                                explainToId = null
                                            }
                                        }
                                    } else {
                                        selectedNodeId = id
                                    }
                                },
                                onLongPressNode = { id -> if (!explainMode) radialNodeId = id },
                                onTapEdge = { edge -> if (!explainMode) selectedEdge = edge },
                            )
                        }
                    }
                    radialNodeId?.let { id ->
                        val node = graph?.nodes?.firstOrNull { it.id == id }
                        if (node != null) {
                            NodeRadialMenu(
                                node = node,
                                anchor = roomCenter,
                                onOpen = { target -> radialNodeId = null; onOpenNode(target) },
                                onDetails = { radialNodeId = null; selectedNodeId = id },
                                onDismiss = { radialNodeId = null },
                            )
                        }
                    }
                }

                graph?.nodes?.takeIf { it.isNotEmpty() }?.let { shown -> Legend(ThreadNodeKind.entries.filter { k -> shown.any { it.kind == k } }) }

                when (panel) {
                    GraphPanel.COUNTS -> CountsPanel(GraphWords.numbers(decisionRollup, hotPathCount, orphanedBranchCount))
                    GraphPanel.LINK -> LinkPanel(explainFromId, explainToId, explainResult, nameOf) { explainFromId = null; explainToId = null }
                    GraphPanel.SHAPE -> ShapePanel(viewModel)
                    null -> Unit
                }
            }
        }
    }

    selectedNodeId?.let { id ->
        val node = graph?.nodes?.firstOrNull { it.id == id }
        if (node != null) {
            NodeSheet(
                node = node,
                said = said[id],
                onOpen = openTargetId(node)?.let { target -> { selectedNodeId = null; onOpenNode(target) } },
                onDismiss = { selectedNodeId = null },
            )
        } else {
            selectedNodeId = null
        }
    }

    // Graph-wave lane B: tapping a drawn edge (native canvas — see ThreadMapCanvas's own edge-hit
    // detection) shows its kind/derivation/because as TEXT, the same "never leave a line-style/
    // dash cue as the only way to read a value" discipline NodeSheet already follows for
    // outcome/confidence (binding constraint 6 / WCAG 1.4.1).
    selectedEdge?.let { edge ->
        LinkSheet(edge, nameOf) { selectedEdge = null }
    }

    if (showDeepView) {
        val g = graph
        if (g != null) {
            // The same hot-path INFERRED edges the native canvas draws, folded in here too so the
            // G6 deep room shows the identical picture rather than a strict subset of it.
            val merged = remember(g) { g.copy(edges = g.edges + ThreadGraphAnalytics.hotPathEdges(g)) }
            GraphWebRoom(graph = merged, onClose = { showDeepView = false })
        } else {
            showDeepView = false
        }
    }
}

/** Where "Open" lands for [node] — the node itself for a real tree node, its anchor for a marker
 *  or delegation, or nothing for an unanchored marker (never fabricated). A COMMIT node (1.2.0)
 *  has no conversation view of its own — like MARKER/DECISION/DELEGATION, "Open" lands on the
 *  message/run node it's anchored from (its `parentId`), never the commit itself. */
private fun openTargetId(node: ThreadGraphNode): String? = when (node.kind) {
    ThreadNodeKind.MESSAGE, ThreadNodeKind.FORK_ROOT, ThreadNodeKind.SPAWN_ROOT, ThreadNodeKind.RUN_ROOT -> node.id
    ThreadNodeKind.MARKER, ThreadNodeKind.DECISION, ThreadNodeKind.DELEGATION, ThreadNodeKind.COMMIT -> node.parentId
}

@Composable
private fun NodeRadialMenu(node: ThreadGraphNode, anchor: Offset, onOpen: (String) -> Unit, onDetails: () -> Unit, onDismiss: () -> Unit) {
    val target = openTargetId(node)
    val items = buildList {
        if (target != null) {
            add(
                HyleRadialMenuItem(
                    label = "Open",
                    glyph = { tint -> drawCircle(tint, radius = size.minDimension / 3f) },
                    onClick = { onOpen(target) },
                ),
            )
        }
        add(
            HyleRadialMenuItem(
                label = "Details",
                glyph = { tint -> drawRect(tint, topLeft = center * 0.5f, size = size * 0.4f) },
                onClick = onDetails,
            ),
        )
    }
    // Anchored at the room's centre — a Canvas-drawn node moves under pan/zoom, so this fans from
    // a stable point in the room rather than a stale pre-gesture coordinate; the connector threads
    // HyleRadialMenu draws still make "these options came from a long-press" legible without
    // needing a precise per-node anchor.
    HyleRadialMenu(
        visible = true,
        anchor = anchor,
        items = items,
        onDismiss = onDismiss,
        modifier = Modifier.fillMaxSize(),
    )
}

/** Shape (never colour alone — binding constraint 6) + colour per [ThreadNodeKind]. */
internal fun glyphFor(kind: ThreadNodeKind, colors: com.asystemofcells.hyle.theme.HyleColors): DrawScope.() -> Unit = when (kind) {
    ThreadNodeKind.MESSAGE -> { { drawCircle(colors.textMid, radius = size.minDimension / 2f) } }
    ThreadNodeKind.FORK_ROOT -> {
        {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(size.width / 2f, 0f)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(path, colors.cyan)
        }
    }
    ThreadNodeKind.SPAWN_ROOT -> { { drawRect(colors.warning, size = size) } }
    ThreadNodeKind.RUN_ROOT -> {
        // A hexagon — distinct from every other filled shape here (circle/triangle/rect/diamond/
        // star/cross), matching this kind's own 'hexagon' G6 built-in type on the deep view.
        {
            val w = size.width; val h = size.height
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.25f, 0f); lineTo(w * 0.75f, 0f); lineTo(w, h / 2f)
                lineTo(w * 0.75f, h); lineTo(w * 0.25f, h); lineTo(0f, h / 2f)
                close()
            }
            drawPath(path, colors.error)
        }
    }
    ThreadNodeKind.MARKER -> {
        {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(size.width / 2f, 0f)
                lineTo(size.width, size.height / 2f)
                lineTo(size.width / 2f, size.height)
                lineTo(0f, size.height / 2f)
                close()
            }
            drawPath(path, colors.success)
        }
    }
    ThreadNodeKind.DECISION -> {
        // A 5-point star — distinct from MARKER's diamond and DELEGATION's cross. The deep G6
        // view uses its own 'ellipse' built-in for this kind instead (see build-graph-room.js's
        // own comment) — the two surfaces don't share one shape vocabulary 1:1, only "each kind
        // gets its own distinct shape" as the rule both independently satisfy.
        {
            val cx = size.width / 2f; val cy = size.height / 2f
            val outerR = size.minDimension / 2f; val innerR = outerR * 0.42f
            val path = androidx.compose.ui.graphics.Path()
            for (i in 0 until 10) {
                val angle = (Math.PI / 5 * i - Math.PI / 2).toFloat()
                val r = if (i % 2 == 0) outerR else innerR
                val x = cx + r * cos(angle); val y = cy + r * sin(angle)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, colors.textHigh)
        }
    }
    ThreadNodeKind.DELEGATION -> {
        {
            val t = size.minDimension * 0.28f
            drawRect(colors.violet, topLeft = Offset(0f, size.height / 2f - t / 2f), size = androidx.compose.ui.geometry.Size(size.width, t))
            drawRect(colors.violet, topLeft = Offset(size.width / 2f - t / 2f, 0f), size = androidx.compose.ui.geometry.Size(t, size.height))
        }
    }
    ThreadNodeKind.COMMIT -> {
        // 1.2.0, minimal (schema-only work package — full rendering polish is a later work
        // package's job, per this file's own audit history for prior kinds): a diagonal "X"
        // cross, distinct from DELEGATION's upright "+" cross and every other glyph here
        // (circle/triangle/rect/hexagon/diamond/star). colors.outline is otherwise unused in
        // this file, so COMMIT gets its own colour too, not just its own shape.
        {
            val t = size.minDimension * 0.22f
            drawLine(colors.outline, Offset(0f, 0f), Offset(size.width, size.height), t, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(colors.outline, Offset(size.width, 0f), Offset(0f, size.height), t, androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

/**
 * A small, shape-only badge drawn at a DELEGATION glyph's corner for its
 * [dev.fonebrew.domain.thread.DelegationOutcome] (2026-08-29 audit, gap 2) — a second,
 * non-colour-alone channel alongside the outcome TEXT [NodeSheet] always shows (binding
 * constraint 6 / WCAG 1.4.1: never colour-only). Neutral [colors.textHigh] on purpose — the
 * differentiator is the badge's SHAPE (hollow ring / filled dot / filled triangle — three
 * genuinely different glyphs), not a colour swap on one shape.
 */
private fun outcomeBadge(
    outcome: dev.fonebrew.domain.thread.DelegationOutcome,
    colors: com.asystemofcells.hyle.theme.HyleColors,
): DrawScope.() -> Unit = {
    val r = size.minDimension * 0.16f
    val center = Offset(size.width - r * 1.1f, r * 1.1f)
    when (outcome) {
        dev.fonebrew.domain.thread.DelegationOutcome.PENDING ->
            drawCircle(
                colors.textHigh, radius = r, center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.35f),
            )
        dev.fonebrew.domain.thread.DelegationOutcome.KEPT ->
            drawCircle(colors.textHigh, radius = r, center = center)
        dev.fonebrew.domain.thread.DelegationOutcome.REVERTED -> {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(center.x, center.y - r)
                lineTo(center.x + r, center.y + r)
                lineTo(center.x - r, center.y + r)
                close()
            }
            drawPath(path, colors.textHigh)
        }
    }
}

/**
 * The pan/zoom canvas: reuses `LoopRoom.kt`'s `LoopCanvas` shape (dot-grid backdrop + `Canvas`-
 * drawn edges + node `Box`es, each with their own `pointerInput`), with a manual top-left-pivot
 * scale+pan transform ([detectTransformGestures]) in place of `LoopCanvas`'s per-node drag — this
 * map's node positions come from [ThreadMapLayout], not a user's own arrangement.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadMapCanvas(
    graph: ThreadGraph,
    layout: ThreadMapLayout.Layout,
    spoken: (ThreadGraphNode) -> String,
    onTapNode: (String) -> Unit,
    onLongPressNode: (String) -> Unit,
    // Graph-wave lane B: [ThreadGraphAnalytics.nodeStats], keyed by id — sizes each node by total
    // degree (SIZE, never a hue/colour swap — binding constraint 6) so a heavily-connected turn
    // (many replies/anchors/hot-path links) visibly reads as more central without a second colour
    // ramp competing with kind's own colour. Defaults empty so every existing call site (none
    // outside this file today) keeps rendering at the plain default size.
    nodeStatsById: Map<String, ThreadGraphAnalytics.NodeStats> = emptyMap(),
    // Graph-wave lane B: tapping empty canvas near a drawn edge (never a node — those already
    // consume the tap via their own combinedClickable) reports the nearest edge under the finger,
    // within EDGE_TAP_THRESHOLD content-space pixels. No device to tune this threshold on — see
    // this file's own "Environment honesty" precedent elsewhere; the owner may want to adjust it.
    onTapEdge: (ThreadGraphEdge) -> Unit = {},
) {
    val colors = LocalHyleColors.current
    val density = LocalDensity.current
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    val colSpacingPx = with(density) { COL_SPACING.toPx() }
    val rowSpacingPx = with(density) { ROW_SPACING.toPx() }
    val paddingPx = with(density) { CANVAS_PADDING.toPx() }
    val nodeSizePx = with(density) { NODE_SIZE.toPx() }
    val edgeTapThresholdPx = with(density) { EDGE_TAP_THRESHOLD.toPx() }

    /** Total degree (in + out) scales the node up to ~1.6x — SIZE is the channel, never a colour
     *  ramp (binding constraint 6). A node absent from [nodeStatsById] (the empty-map default
     *  above) draws at the plain [NODE_SIZE]. */
    fun nodeSizePxFor(id: String): Float {
        val degree = nodeStatsById[id]?.let { it.inDegree + it.outDegree } ?: 0
        val scaleFactor = (1f + 0.08f * degree.coerceAtMost(8)).coerceAtMost(1.6f)
        return nodeSizePx * scaleFactor
    }

    fun centerOf(id: String): Offset? {
        val pos = layout.positions[id] ?: return null
        return Offset(paddingPx + colSpacingPx * pos.column, paddingPx + rowSpacingPx * pos.row)
    }

    /** Perpendicular distance from [point] to the segment [a]-[b] — plain point-to-segment
     *  distance, clamped to the segment's own extent (never the infinite-line distance). */
    fun distanceToSegment(point: Offset, a: Offset, b: Offset): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val lengthSquared = abx * abx + aby * aby
        if (lengthSquared <= 0f) return hypot(point.x - a.x, point.y - a.y)
        val t = (((point.x - a.x) * abx + (point.y - a.y) * aby) / lengthSquared).coerceIn(0f, 1f)
        val nearestX = a.x + t * abx
        val nearestY = a.y + t * aby
        return hypot(point.x - nearestX, point.y - nearestY)
    }

    /** The closest edge to [point] (content-space) within [edgeTapThresholdPx], or `null` when
     *  nothing drawn is close enough — an honest "no edge here," never a best-effort guess past
     *  the threshold. */
    fun edgeNear(point: Offset): ThreadGraphEdge? {
        var best: ThreadGraphEdge? = null
        var bestDistance = edgeTapThresholdPx
        for (edge in graph.edges) {
            val from = centerOf(edge.from) ?: continue
            val to = centerOf(edge.to) ?: continue
            val distance = distanceToSegment(point, from, to)
            if (distance <= bestDistance) {
                bestDistance = distance
                best = edge
            }
        }
        return best
    }

    val contentWidthPx = paddingPx * 2 + colSpacingPx * (layout.columnCount - 1).coerceAtLeast(0)
    val contentHeightPx = paddingPx * 2 + rowSpacingPx * (layout.rowCount - 1).coerceAtLeast(0)
    // 2026-08-29 audit gap 4: looked up per REPLY edge below, for the confidence-weighted stroke —
    // the message-level number itself is only ever readable via a tap (NodeSheet); this
    // is the always-visible line-weight/opacity channel binding constraint 6 also requires never
    // stand alone (paired with that text, never colour-only or opacity-only by itself).
    val nodesById = remember(graph) { graph.nodes.associateBy { it.id } }

    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                detectTransformGestures { _, panChange, zoomChange, _ ->
                    scale = (scale * zoomChange).coerceIn(0.35f, 3f)
                    pan += panChange
                }
            }
            // Graph-wave lane B: a tap that lands on a node is already consumed by that node's own
            // combinedClickable (a CHILD of this Box, processed before this ancestor sees the Main
            // pass — the same nested-clickable cooperation every Compose click handler relies on),
            // so this only ever fires for a tap on empty canvas near a drawn EDGE. Keyed on [graph]
            // (not Unit, unlike the transform-gesture detector above, which touches no per-graph
            // state) so a freshly loaded graph is never explained against a stale closure.
            .pointerInput(graph) {
                detectTapGestures { screenOffset ->
                    val contentPoint = (screenOffset - pan) / scale
                    edgeNear(contentPoint)?.let(onTapEdge)
                }
            },
    ) {
        Box(
            Modifier
                .size(with(density) { contentWidthPx.toDp() }, with(density) { contentHeightPx.toDp() })
                .graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = pan.x; translationY = pan.y
                    transformOrigin = TransformOrigin(0f, 0f)
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // Dot-grid backdrop — same bloom-near-nodes treatment as LoopCanvas.
                val step = 24.dp.toPx(); val baseR = 1.5.dp.toPx(); val bloom = 150.dp.toPx()
                val centers = graph.nodes.mapNotNull { centerOf(it.id) }
                val cols = (size.width / step).toInt() + 2
                val rows = (size.height / step).toInt() + 2
                for (c in 0..cols) for (r in 0..rows) {
                    val p = Offset(c * step, r * step)
                    val nearest = centers.minOfOrNull { hypot(p.x - it.x, p.y - it.y) } ?: continue
                    val t = (1f - nearest / bloom).coerceIn(0f, 1f)
                    if (t <= 0.02f) continue
                    val e = t * t
                    drawCircle(colors.hairline.copy(alpha = colors.hairline.alpha * (0.15f + 0.85f * e)), baseR * (0.7f + 0.7f * e), p)
                }

                for (edge in graph.edges) {
                    val from = centerOf(edge.from) ?: continue
                    val to = centerOf(edge.to) ?: continue
                    val edgeColor = when (edge.kind) {
                        ThreadEdgeKind.REPLY -> colors.textMid.copy(alpha = 0.55f)
                        ThreadEdgeKind.FORK -> colors.cyan.copy(alpha = 0.7f)
                        ThreadEdgeKind.SPAWN -> colors.warning.copy(alpha = 0.7f)
                        ThreadEdgeKind.LINEAGE -> colors.violet.copy(alpha = 0.5f)
                        ThreadEdgeKind.MARKER_ANCHOR, ThreadEdgeKind.DECISION_ANCHOR, ThreadEdgeKind.DELEGATION_ANCHOR -> colors.hairline
                        // 1.2.0, minimal (schema-only work package — see glyphFor's own note):
                        // colors.outline pairs this edge with the COMMIT node glyph above.
                        ThreadEdgeKind.COMMIT_ANCHOR -> colors.outline.copy(alpha = 0.7f)
                        // Graph-wave lane B: a previously-unused token — never confused with
                        // LINEAGE's violet or the hairline *_ANCHOR kinds it sits alongside on a
                        // busy graph.
                        ThreadEdgeKind.HOT_PATH -> colors.textDisabled.copy(alpha = 0.8f)
                    }
                    // Fixed per audit (binding constraint 6 / WCAG 1.4.1): colour was the ONLY
                    // channel distinguishing edge kinds (FORK and SPAWN were indistinguishable —
                    // same colour, same dash, same everything). Dash pattern is now the redundant
                    // channel, mirroring graph-room.html's own edgeStyleFor (the WP11 G6 bootstrap
                    // this room's own "Large view" opens already got this right).
                    //
                    // Graph-wave lane B (binding constraint 6): [ThreadGraphEdge.derivation] is now
                    // the PRIMARY dash channel — any INFERRED edge (today, only HOT_PATH — see
                    // ThreadGraphAnalytics's own contract) draws this fine dash regardless of kind,
                    // so "recorded vs derived" reads the same way at a glance as the explain-path
                    // picker and the G6 deep room's tooltip both name it in text. An EXTRACTED (or
                    // unlabelled, pre-1.2.0) edge keeps its existing per-KIND pattern below,
                    // unchanged — FORK/SPAWN/LINEAGE/*_ANCHOR still read exactly as before.
                    val pathEffect = if (edge.derivation == EdgeDerivation.INFERRED) {
                        PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
                    } else {
                        when (edge.kind) {
                            ThreadEdgeKind.REPLY, ThreadEdgeKind.FORK -> null
                            ThreadEdgeKind.SPAWN -> PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                            ThreadEdgeKind.LINEAGE -> PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                            ThreadEdgeKind.MARKER_ANCHOR, ThreadEdgeKind.DECISION_ANCHOR, ThreadEdgeKind.DELEGATION_ANCHOR ->
                                PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 3.dp.toPx()))
                            // A long dash — distinct from every pattern above (solid / 6-4 / 4-3 / 1-3).
                            ThreadEdgeKind.COMMIT_ANCHOR -> PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 2.dp.toPx()))
                            // HOT_PATH is always INFERRED in practice (ThreadGraphAnalytics's own
                            // contract, never reached via this branch) — kept exhaustive with its
                            // own fine dash anyway, honest about the hypothetical of a HOT_PATH
                            // edge some future caller minted with a non-INFERRED derivation.
                            ThreadEdgeKind.HOT_PATH -> PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
                        }
                    }
                    // A second, non-colour, non-dash channel for FORK vs SPAWN specifically (both
                    // solid otherwise): SPAWN draws fractionally thicker, same distinction the
                    // node glyphs already carry via shape (triangle vs rect).
                    val baseStroke = if (edge.kind == ThreadEdgeKind.SPAWN) 2.2.dp.toPx() else 1.5.dp.toPx()
                    // 2026-08-29 audit gap 4: a REPLY edge into a MESSAGE that captured a
                    // confidence draws thicker + more opaque as that confidence rises — absent
                    // (this turn's engine reported no entropy, or it predates the field) leaves the
                    // edge exactly as before, never a fabricated middle value.
                    val confidence = if (edge.kind == ThreadEdgeKind.REPLY) nodesById[edge.to]?.confidence else null
                    val stroke = confidence?.let { (baseStroke * (0.7f + 1.8f * it.toFloat())) } ?: baseStroke
                    val finalEdgeColor = confidence?.let { edgeColor.copy(alpha = edgeColor.alpha * (0.5f + 0.5f * it.toFloat())) } ?: edgeColor
                    drawLine(finalEdgeColor, from, to, stroke, androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = pathEffect)
                    // COMMIT_ANCHOR included (1.2.0): like REPLY/FORK/SPAWN it is a forward,
                    // causal edge (message/run node -> the commit it minted), unlike the
                    // annotation-pointing-at-a-message *_ANCHOR kinds, which stay arrow-less.
                    if (edge.kind == ThreadEdgeKind.REPLY || edge.kind == ThreadEdgeKind.FORK ||
                        edge.kind == ThreadEdgeKind.SPAWN || edge.kind == ThreadEdgeKind.COMMIT_ANCHOR
                    ) {
                        val angle = atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())
                        val aLen = 8.dp.toPx().toDouble(); val aAngle = 0.4
                        drawLine(finalEdgeColor, to, Offset((to.x - aLen * cos(angle - aAngle)).toFloat(), (to.y - aLen * sin(angle - aAngle)).toFloat()), stroke)
                        drawLine(finalEdgeColor, to, Offset((to.x - aLen * cos(angle + aAngle)).toFloat(), (to.y - aLen * sin(angle + aAngle)).toFloat()), stroke)
                    }
                }
            }

            for (node in graph.nodes) {
                val c = centerOf(node.id) ?: continue
                // Fixed per audit (desktop-class-kit.md §0 / material-language.md's a11y section):
                // raw pointerInput gave zero visual pressed-state feedback and no accessible name
                // (unlike combinedClickable, plain pointerInput never creates a merged semantics
                // node) — ThreadRail.kt (same WP batch) is meticulous about exactly this for a
                // structurally similar canvas-drawn surface; this brings the graph nodes to parity.
                val interactionSource = remember(node.id) { MutableInteractionSource() }
                // Graph-wave lane B: sized by total degree ([nodeSizePxFor]) — SIZE, never a
                // colour/hue swap (binding constraint 6) — so a heavily-connected turn visibly
                // reads as more central at a glance, on top of (never instead of) its own
                // shape/colour-by-kind glyph below.
                val nodeSizePxHere = nodeSizePxFor(node.id)
                val nodeSizeDpHere = with(density) { nodeSizePxHere.toDp() }
                Box(
                    Modifier
                        .absoluteOffset { IntOffset((c.x - nodeSizePxHere / 2).roundToInt(), (c.y - nodeSizePxHere / 2).roundToInt()) }
                        .size(nodeSizeDpHere)
                        .combinedClickable(
                            interactionSource = interactionSource,
                            indication = LocalIndication.current,
                            onClick = { onTapNode(node.id) },
                            onLongClick = { onLongPressNode(node.id) },
                        )
                        .semantics {
                            contentDescription = spoken(node)
                        },
                ) {
                    Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                        glyphFor(node.kind, colors)(this)
                        if (node.kind == ThreadNodeKind.DELEGATION) {
                            node.outcome?.let { outcomeBadge(it, colors)(this) }
                        }
                    }
                }
            }
        }
    }
}
