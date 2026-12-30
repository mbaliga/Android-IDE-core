// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.LoopEmptyStatePresenter

/** The room a loop's steps take up on the map, at [density]. */
internal fun areaOf(nodes: List<LoopNode>, density: Float): MapArea? = MapSight.area(
    nodes.map { n -> (n.xPx to n.yPx) to if (isEvent(n.kind)) EVENT_SIZE.value * density to EVENT_SIZE.value * density else STEP_WIDTH.value * density to STEP_HEIGHT.value * density },
)

/**
 * The Map tab. It opens with the whole loop in view. After that it stays where the finger leaves it, and Fit, which is only there
 * once something was moved, brings the whole loop back.
 */
@Composable
internal fun LoopMapPage(
    nodes: List<LoopNode>,
    edges: List<LoopEdge>,
    /** Counts the loops put into the editor, so that each opens whole. */
    opened: Int,
    savedLoops: Int,
    caption: String,
    modelName: (String) -> String?,
    status: Map<String, NodeStatus>,
    connectingFrom: String?,
    onStopConnecting: () -> Unit,
    onMove: (id: String, xPx: Float, yPx: Float) -> Unit,
    onTapNode: (id: String) -> Unit,
    onConnect: (from: String, to: String) -> Unit,
    /** A new step, at a place on the map. */
    onAdd: (BpmnNodeKind, Offset) -> Unit,
    onConnectFrom: (id: String) -> Unit,
    onEdit: (id: String) -> Unit,
    onDelete: (id: String) -> Unit,
    onBrowseTemplates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalHyleColors.current
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    var sight by remember { mutableStateOf<MapSight?>(null) }
    val nodesNow by rememberUpdatedState(nodes)
    fun area() = areaOf(nodesNow.toList(), density)
    fun whole() = MapSight.fit(area(), size.width.toFloat(), size.height.toFloat(), 24f * density)
    val ready = size != IntSize.Zero
    LaunchedEffect(opened, ready) { if (ready) sight = whole() }
    val changed by remember { derivedStateOf { sight?.let { !it.isAt(whole()) } == true } }
    // Where the finger was on screen, and where that is on the map.
    var addAt by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(caption, style = MaterialTheme.typography.bodySmall, color = colors.textMid, modifier = Modifier.weight(1f))
            if (changed) HylePill("Fit", { sight = whole() }, tone = HylePillTone.TEXT)
        }
        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { size = it }) {
            if (sight != null) LoopCanvas(
                nodes = nodes, edges = edges, modelName = modelName, status = status, connectingFrom = connectingFrom,
                sight = { sight ?: MapSight.PLAIN },
                onSight = { change ->
                    val now = change(sight ?: MapSight.PLAIN)
                    sight = area()?.let { now.within(it, size.width.toFloat(), size.height.toFloat(), 48f * density) } ?: now
                },
                dotColor = colors.hairline.copy(alpha = 0.35f), edgeColor = colors.textMid.copy(alpha = 0.55f), accentEdge = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                onMove = onMove, onTapNode = onTapNode, onConnect = onConnect, onLongPressNode = { menuFor = it },
                onAddAt = { screen, map -> if (connectingFrom != null) onStopConnecting() else addAt = screen to map },
            )

            // Only while there is no saved loop and nothing on the map.
            if (LoopEmptyStatePresenter.shouldShow(savedLoops, nodes.size)) LoopEmptyStateCard(onBrowseTemplates, Modifier.align(Alignment.Center).padding(24.dp))

            // Both fans open where the finger was, in this box's own space.
            addAt?.let { (screen, map) -> AddStepMenu(screen, hasStart = nodes.any { it.kind == BpmnNodeKind.START_EVENT }, onDismiss = { addAt = null }) { onAdd(it, map) } }
            menuFor?.let { id ->
                val node = nodes.firstOrNull { it.id == id }
                val at = node?.let { (sight ?: MapSight.PLAIN).toScreen(it.xPx, it.yPx) }
                StepMenu(
                    at?.let { Offset(it.first, it.second) } ?: Offset.Zero, canEdit = node != null && !isEvent(node.kind), onDismiss = { menuFor = null },
                    onConnect = { onConnectFrom(id) }, onEdit = { onEdit(id) }, onDelete = { onDelete(id) },
                )
            }
        }
    }
}
