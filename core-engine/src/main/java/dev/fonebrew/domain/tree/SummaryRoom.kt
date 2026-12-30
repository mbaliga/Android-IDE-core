// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.tree

/** As much of a chat as a model can read and still have room to sum it up in. */
object SummaryRoom {
    /** Fewer than most languages need for one token, so it fits even where a word costs more. */
    private const val CHARS_A_TOKEN = 3
    private const val FOR_THE_ANSWER = 1_024

    /** [text] whole when it fits [window] tokens; otherwise how it began and, for the larger part, where it has got to. */
    fun fit(text: String, window: Int): String {
        val room = (window - minOf(FOR_THE_ANSWER, window / 2)).coerceAtLeast(256) * CHARS_A_TOKEN
        if (text.length <= room) return text
        val start = room / 4
        return text.take(start).trimEnd() + "\n[The middle is left out.]\n" + text.takeLast(room - start - 30).trimStart()
    }
}
