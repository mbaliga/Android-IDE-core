package dev.fonebrew.ui.loops

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.component.HyleContextMenu
import com.asystemofcells.hyle.component.HyleContextMenuItem
import com.asystemofcells.hyle.theme.LocalHyleColors

/**
 * `LOOP_PHONE_AUTHORING_SPEC.md` §3.2 — Stage View, the primary phone editing surface
 * (`FB-RAT-PHN-002`). All layout logic here is presentational only; every decision about *what*
 * to render (structurability, rejoins, cycle detection) already happened in [StagePresenter],
 * over the already-tested [dev.fonebrew.domain.loop.authoring.StageLinearizer]. This file just
 * draws [StagePresenter.StageNarrative].
 *
 * Undo is intentionally not offered from any of these verbs — `FB-RAT-PHN-011` is **PROPOSED,
 * not yet ratified** (`LOOP_PHONE_AUTHORING_SPEC.md` §14); mounting
 * [dev.fonebrew.domain.loop.authoring.LoopDraftUndoStack] here would be building against an
 * owner gate that has not opened. Destructive verbs get an impact-preview confirm instead
 * (§3.2's own required mitigation), not undo.
 */
@Composable
fun StageView(
    narrative: StagePresenter.StageNarrative,
    modifier: Modifier = Modifier,
    onTapNode: (String) -> Unit,
    onJumpToGraph: () -> Unit,
    onAddStage: () -> Unit,
    onInsertBefore: (String) -> Unit,
    onInsertAfter: (String) -> Unit,
    onDuplicate: (String) -> Unit,
    onConnectFrom: (String) -> Unit,
    onReorder: (nodeId: String, direction: Int) -> Unit,
    onRequestDelete: (String) -> Unit,
    /** Where a step reads in its document ("Pages 3 to 5"), or null when it has none. */
    placesOf: (String) -> String? = { null },
    onOpenPlaces: (String) -> Unit = {},
) {
    val colors = LocalHyleColors.current
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        if (!narrative.hasStartEvent) {
            Text(
                "Nothing here yet. Add a step to begin.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        for (item in narrative.items) {
            when (item) {
                is StagePresenter.StageNarrativeItem.Card -> StageCardItem(
                    row = item.row,
                    places = placesOf(item.row.nodeId),
                    onOpenPlaces = { onOpenPlaces(item.row.nodeId) },
                    onTap = { onTapNode(item.row.nodeId) },
                    onInsertBefore = { onInsertBefore(item.row.nodeId) },
                    onInsertAfter = { onInsertAfter(item.row.nodeId) },
                    onDuplicate = { onDuplicate(item.row.nodeId) },
                    onConnectFrom = { onConnectFrom(item.row.nodeId) },
                    onReorderUp = { onReorder(item.row.nodeId, -1) },
                    onReorderDown = { onReorder(item.row.nodeId, 1) },
                    onRequestDelete = { onRequestDelete(item.row.nodeId) },
                )
                is StagePresenter.StageNarrativeItem.Unstructured -> UnstructuredRegionCard(item.row, onJumpToGraph)
            }
        }
        if (narrative.disconnectedNodeIds.isNotEmpty()) {
            Text(
                if (narrative.disconnectedNodeIds.size == 1) "One step isn't connected to the rest. Open Map to join it up." else "${narrative.disconnectedNodeIds.size} steps aren't connected to the rest. Open Map to join them up.",
                style = MaterialTheme.typography.labelSmall,
                color = colors.violet, // never red (colorblind rule) — a warning, not an error state
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
        HylePill("Add a step", onClick = onAddStage, secondary = true, glyph = HyleGlyph.ADD, modifier = Modifier.padding(top = 8.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StageCardItem(
    row: StagePresenter.StageCardRow,
    places: String?,
    onOpenPlaces: () -> Unit,
    onTap: () -> Unit,
    onInsertBefore: () -> Unit,
    onInsertAfter: () -> Unit,
    onDuplicate: () -> Unit,
    onConnectFrom: () -> Unit,
    onReorderUp: () -> Unit,
    onReorderDown: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val colors = LocalHyleColors.current
    var showActions by remember { mutableStateOf(false) }
    val kindLabel = when (row.kind) {
        StagePresenter.StageKind.START -> "Start"
        StagePresenter.StageKind.END -> "Finish"
        StagePresenter.StageKind.GATEWAY -> "Choice"
        StagePresenter.StageKind.TASK -> "Step"
    }
    HylePanel(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), onClick = onTap) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.title, style = MaterialTheme.typography.titleMedium, color = colors.textHigh)
                    if (row.hasBoundedCycle) {
                        Text(" ↺ repeats", style = MaterialTheme.typography.labelSmall, color = colors.cyan, modifier = Modifier.padding(start = 4.dp))
                    }
                }
                Text(kindLabel + (row.modelChip?.let { "  ·  $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (places != null) {
                    Text(
                        places, style = MaterialTheme.typography.bodyMedium, color = colors.violet,
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                        modifier = Modifier.clickable(onClickLabel = "Read these places", onClick = onOpenPlaces).padding(vertical = 8.dp),
                    )
                }
            }
            Box {
                HyleGlyphButton(HyleGlyph.MORE, "More for ${row.title}", { showActions = true })
                HyleContextMenu(
                    expanded = showActions,
                    onDismissRequest = { showActions = false },
                    items = listOf(
                        HyleContextMenuItem(id = "insert_before", label = "Add a step before"),
                        HyleContextMenuItem(id = "insert_after", label = "Add a step after"),
                        HyleContextMenuItem(id = "duplicate", label = "Duplicate"),
                        HyleContextMenuItem(id = "connect", label = "Connect from here"),
                        HyleContextMenuItem(id = "move_up", label = "Move earlier"),
                        HyleContextMenuItem(id = "move_down", label = "Move later"),
                        HyleContextMenuItem(id = "delete", label = "Delete…", destructive = true),
                    ),
                    onItemClick = { id ->
                        showActions = false
                        when (id) {
                            "insert_before" -> onInsertBefore()
                            "insert_after" -> onInsertAfter()
                            "duplicate" -> onDuplicate()
                            "connect" -> onConnectFrom()
                            "move_up" -> onReorderUp()
                            "move_down" -> onReorderDown()
                            "delete" -> onRequestDelete()
                        }
                    },
                )
            }
        }
        if (row.gatewayBranches.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                for (b in row.gatewayBranches) {
                    Text(
                        (if (b.isRepeat) "↺ " else "") + "${b.label} → ${b.targetTitle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (b.isRepeat) colors.cyan else MaterialTheme.colorScheme.primary,
                    )
                }
            }
            row.rejoinsAtTitle?.let {
                Text("rejoins at “$it”", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** §3.2 point 3: the explicit, non-flattened unstructured-region card, with the jump-to-Graph
 *  affordance point 3 also requires. */
@Composable
private fun UnstructuredRegionCard(row: StagePresenter.UnstructuredRegionRow, onJumpToGraph: () -> Unit) {
    val colors = LocalHyleColors.current
    HylePanel(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("⚠", color = colors.violet, modifier = Modifier.padding(end = 6.dp)) // glyph first, colorblind rule
            Text("Unstructured region — “${row.gatewayTitle}”", style = MaterialTheme.typography.titleSmall, color = colors.violet)
        }
        Text(
            "This branch structure can't be shown as simple nested steps (a branch crosses into a sibling branch). Every node is listed below — nothing is hidden or flattened.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(row.inboundDescription, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
        for (title in row.nodeTitlesInRegion) {
            Text("• $title", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
        }
        Text(row.outboundDescription, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
        TextButton(onClick = onJumpToGraph, modifier = Modifier.padding(top = 4.dp)) { Text("Open in Map") }
    }
}

/** Delete-with-impact-preview confirm (§3.2's required delete mitigation). Owns none of the
 *  draft's own state — [onConfirm] is the caller's real `deleteNode`. */
@Composable
fun StageDeleteImpactDialog(
    impact: StagePresenter.DeleteImpactPreview,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete “${impact.nodeTitle}”?") },
        text = {
            Column {
                if (impact.removedEdgeDescriptions.isNotEmpty()) {
                    Text("Connections removed:", style = MaterialTheme.typography.labelMedium)
                    for (d in impact.removedEdgeDescriptions) Text("• $d", style = MaterialTheme.typography.bodySmall)
                }
                if (impact.orphanedNodeTitles.isNotEmpty()) {
                    Text("No longer reachable from Start:", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                    for (t in impact.orphanedNodeTitles) Text("• $t", style = MaterialTheme.typography.bodySmall)
                }
                if (impact.removedEdgeDescriptions.isEmpty() && impact.orphanedNodeTitles.isEmpty()) {
                    Text("Nothing connects to this step yet.", style = MaterialTheme.typography.bodySmall)
                }
                Text("This can't be undone.", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { HylePill("Delete", onClick = onConfirm) },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
