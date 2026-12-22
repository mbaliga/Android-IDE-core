// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetHeading
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.chat.modelName
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.theme.ModelMark

/**
 * Which model does this, on one row that opens the list: this phone first, the cloud after it and marked.
 * [phoneChooses] offers to let the phone pick one, where that is set up; null leaves that out.
 */
@Composable
internal fun ModelPick(models: List<ModelSpec>, selected: String?, enabled: Boolean = true, phoneChooses: Pair<String, Boolean>? = null, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val now = models.firstOrNull { it.id == selected }
    SettingsLink(
        "Model", { if (enabled) open = true },
        if (phoneChooses?.second == true) "This phone chooses" else now?.let { modelName(it.displayName) + if (it.isOnDevice) "" else ", in the cloud" } ?: "Pick one",
    )
    if (!open) return
    fun pick(id: String) { open = false; onSelect(id) }
    ChatSheet({ open = false }) {
        val here = models.filter { it.isOnDevice }
        val cloud = models.filterNot { it.isOnDevice }
        if (phoneChooses != null) SheetRow("Let this phone choose", detail = "A model here reads what you ask and picks who does it", onClick = { pick(phoneChooses.first) })
        if (here.isNotEmpty()) SheetHeading("On this phone")
        here.forEach { m -> PickRow(m, !(phoneChooses?.second ?: false) && m.id == selected) { pick(m.id) } }
        if (cloud.isNotEmpty()) SheetHeading("In the cloud. The files the agent reads leave this phone")
        cloud.forEach { m -> PickRow(m, !(phoneChooses?.second ?: false) && m.id == selected) { pick(m.id) } }
    }
}

@Composable
private fun PickRow(m: ModelSpec, active: Boolean, onPick: () -> Unit) = SheetRow(
    modelName(m.displayName), lead = { ModelMark(cloud = !m.isOnDevice, size = 11.dp) },
    trailing = if (active) { { Text("In use", style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textHigh) } } else null,
    onClick = onPick,
)

/** A page over the whole app, for something that has to be looked through before going on. */
@Composable
internal fun WholePage(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(LocalHyleColors.current.ink)) { content() }
    }

/** One of a few ways to go on, with a line on what it does. Its chosen state is said in words as well. */
@Composable
internal fun WayOn(title: String, detail: String, chosen: Boolean, enabled: Boolean, onChoose: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        WireButton(title, selected = chosen, enabled = enabled, onClick = onChoose)
        Row(Modifier.padding(start = 16.dp)) { Hint(detail) }
    }
}
