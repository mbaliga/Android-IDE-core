package dev.fonebrew.ui.spatial

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.theme.LocalHyleColors

/** One room on the map: where it leads, its name, and how to reach it by hand. */
data class MapRoom(val target: SpatialTarget, val name: String, val gesture: String)

/** The map's rooms. Pure data, so the words, the order and the completeness are testable. */
object RoomMapModel {
    val CHAT = MapRoom(SpatialTarget.HOME, "Chat", "Back brings you here")
    val CONVERSATIONS = MapRoom(SpatialTarget.CHATS, "Chats", "Swipe in from the left")
    val SETTINGS = MapRoom(SpatialTarget.SETTINGS, "Settings", "Swipe in from the right")
    val PROJECT = MapRoom(SpatialTarget.PROJECT, "Project", "Swipe down from the top")
    val DEVELOP = MapRoom(SpatialTarget.DEVELOP, "Develop", "Swipe up from the bottom")
    val TREE = MapRoom(SpatialTarget.TREE, "Tree", "Pinch in")
    val LOOPS = MapRoom(SpatialTarget.LOOPS, "Loops", "Pinch out")

    /** The top room is a to-do list until project boards are installed, and is called what it is. */
    fun nameOf(room: MapRoom, projectBoards: Boolean): String = if (room == PROJECT && !projectBoards) "To-do" else room.name

    /** Reading order for a screen reader: centre first, then around, then the two depths. */
    val all: List<MapRoom> = listOf(CHAT, CONVERSATIONS, SETTINGS, PROJECT, DEVELOP, TREE, LOOPS)
}

/** Slightly uneven, like cells pressed against each other; each room keeps its own shape. */
private val centreCell: Shape = RoundedCornerShape(46, 54, 48, 52)
private val leftCell: Shape = RoundedCornerShape(52, 40, 44, 54)
private val rightCell: Shape = RoundedCornerShape(42, 54, 52, 44)
private val topCell: Shape = RoundedCornerShape(54, 48, 40, 44)
private val bottomCell: Shape = RoundedCornerShape(42, 44, 52, 50)

/**
 * The map: every room one tap away, laid out where the gestures find it. Chat is the nucleus; the
 * four rooms touch it on the side they slide in from; Tree sits above (step back) and Loops below
 * (step in). It teaches the gestures by naming them, and replaces them for anyone who can't or
 * doesn't want to make them.
 */
@Composable
fun RoomMap(
    current: SpatialTarget,
    onOpen: (SpatialTarget) -> Unit,
    onSearch: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** First visit: says what the gestures are under each name. */
    showGestures: Boolean = false,
) {
    val c = LocalHyleColors.current
    Box(
        modifier.fillMaxSize()
            .background(c.ink)
            .semantics { paneTitle = "Map of rooms" }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    ) {
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(bottom = 76.dp).verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center,
        ) {
            val gap = 6.dp
            val side = min((maxWidth - 32.dp - gap * 2) / 3, 128.dp)
            Column(
                Modifier.fillMaxWidth().padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                DepthWord(RoomMapModel.TREE, current, showGestures, onOpen)
                Spacer(Modifier.height(18.dp))
                Cell(RoomMapModel.PROJECT, current, topCell, side, side * 0.86f, showGestures, onOpen)
                Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                    Cell(RoomMapModel.CONVERSATIONS, current, leftCell, side * 0.94f, side, showGestures, onOpen)
                    Cell(RoomMapModel.CHAT, current, centreCell, side * 1.08f, side * 1.08f, false, onOpen)
                    Cell(RoomMapModel.SETTINGS, current, rightCell, side * 0.94f, side, showGestures, onOpen)
                }
                Cell(RoomMapModel.DEVELOP, current, bottomCell, side, side * 0.86f, showGestures, onOpen)
                Spacer(Modifier.height(18.dp))
                DepthWord(RoomMapModel.LOOPS, current, showGestures, onOpen)
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            HyleGlyphButton(HyleGlyph.SEARCH, "Search everything", onSearch)
            HyleGlyphButton(HyleGlyph.CLOSE, "Close the map", onDismiss)
        }
    }
}

private fun Modifier.mapRoom(room: MapRoom, here: Boolean, onOpen: (SpatialTarget) -> Unit): Modifier =
    clickable(role = Role.Button, onClickLabel = "Open") { onOpen(room.target) }
        .semantics {
            selected = here
            if (here) stateDescription = "You are here"
        }

@Composable
private fun Cell(
    room: MapRoom,
    current: SpatialTarget,
    shape: Shape,
    width: Dp,
    height: Dp,
    showGesture: Boolean,
    onOpen: (SpatialTarget) -> Unit,
) {
    val c = LocalHyleColors.current
    val here = room.target == current
    Column(
        Modifier.size(width, height).clip(shape)
            .background(if (here) c.textHigh else c.raised)
            .mapRoom(room, here, onOpen)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            RoomMapModel.nameOf(room, ProjectRoomSlot.content != null),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (here) FontWeight.SemiBold else FontWeight.Medium,
            color = if (here) c.ink else c.textHigh,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        if (showGesture) {
            Text(room.gesture, style = MaterialTheme.typography.labelSmall, color = if (here) c.ink else c.textMid, textAlign = TextAlign.Center)
        }
    }
}

/** Tree and Loops are depths, not neighbours, so they are words above and below the cells. */
@Composable
private fun DepthWord(room: MapRoom, current: SpatialTarget, showGesture: Boolean, onOpen: (SpatialTarget) -> Unit) {
    val c = LocalHyleColors.current
    val here = room.target == current
    Column(
        Modifier.widthIn(min = 140.dp).heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp))
            .background(if (here) c.textHigh else c.raised.copy(alpha = 0f))
            .mapRoom(room, here, onOpen)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(room.name, style = MaterialTheme.typography.titleMedium, color = if (here) c.ink else c.textHigh)
        Text(
            if (showGesture) room.gesture else if (room.target == SpatialTarget.TREE) "This chat, from above" else "Work that repeats",
            style = MaterialTheme.typography.bodySmall,
            color = if (here) c.ink else c.textMid,
        )
    }
}
