// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One job that mustn't stop halfway when its page is left, and what it said. The page only shows it. */
class PageWork<R : Any>(private val hold: (Boolean) -> Unit) {
    private val working = mutableStateOf(false)
    var busy: Boolean
        get() = working.value
        set(on) { if (on != working.value) { working.value = on; hold(on) } }
    var said by mutableStateOf<String?>(null)
    var output by mutableStateOf("")
    var result by mutableStateOf<R?>(null)
    /** A long compile streams thousands of pieces, and joining strings for each would take ever longer. */
    val heard = StringBuilder()
}

/**
 * What became of sending [of], for whoever comes back to its page: where it went, or why it didn't. [branch] is a new
 * one that was made before it broke off, for the next try to go on with.
 */
class Published(val of: dev.fonebrew.domain.diff.ChangeSet, val outcome: dev.fonebrew.data.AgentPublisher.Outcome?, val error: String?, val branch: String? = null)
