// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Lets go of changes the agent proposed. Nobody can bring them back, and making them may have cost money, so it asks. */
@Composable
internal fun PutAway(clear: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    WireButton("Put them away", onClick = { asking = true })
    if (asking) AskSheet(
        "Put these changes away?", "They are deleted from this phone. Nothing changes in your files or on your Git host.",
        "Delete them", { asking = false; clear() }, { asking = false }, safeFirst = true,
    )
}
