// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.authoring.TouchConnectionGrammar
import dev.fonebrew.domain.loop.authoring.WireDragGesture
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.ToolNodes
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import com.asystemofcells.hyle.cells.HyleRadialMenu
import com.asystemofcells.hyle.cells.HyleRadialMenuItem

internal enum class NodeStatus { IDLE, ACTIVE, DONE }

/** On an empty map: what to do first. */
@Composable
internal fun LoopEmptyStateCard(onBrowseTemplates: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalHyleColors.current
    Column(modifier.widthIn(max = 300.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Nothing here yet", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center)
        Text("Hold anywhere to add the first step.", style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center)
        HylePill("Start from a template", onBrowseTemplates)
    }
}

/** Holding an empty place on the map: what to put there. */
@Composable
internal fun AddStepMenu(at: Offset, hasStart: Boolean, onDismiss: () -> Unit, onAdd: (BpmnNodeKind) -> Unit) = HyleRadialMenu(
    visible = true, anchor = at, onDismiss = onDismiss, modifier = Modifier.fillMaxSize(),
    items = buildList {
        add(HyleRadialMenuItem(label = "Step", glyph = DrawScope::drawStep, onClick = { onAdd(BpmnNodeKind.TASK) }))
        add(HyleRadialMenuItem(label = "Tool", glyph = DrawScope::drawTool, onClick = { onAdd(BpmnNodeKind.SERVICE_TASK) }))
        add(HyleRadialMenuItem(label = "Choice", glyph = DrawScope::drawChoice, onClick = { onAdd(BpmnNodeKind.EXCLUSIVE_GATEWAY) }))
        add(HyleRadialMenuItem(label = "End", glyph = DrawScope::drawEnd, onClick = { onAdd(BpmnNodeKind.END_EVENT) }))
        // A loop has one start, so this is only offered when it is gone.
        if (!hasStart) add(HyleRadialMenuItem(label = "Start", glyph = DrawScope::drawStart, onClick = { onAdd(BpmnNodeKind.START_EVENT) }))
    },
)

/** Holding a step on the map. */
@Composable
internal fun StepMenu(at: Offset, canEdit: Boolean, onDismiss: () -> Unit, onConnect: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) = HyleRadialMenu(
    visible = true, anchor = at, onDismiss = onDismiss, modifier = Modifier.fillMaxSize(),
    items = buildList {
        add(HyleRadialMenuItem(label = "Connect", glyph = DrawScope::drawConnect, onClick = onConnect))
        if (canEdit) add(HyleRadialMenuItem(label = "Change", glyph = DrawScope::drawChange, onClick = onEdit))
        add(HyleRadialMenuItem(label = "Delete", destructive = true, glyph = DrawScope::drawDelete, onClick = onDelete))
    },
)

private fun DrawScope.drawStep(tint: Color) = drawRoundRect(
    tint, topLeft = Offset(size.width * 0.2f, size.height * 0.3f), size = Size(size.width * 0.6f, size.height * 0.4f), cornerRadius = CornerRadius(size.width * 0.08f),
)

private fun DrawScope.drawTool(tint: Color) {
    drawCircle(tint, radius = size.width * 0.3f, style = Stroke(width = size.width * 0.09f))
    drawLine(tint, Offset(size.width * 0.5f, size.height * 0.2f), Offset(size.width * 0.5f, size.height * 0.8f), strokeWidth = size.width * 0.07f)
}

private fun DrawScope.drawChoice(tint: Color) = drawPath(
    Path().apply {
        moveTo(size.width * 0.5f, size.height * 0.1f)
        lineTo(size.width * 0.9f, size.height * 0.5f)
        lineTo(size.width * 0.5f, size.height * 0.9f)
        lineTo(size.width * 0.1f, size.height * 0.5f)
        close()
    },
    tint, style = Stroke(width = size.width * 0.09f),
)

private fun DrawScope.drawEnd(tint: Color) = drawCircle(tint, radius = size.width * 0.32f, style = Stroke(width = size.width * 0.1f))

private fun DrawScope.drawStart(tint: Color) = drawCircle(tint, radius = size.width * 0.32f)

private fun DrawScope.drawConnect(tint: Color) {
    drawLine(tint, Offset(size.width * 0.15f, size.height * 0.5f), Offset(size.width * 0.75f, size.height * 0.5f), strokeWidth = size.width * 0.09f)
    drawPath(
        Path().apply {
            moveTo(size.width * 0.55f, size.height * 0.3f)
            lineTo(size.width * 0.85f, size.height * 0.5f)
            lineTo(size.width * 0.55f, size.height * 0.7f)
        },
        tint, style = Stroke(width = size.width * 0.09f),
    )
}

private fun DrawScope.drawChange(tint: Color) =
    drawLine(tint, Offset(size.width * 0.25f, size.height * 0.75f), Offset(size.width * 0.75f, size.height * 0.25f), strokeWidth = size.width * 0.1f)

private fun DrawScope.drawDelete(tint: Color) {
    drawLine(tint, Offset(size.width * 0.28f, size.height * 0.28f), Offset(size.width * 0.72f, size.height * 0.72f), strokeWidth = size.width * 0.1f)
    drawLine(tint, Offset(size.width * 0.72f, size.height * 0.28f), Offset(size.width * 0.28f, size.height * 0.72f), strokeWidth = size.width * 0.1f)
}

@Composable
internal fun LoopCanvas(
    nodes: List<LoopNode>,
    edges: List<LoopEdge>,
    /** What a model is called, by its id. */
    modelName: (String) -> String?,
    status: Map<String, NodeStatus>,
    connectingFrom: String?,
    /** Which part of the map shows. Read while drawing, so moving the map draws it again without building it again. */
    sight: () -> MapSight,
    onSight: ((MapSight) -> MapSight) -> Unit,
    dotColor: Color,
    edgeColor: Color,
    accentEdge: Color,
    onMove: (id: String, xPx: Float, yPx: Float) -> Unit,
    onTapNode: (id: String) -> Unit,
    // Drag-a-wire's completion callback -- reuses LoopRoom's connectNodes, the exact function
    // onTapNode's own connect branch calls, so there is one edge-creation path behind both
    // gestures (see WireDragGesture).
    onConnect: (from: String, to: String) -> Unit,
    onLongPressNode: (id: String) -> Unit,
    /** An empty place was held: where on screen, and where that is on the map. */
    onAddAt: (screen: Offset, map: Offset) -> Unit,
) {
    val bgColor = MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val nodeWidthDp = STEP_WIDTH
    val hwPx = with(density) { nodeWidthDp.toPx() } / 2f
    val hhPx = with(density) { STEP_HEIGHT.toPx() } / 2f
    val startRPx = with(density) { EVENT_SIZE.toPx() } / 2f
    // Drag-a-wire's port hotspot radius: how close a drag's touch-down must land to a node's
    // right-edge center (WireDragGesture.isPortStart) to start a wire instead of moving the
    // node. Bigger than the arrow glyph itself so the port is findable without a visible target.
    val portHitRadiusPx = with(density) { 22.dp.toPx() }
    fun cx(n: LoopNode) = n.xPx + if (isEvent(n.kind)) startRPx else hwPx
    fun cy(n: LoopNode) = n.yPx + if (isEvent(n.kind)) startRPx else hhPx
    // Drag-a-wire's live state: which node it started from, and the pointer's current position
    // in the same canvas-pixel coordinate space as cx()/cy() -- null whenever no wire is being
    // dragged. Lives here (not per-node) because the preview line overlay below, drawn once for
    // the whole canvas, needs it regardless of which node's pointerInput is updating it.
    // A gesture outlives many redraws, so what it reads is asked for when it happens.
    val nodesNow by rememberUpdatedState(nodes)
    val connectingNow by rememberUpdatedState(connectingFrom)
    val addAt by rememberUpdatedState(onAddAt)
    val tapNode by rememberUpdatedState(onTapNode)
    val holdNode by rememberUpdatedState(onLongPressNode)
    val moveTo by rememberUpdatedState(onMove)
    val connect by rememberUpdatedState(onConnect)
    var wireDrag by remember { mutableStateOf<Pair<String, Offset>?>(null) }
    val sightNow by rememberUpdatedState(sight)
    val changeSight by rememberUpdatedState(onSight)
    fun onMap(at: Offset) = sightNow().toMap(at.x, at.y).let { Offset(it.first, it.second) }
    // A step sits in the map's own measure, so how far a finger must go before it counts as a drag is put into that measure too.
    val usual = LocalViewConfiguration.current
    val scaled = remember(usual) { object : ViewConfiguration by usual { override val touchSlop: Float get() = usual.touchSlop / sightNow().zoom } }

    Box(
        Modifier.fillMaxSize().clipToBounds().background(bgColor)
            // Long-press empty canvas → add a node there; tap empty cancels a pending connect.
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { addAt(it, onMap(it)) }, onTap = { if (connectingNow != null) addAt(it, onMap(it)) })
            }
            .movesTheMap { change -> changeSight(change) },
    ) {
        CompositionLocalProvider(LocalViewConfiguration provides scaled) {
        Box(Modifier.fillMaxSize().graphicsLayer { val s = sight(); scaleX = s.zoom; scaleY = s.zoom; translationX = s.x; translationY = s.y; transformOrigin = TransformOrigin(0f, 0f) }) {
        Canvas(Modifier.fillMaxSize()) {
            val s = sight()
            // Small, the dots would run together, so every other one goes.
            val step = 24.dp.toPx() * (if (s.zoom < 0.6f) 2 else 1); val baseR = 1.5.dp.toPx(); val bloom = 150.dp.toPx()
            val centers = nodes.map { Offset(cx(it), cy(it)) }
            // Only near the steps, and only where the screen is.
            val (left, top) = s.toMap(0f, 0f); val (right, bottom) = s.toMap(size.width, size.height)
            val cols = dots(centers.map { it.x }, bloom, left, right, step); val rows = dots(centers.map { it.y }, bloom, top, bottom, step)
            for (c in cols) for (r2 in rows) {
                val p = Offset(c * step, r2 * step)
                val nearest = centers.minOfOrNull { hypot(p.x - it.x, p.y - it.y) } ?: continue
                val t = (1f - nearest / bloom).coerceIn(0f, 1f)
                if (t <= 0.02f) continue
                val e = t * t
                drawCircle(dotColor.copy(alpha = dotColor.alpha * (0.15f + 0.85f * e)), baseR * (0.7f + 0.7f * e), p)
            }
        }

        Canvas(Modifier.fillMaxSize()) {
            for (edge in edges) {
                val from = nodes.find { it.id == edge.from } ?: continue
                val to = nodes.find { it.id == edge.to } ?: continue
                val sx = cx(from); val sy = cy(from); val tx = cx(to); val ty = cy(to)
                val color = if (edge.accent) accentEdge else edgeColor
                val stroke = 1.5.dp.toPx()
                drawLine(color, Offset(sx, sy), Offset(tx, ty), stroke, StrokeCap.Round)
                val angle = atan2((ty - sy).toDouble(), (tx - sx).toDouble())
                val aLen = 9.dp.toPx().toDouble(); val aAngle = 0.4
                drawLine(color, Offset(tx, ty), Offset((tx - aLen * cos(angle - aAngle)).toFloat(), (ty - aLen * sin(angle - aAngle)).toFloat()), stroke, StrokeCap.Round)
                drawLine(color, Offset(tx, ty), Offset((tx - aLen * cos(angle + aAngle)).toFloat(), (ty - aLen * sin(angle + aAngle)).toFloat()), stroke, StrokeCap.Round)
            }
        }

        // Edge labels (approve/refine/…) as overlays at the segment midpoint.
        for (edge in edges) {
            val label = LoopWords.wayName(edge.label ?: continue)
            val from = nodes.find { it.id == edge.from } ?: continue
            // A fork takes all of its ways, so none of them says when.
            if (from.kind == BpmnNodeKind.PARALLEL_GATEWAY) continue
            val to = nodes.find { it.id == edge.to } ?: continue
            val mx = (cx(from) + cx(to)) / 2f; val my = (cy(from) + cy(to)) / 2f
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = accentEdge,
                modifier = Modifier.absoluteOffset { IntOffset(mx.roundToInt(), my.roundToInt()) }
                    .background(bgColor).padding(horizontal = 3.dp),
            )
        }

        for (node in nodes) {
            key(node.id) {
                val here by rememberUpdatedState(node)
                var dxPx by remember(node.id) { mutableFloatStateOf(0f) }
                var dyPx by remember(node.id) { mutableFloatStateOf(0f) }
                // Set the moment a drag's touch-down lands on this node's port (isPortStart);
                // decides, for the rest of THIS gesture, whether onDrag/onDragEnd move the node
                // (existing behaviour, untouched when false) or drag a wire (new, when true).
                var portDragActive by remember(node.id) { mutableStateOf(false) }
                var connectionDraft by remember(node.id) { mutableStateOf<TouchConnectionGrammar.ConnectionDraft?>(null) }
                Box(
                    Modifier
                        .absoluteOffset { IntOffset((node.xPx + dxPx).roundToInt(), (node.yPx + dyPx).roundToInt()) }
                        .pointerInput(node.id) {
                            detectTapGestures(onTap = { tapNode(node.id) }, onLongPress = { holdNode(node.id) })
                        }
                        .pointerInput(node.id) {
                            // Same box's own rendered size, per kind -- matches the cx()/cy()
                            // approximation above so the port hotspot lines up with where the
                            // preview line and edges actually anchor.
                            val boxWPx = if (isEvent(node.kind)) startRPx * 2f else hwPx * 2f
                            val boxHPx = if (isEvent(node.kind)) startRPx * 2f else hhPx * 2f
                            detectDragGestures(
                                onDragStart = { local ->
                                    portDragActive = WireDragGesture.isPortStart(local.x, local.y, boxWPx, boxHPx, sightNow().reach(portHitRadiusPx, boxWPx * 0.3f))
                                    if (portDragActive) {
                                        connectionDraft = WireDragGesture.begin(node.id)
                                        wireDrag = node.id to Offset(here.xPx + local.x, here.yPx + local.y)
                                    }
                                },
                                onDragCancel = {
                                    wireDrag = null; connectionDraft = null; portDragActive = false
                                    dxPx = 0f; dyPx = 0f
                                },
                                onDragEnd = {
                                    if (portDragActive) {
                                        val pointer = wireDrag?.second
                                        val targetId = pointer?.let { p ->
                                            WireDragGesture.hitTest(
                                                p.x, p.y,
                                                nodesNow.filter { it.id != node.id }.map {
                                                    WireDragGesture.NodeHitTarget(it.id, cx(it), cy(it), if (isEvent(it.kind)) startRPx else hwPx)
                                                },
                                            )
                                        }
                                        // release on empty (targetId null) or back on the source
                                        // itself both come back Cancelled -- see WireDragGesture.
                                        val outcome = connectionDraft?.let { WireDragGesture.release(it, targetId) }
                                        if (outcome is WireDragGesture.Outcome.Connect) connect(outcome.from, outcome.to)
                                        wireDrag = null; connectionDraft = null
                                    } else {
                                        moveTo(node.id, here.xPx + dxPx, here.yPx + dyPx)
                                    }
                                    dxPx = 0f; dyPx = 0f; portDragActive = false
                                },
                                onDrag = { _, d ->
                                    if (portDragActive) wireDrag = wireDrag?.let { (id, p) -> id to (p + d) }
                                    else { dxPx += d.x; dyPx += d.y }
                                },
                            )
                        },
                ) {
                    val st = if (node.id == connectingFrom) NodeStatus.ACTIVE else status[node.id] ?: NodeStatus.IDLE
                    when (node.kind) {
                        BpmnNodeKind.START_EVENT -> EventCircle(MaterialTheme.colorScheme.primary, "▶", st)
                        BpmnNodeKind.END_EVENT -> EventCircle(MaterialTheme.colorScheme.outline, "■", st)
                        BpmnNodeKind.EXCLUSIVE_GATEWAY, BpmnNodeKind.PARALLEL_GATEWAY, BpmnNodeKind.INCLUSIVE_GATEWAY ->
                            GatewayDiamond(node.label.ifBlank { if (node.kind == BpmnNodeKind.PARALLEL_GATEWAY) LoopWords.ALL_OF_THESE else "Choice" }, st)
                        else -> TaskCard(node, modelName, nodeWidthDp, st)
                    }
                    // Port affordance: a small filled dot at the right-edge center, roughly
                    // where isPortStart's hotspot is centered -- makes "drag from here to wire
                    // it up" discoverable rather than an invisible hitbox (gesture parity's
                    // additive-sugar rule still needs the sugar to be findable).
                    Box(
                        Modifier.align(Alignment.CenterEnd).size(10.dp)
                            .background(edgeColor, CircleShape),
                    )
                }
            }
        }

        // Live wire-drag preview (LOOP_PHONE_AUTHORING_SPEC.md §7, FB-RAT-PHN-003): dashed, with
        // its own arrowhead, plus a floating label naming the hover target (or "release to
        // cancel") -- shape and text carry the "not committed yet" distinction, never a color
        // hue alone (CORE_PHASES.md §1.4).
        wireDrag?.let { (fromId, pointer) ->
            val from = nodes.find { it.id == fromId }
            if (from != null) {
                val hoverId = WireDragGesture.hitTest(
                    pointer.x, pointer.y,
                    nodes.filter { it.id != fromId }.map {
                        WireDragGesture.NodeHitTarget(it.id, cx(it), cy(it), if (isEvent(it.kind)) startRPx else hwPx)
                    },
                )
                val previewColor = if (hoverId != null) accentEdge else edgeColor
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 2.dp.toPx()
                    val fx = cx(from); val fy = cy(from)
                    drawLine(
                        previewColor, Offset(fx, fy), pointer, stroke, StrokeCap.Round,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
                    )
                    val angle = atan2((pointer.y - fy).toDouble(), (pointer.x - fx).toDouble())
                    val aLen = 10.dp.toPx().toDouble(); val aAngle = 0.4
                    drawLine(previewColor, pointer, Offset((pointer.x - aLen * cos(angle - aAngle)).toFloat(), (pointer.y - aLen * sin(angle - aAngle)).toFloat()), stroke, StrokeCap.Round)
                    drawLine(previewColor, pointer, Offset((pointer.x - aLen * cos(angle + aAngle)).toFloat(), (pointer.y - aLen * sin(angle + aAngle)).toFloat()), stroke, StrokeCap.Round)
                }
                Text(
                    hoverId?.let { id -> "Connect to ${nodes.find { it.id == id }?.label}" } ?: "Let go to cancel",
                    style = MaterialTheme.typography.labelSmall,
                    color = previewColor,
                    modifier = Modifier.absoluteOffset { IntOffset(pointer.x.roundToInt(), (pointer.y - 28f).roundToInt()) }
                        .background(bgColor).padding(horizontal = 3.dp),
                )
            }
        }
        }
        }
    }
}

internal val STEP_WIDTH = 148.dp
internal val STEP_HEIGHT = 62.dp
internal val EVENT_SIZE = 48.dp

/** Which rows of dots there are to draw: those on screen that a step is near. */
private fun dots(steps: List<Float>, near: Float, from: Float, to: Float, apart: Float): IntRange {
    if (steps.isEmpty()) return IntRange.EMPTY
    return ceil(maxOf(from, steps.min() - near) / apart).toInt()..floor(minOf(to, steps.max() + near) / apart).toInt()
}

/**
 * One finger on an empty place moves the map, and two fingers anywhere make it larger or smaller. A finger that began on a step is
 * the step's own. No room can be pulled in from the edges while Loops is open, so every drag here may be used up;
 * the phone's own Back swipe never gets this far.
 */
private fun Modifier.movesTheMap(change: ((MapSight) -> MapSight) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false)
        // The steps are asked first, so by now one of them has taken the finger that landed on it.
        val onStep = first.isConsumed
        var two = false
        var moving = false
        var gone = Offset.Zero
        while (true) {
            // Two fingers are looked at before the steps see them, or the first would drag a step along.
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.changes.none { it.pressed }) break
            if (e.changes.count { it.pressed } > 1) two = true
            if (two) {
                val by = e.calculateZoom(); val pan = e.calculatePan(); val at = e.calculateCentroid()
                if (at.isSpecified) change { it.moved(pan.x, pan.y).zoomed(by, at.x, at.y) }
                e.changes.forEach { it.consume() }
                continue
            }
            awaitPointerEvent(PointerEventPass.Main)
            val c = e.changes.firstOrNull { it.id == first.id } ?: continue
            if (onStep || c.isConsumed) continue
            val d = c.positionChange()
            gone += d
            if (!moving) moving = gone.getDistance() > viewConfiguration.touchSlop
            if (moving) { change { it.moved(d.x, d.y) }; c.consume() }
        }
    }
}

@Composable
private fun EventCircle(color: Color, icon: String, status: NodeStatus) {
    val ring = statusColor(status)
    Box(
        Modifier.size(EVENT_SIZE).background(color, CircleShape)
            .then(if (ring != null) Modifier.border(2.dp, ring, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Text(icon, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall) }
}

@Composable
private fun GatewayDiamond(label: String, status: NodeStatus) {
    val ring = statusColor(status)
    val colors = LocalHyleColors.current
    Box(
        Modifier.size(64.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
            .border(if (ring != null) 2.dp else 1.dp, ring ?: colors.hairline, RoundedCornerShape(10.dp))
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 2)
    }
}

@Composable
private fun TaskCard(node: LoopNode, modelName: (String) -> String?, widthDp: androidx.compose.ui.unit.Dp, status: NodeStatus) {
    val colors = LocalHyleColors.current
    val ring = statusColor(status)
    // ACTIVE == this node is the current connect-from selection → HyleCard's own `selected` look.
    // DONE gets its own success-green completion ring, layered on since HyleCard's selected is violet-only.
    Box(
        Modifier.width(widthDp).then(
            if (status == NodeStatus.DONE) {
                Modifier.border(2.dp, colors.success, RoundedCornerShape(10.dp))
            } else {
                Modifier
            },
        ),
    ) {
        HylePanel(selected = status == NodeStatus.ACTIVE) {
            Text(node.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            val tool = if (node.isTool) LoopTools.describeOnly.find(node.provenanceExt[ToolNodes.EXT_TOOL].orEmpty()) else null
            val sub = if (node.isTool) {
                // Glyph + label, never colour: ⇄ network (distinct from a cloud model's ☁ watched-object mark), ▤ local.
                tool?.let { "${it.sideEffect.glyph} ${it.label}" } ?: "Not in this version"
            } else node.modelId?.let(modelName) ?: ANY_MODEL
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            val foot = when (status) {
                NodeStatus.ACTIVE -> "● Running"
                NodeStatus.DONE -> "✓ Done"
                NodeStatus.IDLE -> "Tap to change"
            }
            Text(foot, style = MaterialTheme.typography.labelSmall, color = (ring ?: MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = if (status == NodeStatus.IDLE) 0.5f else 1f))
        }
    }
}

@Composable
private fun statusColor(status: NodeStatus): Color? {
    val colors = LocalHyleColors.current
    return when (status) {
        NodeStatus.ACTIVE -> MaterialTheme.colorScheme.primary
        NodeStatus.DONE -> colors.success
        NodeStatus.IDLE -> null
    }
}
