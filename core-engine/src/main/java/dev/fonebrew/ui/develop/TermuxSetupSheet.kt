// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.runtime.AndroidTermuxTransport
import dev.fonebrew.domain.runtime.termux.TermuxSeen
import dev.fonebrew.domain.runtime.termux.TermuxSetup
import dev.fonebrew.domain.runtime.termux.TermuxStep
import dev.fonebrew.ui.chat.ChatSheet
import kotlinx.coroutines.launch

/** How things stand with Termux, looked at again each time the app comes back: most of the setup happens outside it. */
@Composable
internal fun rememberTermux(): MutableState<TermuxSeen> {
    val transport = (LocalContext.current.applicationContext as FonebrewApp).container.termuxTransport
    val owner = LocalLifecycleOwner.current
    val seen = remember { mutableStateOf(transport.seen()) }
    DisposableEffect(owner) {
        val look = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) seen.value = transport.seen() }
        owner.lifecycle.addObserver(look)
        onDispose { owner.lifecycle.removeObserver(look) }
    }
    return seen
}

/** Takes someone from no Termux to one that answers, showing only the step they are at. [command] is what they want to run. */
@Composable
internal fun TermuxSetupSheet(seen: MutableState<TermuxSeen>, command: String, onReady: () -> Unit = {}, onClose: () -> Unit) {
    val context = LocalContext.current
    val transport = (context.applicationContext as FonebrewApp).container.termuxTransport
    val c = LocalHyleColors.current
    val web = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var said by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    fun look() { seen.value = transport.seen(); if (seen.value.step == TermuxStep.READY) onReady() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        look()
        // After two refusals Android shows no question any more, and only its own settings can change it.
        said = if (yes) null else "Android didn't allow it. You can turn it on under Permissions, Additional permissions."
    }
    fun check() {
        asking = true; said = null
        scope.launch {
            val r = transport.run(AndroidTermuxTransport.HELLO)
            asking = false
            look()
            if (!r.ok) said = "Termux didn't answer. Open it once, paste the line, press Enter, then come back and check again."
        }
    }
    fun openTermux() { context.packageManager.getLaunchIntentForPackage(AndroidTermuxTransport.TERMUX_PACKAGE)?.let { runCatching { context.startActivity(it) } } }

    ChatSheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val step = seen.value.step
            val (title, words) = when (step) {
                TermuxStep.INSTALL -> "Get Termux" to "Termux is a separate free app that brings Python, Node and compilers to a phone. Get it from F-Droid. The one on Google Play can't take commands from other apps."
                TermuxStep.OTHER_BUILD -> "This Termux can't be used" to "It is the one from Google Play, which can't take commands from other apps. Remove it and get the one from F-Droid. Anything you keep inside it goes when you remove it, so copy that out first."
                TermuxStep.PERMISSION -> "Let Fonebrew use Termux" to "Android asks once whether Fonebrew may run commands in Termux. Those commands can reach your files there and the network."
                TermuxStep.ALLOW -> "Let Termux listen" to "Termux takes commands from other apps only after you say so inside it. Copy this line, paste it there and press Enter."
                TermuxStep.READY -> "Termux is ready" to (TermuxSetup.lineFor(command)?.let { "Your tests need one more thing. Paste this line in Termux and press Enter, unless you did so before. It can take a few minutes." } ?: "Commands and tests can run there now.")
            }
            Text(title, style = MaterialTheme.typography.headlineSmall, color = c.textHigh)
            Text(words, style = MaterialTheme.typography.bodyMedium, color = c.textMid)
            val line = when (step) {
                TermuxStep.ALLOW -> TermuxSetup.ALLOW
                TermuxStep.READY -> TermuxSetup.lineFor(command)
                else -> null
            }
            if (line != null) {
                SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = c.textHigh) }
                HylePill("Copy and open Termux", { clipboard.setText(AnnotatedString(line)); openTermux() }, secondary = step == TermuxStep.READY)
            }
            when (step) {
                TermuxStep.INSTALL, TermuxStep.OTHER_BUILD -> HylePill("Open its page on F-Droid", { runCatching { web.openUri(TermuxSetup.WHERE) } })
                TermuxStep.PERMISSION -> HylePill("Ask Android", { permission.launch(AndroidTermuxTransport.RUN_COMMAND_PERMISSION) })
                TermuxStep.ALLOW -> HylePill(if (asking) "Asking Termux" else "Check that it works", { check() }, enabled = !asking, secondary = true)
                TermuxStep.READY -> {}
            }
            said?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMid)
                if (step == TermuxStep.PERMISSION) HylePill("Open Fonebrew's settings in Android", {
                    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
                }, secondary = true)
            }
            HylePill(if (step == TermuxStep.READY) "Done" else "Not now", onClose, tone = HylePillTone.TEXT)
        }
    }
}
