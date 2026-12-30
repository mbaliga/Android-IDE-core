// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.ui.chat.ChatSheet

/**
 * Asks before something that can't simply be done again: the question large and centred, one line on what
 * follows, the button that does it, and the way back in plain words. [other] is a second way to say yes.
 */
@Composable
internal fun AskSheet(
    question: String,
    detail: String?,
    yes: String,
    onYes: () -> Unit,
    onBack: () -> Unit,
    other: Pair<String, () -> Unit>? = null,
    /** Puts the way back first and makes it the button that stands out, where yes can't be taken back. */
    safeFirst: Boolean = false,
    backLabel: String = "Take me back",
) {
    val c = LocalHyleColors.current
    ChatSheet(onBack) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(question, style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center)
            if (safeFirst) {
                HylePill(backLabel, onBack, height = 56.dp)
                HylePill(yes, onYes, tone = HylePillTone.TEXT)
                return@Column
            }
            HylePill(yes, onYes, height = 56.dp)
            if (other != null) HylePill(other.first, other.second, secondary = true)
            HylePill(backLabel, onBack, tone = HylePillTone.TEXT)
        }
    }
}
