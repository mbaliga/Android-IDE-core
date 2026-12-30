// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.data.loop.LoopCommandYes
import dev.fonebrew.domain.loop.EgressNotice
import dev.fonebrew.domain.loop.LoopCommand
import dev.fonebrew.domain.loop.LoopCommands
import dev.fonebrew.domain.loop.RunConfirmationSheet
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import dev.fonebrew.ui.rooms.SettingsSwitch

/* What a loop's steps reach, wherever a person has to say yes to it. The words come from domain/loop. */

/**
 * Before a run: every address and command in it, and the one switch that agrees to all of them. With
 * [askNoMore] there are only commands in it, and each has a yes that was kept.
 */
@Composable
internal fun RunConfirmationBlock(sheet: RunConfirmationSheet, commands: List<LoopCommand>, askNoMore: Boolean, kept: Boolean, confirmed: Boolean, onConfirmedChange: (Boolean) -> Unit) {
    if (!sheet.needed) return
    SettingsSection(
        "What it reaches",
        info = "Your yes is for exactly what is listed here. If a step changes, the next run asks again." +
            if (commands.isEmpty()) "" else if (kept) " " + KEPT_YES else " This loop isn't saved yet, so your yes to a command is for this run only.",
    ) {
        if (sheet.headline.isNotEmpty()) Text(sheet.headline, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textHigh)
        sheet.toolLines.forEach { SettingsNote(it) }
        CommandsWhole(commands)
        sheet.hostLines.forEach { SettingsNote(it) }
        sheet.warnings.forEach { SettingsNote(it) }
        if (askNoMore) SettingsNote("You said yes to this before.")
        else if (!sheet.blocked) SettingsSwitch("Yes to all of this", confirmed, onConfirmedChange)
    }
}

/** How long a yes to a loop's command holds, said wherever one is given. */
internal const val KEPT_YES =
    "Your yes to a command is kept for this loop, and asked for again when the command, its project or where it runs changes. To take it back, hold the loop in the list and choose Commands it may run."

/** Each command with where it runs, and what a command there can reach. */
@Composable
internal fun CommandsWhole(commands: List<LoopCommand>) {
    commands.forEach { CommandWhole(it.command); SettingsNote(it.where()) }
    LoopCommands.reach(commands).forEach { SettingsNote(it) }
}

/** The commands a loop may run without asking, each with the way to take that back. */
@Composable
internal fun LoopCommandsSheet(name: String, loopId: String, yes: LoopCommandYes, onDismiss: () -> Unit) {
    val kept by yes.kept.collectAsState()
    val commands = kept[loopId].orEmpty()
    ChatSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Commands ${name.ifBlank { "this loop" }} may run", style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh,
                modifier = Modifier.semantics { heading() },
            )
            if (commands.isEmpty()) SettingsNote("None. It asks for your yes when you run it or give it a time.")
            else LoopCommands.reach(commands).forEach { SettingsNote(it) }
            commands.forEach { c -> CommandWhole(c.command); SettingsLink("Take it back", { yes.takeBack(loopId, c) }, c.where()) }
        }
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
