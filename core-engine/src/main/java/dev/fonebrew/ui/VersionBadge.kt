package dev.fonebrew.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val SHOWN_MS = 6_000L

/**
 * Build-identity signal, visible for the first seconds of every launch (CI never launches the app — see
 * CLAUDE.md's "CI caveat" — so this on-device text is the one thing that proves
 * which build actually reached the phone). Lives in shared code so it renders in
 * every flavor of this app, not just one dist variant.
 *
 * Reads the SHIPPING app's own version via PackageManager rather than a BuildConfig
 * constant baked into this library: :core-engine deliberately carries no versionName/
 * versionCode of its own (that's an application-module concern), and any other :app
 * consuming this same module has its own, different version number.
 */
@Composable
fun VersionBadge(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val label = remember(context) { appVersion(context) }
    // Long enough to read as the app opens, then out of the way: it sat on top of the bottom tabs and
    // the composer. Settings, About keeps the same text for good.
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(SHOWN_MS); shown = false }
    if (!shown) return
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.systemBarsPadding().padding(8.dp),
    )
}

/** "0.4.1 (32)": the shipping app's own version and build number. */
internal fun appVersion(context: Context): String = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
    "${info.versionName} ($code)"
}.getOrDefault("?")
