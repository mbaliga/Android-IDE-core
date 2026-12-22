// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.docs

/** The front of a document, as much as a model has room for: [read] of its [total] places. */
data class DocumentExcerpt(val text: String, val read: Int, val total: Int) {
    val whole: Boolean get() = read == total

    companion object {
        /** The places of [document] in order, until the next one would take more than [tokens]. A first place too long by itself is cut. */
        fun of(document: ReadDocument, tokens: Int): DocumentExcerpt {
            val out = StringBuilder()
            var used = 0
            var read = 0
            val places = document.sections.filter { it.text.isNotBlank() }
            for (s in places) {
                val text = s.text.trim()
                val label = s.label.trim()
                val block = if (label.isEmpty() || text.startsWith(label)) text else "$label\n$text"
                val size = roughTokens(block)
                if (used + size > tokens) break
                if (out.isNotEmpty()) out.append("\n\n")
                out.append(block)
                used += size
                read++
            }
            if (read == 0 && places.isNotEmpty()) return DocumentExcerpt(cut(places.first().text.trim(), tokens), 0, places.size)
            return DocumentExcerpt(out.toString(), read, places.size)
        }

        /** [text] shortened to about [tokens], at the end of a word. */
        fun cut(text: String, tokens: Int): String {
            if (roughTokens(text) <= tokens) return text
            var low = 0
            var high = text.length
            while (low < high) {
                val mid = (low + high + 1) / 2
                if (roughTokens(text.substring(0, mid)) <= tokens) low = mid else high = mid - 1
            }
            val end = text.lastIndexOfAny(charArrayOf(' ', '\n', '\t'), low)
            return text.substring(0, if (end > low / 2) end else low).trimEnd()
        }
    }
}
