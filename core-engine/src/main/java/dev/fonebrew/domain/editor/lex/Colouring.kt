// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.editor.lex

/** A stretch of a whole document, `[start, end)` in UTF-16 units, that is drawn unlike the plain text around it. */
data class Painted(val start: Int, val end: Int, val category: TokenCategory, val style: StyleHint)

/** What to paint in one version of a text. Offsets are the text's own: painting never adds or drops a character. */
class Coloured(val text: String, val runs: List<Painted>) {
    /**
     * The same paint on the text as it is [now], for the moment between a keystroke and the next reading of the
     * file: what stands before the edit stays, what stands after it moves along, and what the edit cut is let go.
     */
    fun carriedTo(now: String): Coloured {
        if (now == text) return this
        val most = minOf(text.length, now.length)
        var head = 0
        while (head < most && text[head] == now[head]) head++
        var tail = 0
        while (tail < most - head && text[text.length - 1 - tail] == now[now.length - 1 - tail]) tail++
        val cutEnd = text.length - tail
        val by = now.length - text.length
        return Coloured(now, runs.mapNotNull { r ->
            val start = if (r.start < head) r.start else if (r.start >= cutEnd) r.start + by else cutEnd + by
            val end = if (r.end <= head) r.end else if (r.end >= cutEnd) r.end + by else head
            if (end > start) r.copy(start = start, end = end) else null
        })
    }
}

/** Reads a document with its language's [LineLexer] and says what to paint. */
object Colouring {
    /** Past this the text stays plain: each keystroke lays the whole text out again, and paint makes that dearer. */
    const val MOST_CHARS = 60_000
    private const val MOST_RUNS = 8_000

    fun knows(language: Language): Boolean = language !== Languages.PLAIN
    fun tooLong(length: Int): Boolean = length > MOST_CHARS

    /** Null when there is nothing to paint: an unknown language, or a text too long to paint quickly. */
    fun of(text: String, language: Language): Coloured? {
        if (!knows(language) || tooLong(text.length)) return null
        val starts = ArrayList<Int>().apply { add(0); text.forEachIndexed { i, ch -> if (ch == '\n') add(i + 1) } }
        val source = object : LineSource {
            override val lineCount = starts.size
            override fun lineText(line: Int): String {
                val end = if (line + 1 < starts.size) starts[line + 1] - 1 else text.length
                return text.substring(starts[line], if (end > starts[line] && text[end - 1] == '\r') end - 1 else end)
            }
        }
        val lexer = IncrementalLexer(language.lexer).apply { reset(source) }
        val runs = ArrayList<Painted>()
        for (line in starts.indices) for (t in lexer.tokens(line)) {
            if (!shows(t)) continue
            val start = starts[line] + t.start; val end = starts[line] + t.end
            val last = runs.lastOrNull()
            // A comment or a string over several lines is one stretch; the line break between has nothing to paint.
            if (last != null && last.category == t.category && last.style == t.style && start - last.end <= 2 && text.substring(last.end, start).isBlank()) runs[runs.size - 1] = last.copy(end = end)
            else runs += Painted(start, end, t.category, t.style)
            if (runs.size > MOST_RUNS) return null
        }
        return Coloured(text, runs)
    }

    /** Names, operators and brackets read as they are; painting them would only add noise. */
    private fun shows(t: Token): Boolean = !t.style.isNone || when (t.category) {
        TokenCategory.PLAIN, TokenCategory.OPERATOR, TokenCategory.PUNCTUATION, TokenCategory.FUNCTION, TokenCategory.PROPERTY -> false
        else -> true
    }
}
