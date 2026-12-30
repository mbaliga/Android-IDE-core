// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.tree

/** An answer that ended before it was done, and what is said about it. What had come by then always stays. */
object CutShort {
    const val STOPPED_KEY = "stopped"

    /** On an answer that broke off by itself: why, in a sentence. */
    const val WHY_KEY = "brokeOff"

    fun brokeOff(why: String): Map<String, String> = mapOf(STOPPED_KEY to "true", Conversations.INTERRUPTED_KEY to "true", WHY_KEY to why)

    /** Under the answer, for as long as it is there. Null when it was finished. */
    fun line(metadata: Map<String, String>): String? = when {
        metadata[STOPPED_KEY] != "true" -> null
        metadata[WHY_KEY] != null -> "It broke off here. ${metadata[WHY_KEY]}"
        metadata[Conversations.INTERRUPTED_KEY] == "true" -> "It stopped here"
        else -> "You stopped it here"
    }

    /** Above the box while it is the newest answer, beside the way to have the rest. Null when the person stopped it. */
    fun notice(metadata: Map<String, String>): String? = when {
        metadata[Conversations.INTERRUPTED_KEY] != "true" -> null
        metadata[WHY_KEY] != null -> "The answer broke off before it was done."
        else -> "The app was closed while this was being written."
    }
}
