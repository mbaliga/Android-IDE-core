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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.ui.CloudSuggestion
import dev.fonebrew.ui.theme.ModelMark

/** Nothing has left the phone yet: it suggests a cloud model for this message, and this is where that is settled. */
@Composable
fun CloudSuggestionSheet(s: CloudSuggestion, onGo: () -> Unit, onStay: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalHyleColors.current
    ChatSheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ModelMark(cloud = true, size = 16.dp)
            Text("Send this to ${s.to}?", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Text("${s.line} This chat would leave your phone.", style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center)
            HylePill("Send it to the cloud", onGo, height = 56.dp)
            if (s.here != null) HylePill("Ask ${s.here} here", onStay, secondary = true)
            HylePill("Take me back", onDismiss, tone = HylePillTone.TEXT)
        }
    }
}
