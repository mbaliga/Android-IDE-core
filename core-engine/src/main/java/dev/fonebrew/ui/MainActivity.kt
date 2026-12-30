package dev.fonebrew.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.asystemofcells.crashrecovery.CrashRecovery
import com.asystemofcells.hyle.theme.DefaultAccent
import com.asystemofcells.hyle.theme.parseHexColor
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.Intake
import dev.fonebrew.ui.theme.FonebrewCrashRecoveryStyle
import dev.fonebrew.ui.theme.FonebrewTheme
import dev.fonebrew.ui.theme.ThemeMode
import dev.fonebrew.ui.theme.resolveDark

class MainActivity : ComponentActivity() {
    private var barsDark = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // If the previous run crashed (or the container failed to build during Application.onCreate,
        // which also lands a report via CrashRecovery.captureInitError), show the shared recovery
        // screen — NOT the app — instead of touching the (possibly uninitialised) container. This
        // finishes this Activity, so a device-only launch crash can't brick the install.
        // With nothing to report that call counts a good start, and the second deletes what the library still holds from a
        // reset. That is moved out of its reach before this, so this is only for when it couldn't be.
        val quiet = dev.fonebrew.domain.backup.SetAside(dataDir).theLibraryHoldsOne() &&
            CrashRecovery.pending(this) == null && !CrashRecovery.captureExitDeath(this, "Fonebrew")
        if (!quiet && CrashRecovery.maybeShowRecovery(this, appLabel = "Fonebrew", style = FonebrewCrashRecoveryStyle)) return

        val app = application as FonebrewApp
        // A recreated activity (rotation, theme switch, closed by Android) is handed its original intent
        // again. Something shared and a widget tap are acted on once.
        if (savedInstanceState == null) { handleIntake(intent); handleWidgetTap(intent) }
        val session = app.container.sessionStore
        setContent {
            val modeStr by session.themeMode.collectAsState()
            val accentStr by session.accentColor.collectAsState()
            val texture by session.textureIntensity.collectAsState()
            val gradientStr by session.gradientColor.collectAsState()
            val themeColors by session.themeColors.collectAsState()
            val mode = runCatching { ThemeMode.valueOf(modeStr) }.getOrDefault(ThemeMode.DARK)
            val accent = parseHexColor(accentStr) ?: DefaultAccent
            val gradient = gradientStr.takeIf { it.isNotBlank() }?.let { parseHexColor(it) }
            // Resolved once here (not re-derived inside the splash) so the splash's asset
            // pair can never disagree with the theme FonebrewTheme itself lands on.
            val dark = mode.resolveDark()
            // The clock and battery follow the app's own light or dark, not the phone's: a dark app on a
            // phone set to light would otherwise draw them dark on dark.
            androidx.compose.runtime.LaunchedEffect(dark) {
                val none = android.graphics.Color.TRANSPARENT
                val bars = if (dark) SystemBarStyle.dark(none) else SystemBarStyle.light(none, none)
                enableEdgeToEdge(bars, bars)
                barsDark = dark
            }
            FonebrewTheme(mode = mode, accent = accent, texture = texture, gradient = gradient, colors = dev.fonebrew.domain.extension.ThemeColors.decode(themeColors)) {
                AppRoot(dark = dark)
            }
            // Reached only if the theme + AppRoot composed without throwing → clear the crash flag
            // so the next launch is normal. A composition crash skips this, keeping the flag set.
            androidx.compose.runtime.LaunchedEffect(Unit) { CrashRecovery.clear(applicationContext) }
        }
    }

    /**
     * The manifest handles uiMode/orientation/size/density/keyboard changes here instead of
     * restarting the activity (docked-layout lane). `enableEdgeToEdge()` resolves the system-bar
     * icon style once, at call time, so it is re-applied on a change - that is what the restart
     * used to do for free (a system dark-mode flip would otherwise leave stale bar icons).
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val none = android.graphics.Color.TRANSPARENT
        val bars = if (barsDark) SystemBarStyle.dark(none) else SystemBarStyle.light(none, none)
        enableEdgeToEdge(bars, bars)
    }

    /** Leaving for good (Back out, or swiped away in Recents) ends an incognito chat. Being turned round doesn't. */
    override fun onDestroy() {
        if (isFinishing) (application as FonebrewApp).containerOrNull?.incognito?.close()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntake(intent)
        handleWidgetTap(intent)
    }

    /** A home-screen widget tap (docs/widgets.md): navigation only. MainActivity is exported, so the
     *  extras are validated ([dev.fonebrew.widget.WidgetRoutes.parse]) and anything unknown is ignored. */
    private fun handleWidgetTap(intent: Intent?) {
        if (intent?.action != dev.fonebrew.widget.WidgetRoutes.ACTION_OPEN) return
        // Reopened from Recents, the task's first intent comes back too: that tap was already acted on.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val route = dev.fonebrew.widget.WidgetRoutes.parse(
            intent.getStringExtra(dev.fonebrew.widget.WidgetRoutes.EXTRA_DESTINATION),
            intent.getStringExtra(dev.fonebrew.widget.WidgetRoutes.EXTRA_TASK_ID),
        ) ?: return
        (application as FonebrewApp).container.widgetRoutes.offer(route)
    }

    /** Route shared / selected text (and shared images) into the app (§7). */
    private fun handleIntake(intent: Intent?) {
        intent ?: return
        // Reopened from Recents, the task's first intent comes back too.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val container = (application as FonebrewApp).container
        when (intent.action) {
            Intent.ACTION_SEND -> {
                // Words can come with a style of their own, and then they aren't a String.
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                @Suppress("DEPRECATION")
                val given = (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? android.net.Uri)
                    // Only what the other app has to give, never a file of Fonebrew's own.
                    ?.takeIf { it.scheme == "content" && !it.authority.orEmpty().startsWith(packageName) }?.toString()
                val picture = intent.type?.startsWith("image/") == true
                if (!text.isNullOrBlank() || given != null) {
                    container.sharedIntake.offer(Intake(text = text, imageUri = given.takeIf { picture }, fileUri = given.takeIf { !picture }, source = "share"))
                } else {
                    android.widget.Toast.makeText(this, "There was nothing in that to bring here.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            Intent.ACTION_PROCESS_TEXT -> {
                val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                if (!text.isNullOrBlank()) {
                    container.sharedIntake.offer(Intake(text = text, source = "selection"))
                }
            }
        }
    }
}
