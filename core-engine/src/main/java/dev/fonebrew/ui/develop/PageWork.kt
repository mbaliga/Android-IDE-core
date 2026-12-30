// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One job that mustn't stop halfway when its page is left, and what it said. The page only shows it. */
class PageWork(private val hold: (Boolean) -> Unit) {
    private val working = mutableStateOf(false)
    var busy: Boolean
        get() = working.value
        set(on) { if (on != working.value) { working.value = on; hold(on) } }
    var said by mutableStateOf<String?>(null)
    var output by mutableStateOf("")
    /** A long compile streams thousands of pieces, and joining strings for each would take ever longer. */
    val heard = StringBuilder()
}
