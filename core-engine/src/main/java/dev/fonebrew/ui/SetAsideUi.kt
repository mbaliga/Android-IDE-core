// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.fonebrew.domain.backup.SetAside
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.ui.develop.AskSheet
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private fun day(at: Long) = java.time.format.DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault()).format(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()))

/** Closes the app and opens it again, which is when [SetAside.atStart] does what was asked. */
private fun startAgain(context: Context) {
    val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: return
    context.startActivity(Intent.makeRestartActivityTask(open))
    Runtime.getRuntime().exit(0)
}

@Composable
private fun sizeOf(kept: SetAside.Kept): String? {
    val context = LocalContext.current.applicationContext
    val size by produceState<String?>(null, kept.name) { value = withContext(Dispatchers.IO) { LocaleFormat.bytes(SetAside(context.dataDir).bytes(kept.name), Locale.getDefault()) } }
    return size
}

/** After a reset, once: the work of before is still here. The crash screen that did it doesn't come up again. */
@Composable
internal fun SetAsideHost() {
    val context = LocalContext.current.applicationContext
    val told = remember { context.getSharedPreferences("set_aside", Context.MODE_PRIVATE) }
    var newest by remember { mutableStateOf(SetAside(context.dataDir).takeIf { it.theLibraryHoldsOne() }?.all()?.firstOrNull()?.takeIf { it.name != told.getString("told", null) }) }
    val kept = newest ?: return
    val size = sizeOf(kept)
    fun done() { told.edit().putString("told", kept.name).apply(); newest = null }
    AskSheet(
        "What was here before is set aside",
        "Fonebrew was reset on ${day(kept.atMs)} and started empty. Your chats, loops and projects of before are still on this phone" + (size?.let { ", $it in all" } ?: "") +
            ". You can bring them back now, or later under Your data in Settings.",
        "Bring them back", { done(); if (SetAside(context.dataDir).ask(kept.name)) startAgain(context) }, ::done, backLabel = "Leave them there",
    )
}

/** In Settings, for as long as something is set aside. */
@Composable
internal fun SetAsideSection() {
    val context = LocalContext.current.applicationContext
    var all by remember { mutableStateOf(SetAside(context.dataDir).all()) }
    if (all.isEmpty()) return
    var bringing by remember { mutableStateOf<SetAside.Kept?>(null) }
    var deleting by remember { mutableStateOf<SetAside.Kept?>(null) }
    SettingsSection("Set aside", info = "What was here before a reset. It takes up room and nothing reads it. Bringing it back sets aside what is here now, so you can change your mind.") {
        for (k in all) {
            SettingsLink("Bring back ${day(k.atMs)}", { bringing = k }, sizeOf(k))
            SettingsLink("Delete ${day(k.atMs)}", { deleting = k })
        }
    }
    bringing?.let { k ->
        AskSheet("Bring back what was here before ${day(k.atMs)}?", "Fonebrew closes and opens again with it. What is here now is set aside in its place.", "Bring it back",
            { bringing = null; if (SetAside(context.dataDir).ask(k.name)) startAgain(context) }, { bringing = null })
    }
    deleting?.let { k ->
        AskSheet("Delete what was set aside on ${day(k.atMs)}?", "Its chats, loops and projects are gone for good.", "Delete it",
            { deleting = null; SetAside(context.dataDir).delete(k.name); all = SetAside(context.dataDir).all() }, { deleting = null }, safeFirst = true)
    }
}
