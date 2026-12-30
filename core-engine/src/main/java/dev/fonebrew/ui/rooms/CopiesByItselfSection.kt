package dev.fonebrew.ui.rooms

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.backup.CopyEvery
import dev.fonebrew.domain.backup.CopySchedule
import kotlinx.coroutines.launch
import java.time.ZoneId

/** Copies of everything that save themselves: how often, into which folder, and how the last one went. */
@Composable
internal fun CopiesByItselfSection() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val copies = container.copiesByItself
    val kept by copies.kept.collectAsState()
    // What was tapped while the folder is still being chosen; kept if Android closes the app meanwhile.
    var wanted by rememberSaveable { mutableStateOf(CopyEvery.DAY) }
    var refused by rememberSaveable { mutableStateOf(false) }
    // The container's scope: the first copy goes on if this page is left.
    fun saveNow() { container.workScope.launch { copies.save(now = true) } }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { refused = !copies.chooseFolder(uri, wanted); if (!refused) saveNow() }
    }

    SettingsSection(
        "Save copies by itself",
        info = "The same copy, saved into a folder you choose when the battery isn't low. The folder keeps the last ${CopySchedule.KEEP}. After the phone restarts, open Fonebrew once so they go on. " +
            "If something sends that folder to a cloud, the copies go with it, and they aren't locked.",
    ) {
        SettingsChoice(
            null, listOf(null to "Never", CopyEvery.DAY to "Every day", CopyEvery.WEEK to "Every week"), kept.every,
        ) { every ->
            when {
                every == null -> copies.turnOff()
                kept.folder.isEmpty() -> { wanted = every; choose.launch(null) }
                else -> copies.setEvery(every)
            }
        }
        if (refused) SettingsNote("That folder doesn't let Fonebrew come back to it. Choose another.")
        kept.every?.let { every ->
            SettingsLink("Folder", { wanted = every; choose.launch(null) }, kept.folderName)
            CopySchedule.line(kept, ZoneId.systemDefault())?.let { SettingsNote(it) }
            if (kept.failure != null) SettingsLink("Try again now", ::saveNow)
        }
    }
}
