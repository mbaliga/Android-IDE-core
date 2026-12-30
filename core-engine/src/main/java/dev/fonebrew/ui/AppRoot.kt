package dev.fonebrew.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.asystemofcells.interactionmode.InteractionMode
import dev.fonebrew.FonebrewApp
import dev.fonebrew.ui.layout.ProvideDisplayEnvironment
import dev.fonebrew.ui.regular.RegularShell
import dev.fonebrew.ui.spatial.SpatialRoot

/**
 * Top-level shell: the brand splash once, then the two-screen stance, then the interaction-mode
 * shell — ASOC → [SpatialRoot] (the centre room is home, the rooms sit off its edges and along
 * the z-axis, navigation is spatial only: edge drags + pinch), REGULAR → [RegularShell] (a
 * conventional bottom-tab Scaffold over the same room composables). Rooms are what a new install
 * opens in (2026-12-22); the choice sits on the last page of the first run and in Settings. Chat
 * has no lenses of its own: the terminal lives in Develop, and running work shows as one line.
 *
 * The mode switch takes effect immediately, no restart: [container.interactionMode][
 * dev.fonebrew.data.InteractionModeBridge] is a `StateFlow`, so Settings → General's
 * "Interaction style" picker calling `setMode` recomposes this `when` on the next frame.
 *
 * [dark] is resolved once in [MainActivity] (via [dev.fonebrew.ui.theme.resolveDark])
 * and threaded down rather than re-derived here, so [FonebrewSplash]'s asset pair can
 * never land on a different mode than [dev.fonebrew.ui.theme.FonebrewTheme] itself.
 */
@Composable
fun AppRoot(dark: Boolean) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val onboarded by container.sessionStore.onboardingDone.collectAsState()
    val interactionMode by container.interactionMode.mode.collectAsState()
    var showSplash by remember { mutableStateOf(true) }
    // Resolver output only (LocalScreenClass / LocalDisplayState): nothing below reads it yet, so
    // which shell shows is unchanged (docs/design/docked-layout.md; the desktop shell is later).
    ProvideDisplayEnvironment {
        Box(Modifier.fillMaxSize()) {
            val hidden = container.incognito.state.collectAsState().value != null
            // Behind an incognito chat the rest is out of reach for a screen reader too.
            Box(if (hidden) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) { when {
                showSplash -> FonebrewSplash(dark = dark, onFinished = { showSplash = false })
                !onboarded -> OnboardingScreen(onDone = { container.sessionStore.setOnboardingDone() })
                interactionMode == InteractionMode.REGULAR -> RegularShell()
                else -> SpatialRoot()
            } }
            if (!showSplash) dev.fonebrew.ui.chat.IncognitoHost()
            DownloadAskHost(container.downloadCenter)
            if (!showSplash) SetAsideHost()
            // Which build this is, while the app opens and nothing else stands there (permanent, in every build).
            if (showSplash) VersionBadge(modifier = Modifier.align(Alignment.BottomStart))
        }
    }
}
