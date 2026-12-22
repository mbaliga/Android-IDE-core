package dev.fonebrew.domain.agent

/**
 * A small model sometimes gets caught saying one thing over and over, and would go on until it runs out of
 * room, which on a phone is minutes. This sees it, so that the turn can be ended there.
 */
object RunOn {
    private const val LONGEST_PIECE = 1_200
    private const val SHORT = 160
    /** A short piece can rightly stand in code several times over; a whole paragraph or function can't. */
    private const val TIMES = 6
    private const val TIMES_LONG = 3
    private const val AT_LEAST = 600

    /** Where [text] stops being worth keeping, just after the piece was said once; -1 while it isn't repeating itself. */
    fun from(text: CharSequence): Int {
        val end = text.length
        if (end < AT_LEAST) return -1
        for (piece in 1..minOf(LONGEST_PIECE, end / TIMES_LONG)) {
            var i = end - 1
            while (i >= piece && text[i] == text[i - piece]) i--
            val start = i - piece + 1 // the first letter of the first time it was said
            if (end - start >= maxOf(AT_LEAST, piece * if (piece <= SHORT) TIMES else TIMES_LONG)) return start + piece
        }
        return -1
    }
}
