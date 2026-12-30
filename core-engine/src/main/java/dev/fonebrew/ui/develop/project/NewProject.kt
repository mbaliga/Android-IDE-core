// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop.project

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectStarters
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.develop.WireButton
import dev.fonebrew.ui.develop.androidFixtureSource
import dev.fonebrew.ui.rooms.SettingsChoice
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsNote

/** Ways to begin with no network at all. */
@Composable
internal fun StartHere(c: ProjectController, practising: Boolean) {
    val context = LocalContext.current
    val starters = remember { ProjectStarters(androidFixtureSource(context.applicationContext)) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var starter by rememberSaveable { mutableStateOf(ProjectStarters.EMPTY.id) }
    var needsName by remember { mutableStateOf<(() -> Unit)?>(null) }
    val busy by c.busy.collectAsState()
    fun inYourName(go: () -> Unit) { if (c.identity == null) needsName = go else go() }

    SettingsLink("Start a new project", { naming = !naming }, "On this phone")
    if (naming) Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HyleField(name, { name = it }, label = "Name", modifier = Modifier.fillMaxWidth())
        SettingsChoice("Begin with", ProjectStarters.ALL.map { it.id to it.title }, starter, { starter = it })
        ProjectStarters.ALL.firstOrNull { it.id == starter }?.let { SettingsNote(it.line) }
        HylePill("Start", onClick = {
            inYourName { c.createNew(name, { starters.files(starter, it) }) { naming = false; name = ""; starter = ProjectStarters.EMPTY.id } }
        }, enabled = busy == null && name.isNotBlank())
    }
    val files = context.applicationContext.contentResolver
    val fromFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) c.openFromFile { files.openInputStream(uri) } }
    SettingsLink("Open one from a file", { if (busy == null) fromFile.launch(arrayOf("application/zip", "application/octet-stream")) }, "A zip")
    if (!practising) SettingsLink("See the agent work", {
        inYourName { c.createNew(PracticeProject.NAME, { PracticeProject.files.mapValues { (_, text) -> text.toByteArray() } }) }
    }, "Practice project")
    needsName?.let { go -> CommitName { needsName = null; go() } }
    Spacer(Modifier.height(8.dp))
}

/** For a project started on this phone, which has nowhere to be pushed yet. */
@Composable
internal fun SendTo(c: ProjectController, enabled: Boolean) {
    var asking by remember { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    WireButton("Push it to a repository", enabled = enabled, onClick = { asking = true })
    if (asking) ChatSheet({ asking = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Where should this project go?", style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh)
            SettingsNote("Make an empty repository on your Git host first, with no README in it. Everything committed here goes online to that address, and your sign-in comes from Git access.")
            HyleField(address, { address = it }, label = "Repository address", placeholder = "https://github.com/you/project.git", modifier = Modifier.fillMaxWidth())
            HylePill("Push it there", { asking = false; c.sendTo(address) }, enabled = address.isNotBlank())
            HylePill("Take me back", { asking = false }, tone = HylePillTone.TEXT)
        }
    }
}
