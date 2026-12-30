// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.project.ProjectWork

/** A message that began with "!" is a command, not something for a model. All of it is shown before it runs the first time. */
@Composable
fun CommandAskSheet(command: String, onRun: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalHyleColors.current
    ChatSheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Run this on your phone?", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Text(command, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = c.textHigh, modifier = Modifier.fillMaxWidth())
            Text(
                "A message that starts with ! runs as a command. ${ProjectWork.REACH} It can also change or delete what is there.",
                style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center,
            )
            HylePill("Run it", onRun, height = 56.dp)
            HylePill("Take me back", onDismiss, tone = HylePillTone.TEXT)
        }
    }
}
