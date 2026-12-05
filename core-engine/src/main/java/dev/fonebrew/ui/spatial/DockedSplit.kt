package dev.fonebrew.ui.spatial

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.component.HyleSplitOrientation
import com.asystemofcells.hyle.component.HyleSplitPane
import com.asystemofcells.hyle.component.HylePaneFrame
import com.asystemofcells.hyle.component.equalise
import dev.fonebrew.domain.layout.ScreenClass
import dev.fonebrew.ui.layout.LocalScreenClass

/**
 * A room's content with an optional second pane docked beside it. On PHONE and TABLET (and when
 * there is no [secondary]) it is exactly [primary], untouched, so the phone layout does not move.
 * On DESKTOP / ULTRAWIDE ([CenterTabLayout.usesDockedSplit]) the two share a Hyle [HyleSplitPane]
 * with draggable dividers, each in a [HylePaneFrame] whose focus is spelled glyph AND word.
 * Ratios and focus are per-mount UI state, not persisted. Needs a bounded height from the caller.
 *
 * Divider drag, F6 focus cycling, pointer cursor and a docked display are owner-verified.
 */
@Composable
fun DockedSplit(
    primaryTitle: String,
    secondaryTitle: String?,
    secondary: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    screenClass: ScreenClass = LocalScreenClass.current,
    primary: @Composable () -> Unit,
) {
    val panes = CenterTabLayout.dockedPaneCount(screenClass, if (secondary == null) 1 else 2)
    if (panes < 2 || secondary == null) {
        primary()
        return
    }
    var ratios by remember { mutableStateOf(equalise(2)) }
    var focused by remember { mutableIntStateOf(0) }
    HyleSplitPane(
        ratios = ratios,
        onRatiosChange = { ratios = it },
        modifier = modifier.fillMaxWidth(),
        orientation = HyleSplitOrientation.SIDE_BY_SIDE,
        focused = focused,
        onFocusedChange = { focused = it },
    ) { index ->
        val title = if (index == 0) CenterTabLayout.paneTitle(primaryTitle, "Pane 1")
        else CenterTabLayout.paneTitle(secondaryTitle, "Pane 2")
        HylePaneFrame(
            title = title,
            focused = focused == index,
            // Touching or clicking anywhere in a pane focuses it, without consuming the press.
            modifier = Modifier.fillMaxSize().pointerInput(index) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    focused = index
                }
            },
        ) {
            // The facets are written for a scrolling parent, so each pane scrolls its own body.
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) {
                if (index == 0) primary() else secondary()
            }
        }
    }
}
