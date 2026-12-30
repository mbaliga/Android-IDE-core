// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.asystemofcells.hyle.component.HyleContextMenu
import com.asystemofcells.hyle.component.HyleContextMenuItem
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection

/**
 * The Steps tab: every step in the order it is taken, down one line. What to show, and where the order
 * breaks, is worked out in [StagePresenter]; this only draws it.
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
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp)) {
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
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMid,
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
        StagePresenter.StageKind.FORK -> LoopWords.ALL_OF_THESE
        StagePresenter.StageKind.JOIN -> "Where they meet"
        StagePresenter.StageKind.TASK -> "Step"
    }
    val deciding = row.kind == StagePresenter.StageKind.GATEWAY
    val between = deciding || row.kind == StagePresenter.StageKind.FORK || row.kind == StagePresenter.StageKind.JOIN
    // Only what the name doesn't already say: a step called "Start" needs no "Start" under it.
    val facts = listOfNotNull(
        kindLabel.takeIf { deciding || (row.kind != StagePresenter.StageKind.TASK && !it.equals(row.title, ignoreCase = true)) },
        row.modelChip,
        "Repeats until it does".takeIf { row.hasBoundedCycle },
    ).joinToString(" · ")
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClickLabel = "Change this step", onClick = onTap)) {
        // One line runs through every step, in order; a choice or a fork is an open ring on it.
        Canvas(Modifier.width(24.dp).fillMaxHeight()) {
            val x = 6.dp.toPx()
            val y = 26.dp.toPx()
            val top = if (row.kind == StagePresenter.StageKind.START) y else 0f
            val bottom = if (row.kind == StagePresenter.StageKind.END) y else size.height
            drawLine(colors.hairline, Offset(x, top), Offset(x, bottom), strokeWidth = 1.5.dp.toPx())
            drawCircle(colors.ink, radius = 8.dp.toPx(), center = Offset(x, y))
            if (between) drawCircle(colors.violet, radius = 4.5.dp.toPx(), center = Offset(x, y), style = Stroke(2.dp.toPx()))
            else drawCircle(if (row.kind == StagePresenter.StageKind.TASK) colors.violet else colors.textMid, radius = 4.5.dp.toPx(), center = Offset(x, y))
        }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.title, style = MaterialTheme.typography.titleMedium, color = colors.textHigh)
                if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.bodySmall, color = colors.textMid)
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
                        HyleContextMenuItem(id = "delete", label = "Delete", destructive = true),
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
        if (row.gatewayBranches.isNotEmpty() && row.kind != StagePresenter.StageKind.JOIN) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
                for (b in row.gatewayBranches) {
                    Text(
                        (if (deciding) "${LoopWords.wayName(b.label)}: " else "") + if (!b.isRepeat) b.targetTitle else if (deciding) "back to ${b.targetTitle}" else "Back to ${b.targetTitle}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMid,
                    )
                }
            }
            row.rejoinsAtTitle?.let {
                Text("Then on to $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
        }
    }
}

/** Branches that cross can't be put in one order, so they are listed together and Map shows how they join. */
@Composable
private fun UnstructuredRegionCard(row: StagePresenter.UnstructuredRegionRow, onJumpToGraph: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp)) {
        SettingsSection(
            "Ways that cross, from ${row.gatewayTitle}",
            info = "One way joins another partway, so these steps have no single order. All of them are listed here, and Map shows how they connect.",
        ) {
            SettingsNote("${row.inboundDescription} ${row.outboundDescription}")
            row.nodeTitlesInRegion.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh, modifier = Modifier.padding(vertical = 4.dp)) }
            HylePill("Open the Map", onJumpToGraph, secondary = true)
        }
    }
}
