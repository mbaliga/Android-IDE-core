// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.ui.rooms.LocalOpenMap
import dev.fonebrew.ui.rooms.RoomHeader
import dev.fonebrew.ui.rooms.SettingsNote

/** A long text on a page of its own, with nothing beside it. Every letter is kept as it is written. */
@Composable
internal fun FullScreenTextEditDialog(title: String, value: String, onValueChange: (String) -> Unit, onDone: () -> Unit) {
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(LocalHyleColors.current.ink).imePadding()) {
            CompositionLocalProvider(LocalOpenMap provides null) { RoomHeader(title, onBack = onDone, actions = { HylePill("Done", onDone) }) }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp)) {
                HyleField(value, onValueChange, singleLine = false, modifier = Modifier.fillMaxWidth())
                SettingsNote("%,d characters".format(java.util.Locale.US, value.length))
            }
        }
    }
}
