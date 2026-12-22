package dev.fonebrew.ui.rooms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleWordTabs
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp

/** Opens the map of rooms. Null in the bottom-tab layout, which shows its rooms all the time. */
val LocalOpenMap = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The words the map button speaks, shared with the tests that press it. */
const val OPEN_MAP_LABEL = "Open the map"

/**
 * Every room's top row, so each one starts the same way: an optional way back, the room's name with
 * one quiet line under it, the room's own actions, and the map in the same corner every time.
 */
@Composable
fun RoomHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = LocalHyleColors.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp)
            .padding(start = if (onBack == null) 24.dp else 8.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) HyleGlyphButton(HyleGlyph.BACK, "Back", onBack)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = c.textHigh,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
        MapButton()
    }
}

/** The one button that leads to every room. Draws nothing where there is no map to open. */
@Composable
fun MapButton(modifier: Modifier = Modifier) {
    val open = LocalOpenMap.current ?: return
    HyleGlyphButton(HyleGlyph.CELL, OPEN_MAP_LABEL, open, modifier, glyphSize = 26.dp)
}

/**
 * A room with tabs: the shared header, the tabs where this person wants them, and the content in
 * between. [selected] is an index into [tabs]; pass no tabs for a room with a single view.
 */
@Composable
fun RoomWithTabs(
    title: String,
    tabs: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val session = (LocalContext.current.applicationContext as FonebrewApp).container.sessionStore
    val atBottom = session.tabBarPosition.collectAsState().value == "BOTTOM"
    val bar = @Composable { if (tabs.size > 1) HyleWordTabs(tabs, selected, onSelect, Modifier.padding(vertical = 4.dp)) }
    Column(modifier.fillMaxSize().background(LocalHyleColors.current.ink)) {
        RoomHeader(title, subtitle = subtitle, onBack = onBack, actions = actions)
        if (!atBottom) bar()
        Column(Modifier.weight(1f).fillMaxWidth(), content = content)
        if (atBottom) bar()
    }
}
