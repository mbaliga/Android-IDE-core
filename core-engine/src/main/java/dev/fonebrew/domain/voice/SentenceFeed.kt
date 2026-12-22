package dev.fonebrew.domain.voice

import dev.fonebrew.domain.markdown.SpeechText
import dev.fonebrew.domain.text.Thinking

/**
 * Cuts a reply into sentences while it is still being written, so speaking starts at the first full
 * stop and not at the end. Reasoning is never spoken; a code block is announced once, not read out.
 */
class SentenceFeed {
    private var taken = 0

    /** The sentences that became complete since the last call. [text] is the whole reply so far. */
    fun more(text: String, finished: Boolean): List<String> {
        val split = Thinking.split(text)
        if (split.open) return emptyList()
        val answer = split.answer
        if (answer.length < taken) taken = 0 // a new reply under the same feed
        val out = ArrayList<String>()
        while (taken < answer.length) {
            val end = boundary(answer, taken) ?: if (finished) answer.length else break
            val said = SpeechText.plain(answer.substring(taken, end))
            if (said.any(Char::isLetterOrDigit)) out += said
            taken = end
        }
        return out
    }

    /** Where the sentence starting at [from] ends, or null while it might still go on. */
    private fun boundary(s: String, from: Int): Int? {
        var i = from
        while (i < s.length && s[i].isWhitespace()) i++
        if (s.startsWith("```", i)) {
            val close = s.indexOf("\n```", i + 3)
            if (close < 0) return null
            val end = s.indexOf('\n', close + 1)
            return if (end < 0) null else end + 1
        }
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\n') return i + 1
            if (ch in WIDE_STOPS) return i + 1
            if (ch in STOPS) {
                var j = i + 1
                while (j < s.length && s[j] in CLOSERS) j++
                // The next character decides: "3.5" and "example.com" go on, "Done. Next" does not.
                if (j >= s.length) return null
                if (s[j].isWhitespace() && !abbreviation(s, from, i)) return j + 1
                i = j
                continue
            }
            i++
        }
        return null
    }

    private fun abbreviation(s: String, from: Int, dot: Int): Boolean {
        if (s[dot] != '.') return false
        val word = s.substring(from, dot).takeLastWhile { !it.isWhitespace() }.trimStart('(', '"', '*', '_')
        // "2." at the start of a line is a list number, "J." an initial.
        return word.lowercase() in SHORT || (word.length == 1 && word[0].isUpperCase()) || (word.isNotEmpty() && word.all(Char::isDigit) && s.substring(from, dot).trim() == word)
    }

    private companion object {
        val STOPS = setOf('.', '!', '?')
        /** Stops that need no space after them: Hindi, Chinese, Japanese, Urdu. */
        val WIDE_STOPS = setOf('\u0964', '\u3002', '\uFF01', '\uFF1F', '\u06D4')
        val CLOSERS = setOf('"', '\'', ')', '*', '_', '\u201D', '\u2019', ']')
        val SHORT = setOf("mr", "mrs", "ms", "dr", "st", "vs", "e.g", "i.e", "etc", "no", "fig", "approx")
    }
}
