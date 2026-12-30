// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

/** What came back, for a sentence at the end. */
data class Brought(
    val chats: Int, val messages: Int, val loops: Int, val tasks: Int, val notes: Int, val documents: Int, val lost: Int,
    /** Tags, ratings, marks and the like. */
    val aroundChats: Int = 0,
    /** Loops that started by themselves on the other phone. */
    val schedules: Int = 0,
    /** Something else came too: settings, prices, limits, spending. */
    val besides: Boolean = false,
    /** The copy's currency and this phone's, when they differ. */
    val otherMoney: Pair<String, String>? = null,
) {
    override fun toString(): String {
        val parts = listOf(
            count(chats, "chat"), if (chats == 0) count(messages, "message") else null, count(loops, "loop"),
            count(tasks, "to-do"), count(notes, "note"), count(documents, "document"),
            // Said by itself only when no chat came, or it would read like something apart from them.
            if (chats == 0 && messages == 0) count(aroundChats, "tag, rating or mark", "tags, ratings and marks") else null,
        ).filterNotNull()
        val main = when {
            parts.isEmpty() && messages == 0 && (besides || schedules > 0) -> "Brought back what was missing of the settings, prices and spending."
            parts.isEmpty() && messages == 0 -> "Everything in that copy is already here."
            parts.size == 1 -> "Brought back ${parts[0]}."
            else -> "Brought back ${parts.dropLast(1).joinToString(", ")} and ${parts.last()}."
        }
        return listOfNotNull(
            main,
            count(lost, "message")?.let { "$it had no chat to belong to and stayed out." },
            when (schedules) {
                0 -> null
                1 -> "1 loop used to start by itself. That is switched off here until you switch it on."
                else -> "$schedules loops used to start by themselves. That is switched off here until you switch it on."
            },
            otherMoney?.let { (theirs, ours) -> "Its prices and spending were counted in $theirs and this phone counts in $ours, so they stayed out." },
        ).joinToString(" ")
    }

    private fun count(n: Int, one: String, many: String = one + "s"): String? = if (n == 0) null else if (n == 1) "1 $one" else "$n $many"
}
