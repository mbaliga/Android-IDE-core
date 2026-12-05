package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.layout.PaneKind
import dev.fonebrew.ui.develop.project.ProjectFacet
import dev.fonebrew.ui.layout.DockedWorkbench
import dev.fonebrew.ui.layout.rememberWorkbenchFingerprint

/**
 * S02: Develop → Workbench. The editor (Project), the terminal and the problems list as real docked
 * panes over one layout model ([dev.fonebrew.domain.layout.Workbench]). The terminal pane is the same
 * one live session as the Terminal tab and Chat's door -- not a second shell.
 */
@Composable
fun WorkbenchFacet() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    DockedWorkbench(container.workbenchHolder, rememberWorkbenchFingerprint()) { pane ->
        when (pane.kind) {
            PaneKind.EDITOR -> ProjectFacet()
            PaneKind.TERMINAL -> TerminalFacet()
            PaneKind.OUTPUT -> ProblemsPane()
            else -> Box(Modifier.fillMaxSize()) { Text("No content for this pane.") }
        }
    }
}
