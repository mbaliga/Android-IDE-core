// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.loop.EgressNotice
import dev.fonebrew.domain.loop.RunConfirmationSheet
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import dev.fonebrew.ui.rooms.SettingsSwitch

/* What a loop's steps reach, wherever a person has to say yes to it. The words come from domain/loop. */

/** Before a run: every address and command in it, and the one switch that agrees to all of them. */
@Composable
internal fun RunConfirmationBlock(sheet: RunConfirmationSheet, confirmed: Boolean, onConfirmedChange: (Boolean) -> Unit) {
    if (!sheet.needed) return
    SettingsSection("What it reaches", info = "Your yes is for exactly what is listed here. If a step changes, the next run asks again.") {
        if (sheet.headline.isNotEmpty()) Text(sheet.headline, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh)
        sheet.toolLines.forEach { SettingsNote(it) }
        sheet.commands.forEach { CommandWhole(it) }
        sheet.hostLines.forEach { SettingsNote(it) }
        sheet.warnings.forEach { SettingsNote(it) }
        if (!sheet.blocked) SettingsSwitch("Yes to all of this", confirmed, onConfirmedChange)
    }
}

/** A command as it will run, every character of it. */
@Composable
internal fun CommandWhole(command: String) = Text(
    command, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), color = LocalHyleColors.current.textHigh,
)

/** What a loop from a file can reach. */
@Composable
internal fun EgressNoticeBlock(notice: EgressNotice) {
    if (!notice.present) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        notice.lines().forEachIndexed { i, line ->
            if (i == 0 && notice.hosts.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh) else SettingsNote(line)
        }
    }
}
