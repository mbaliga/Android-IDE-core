package dev.fonebrew.domain.docs

import dev.fonebrew.domain.loop.DocumentExtract

/** A web page or a book chapter, split at its own headings. */
object HtmlSections {
    // Private-use marks survive tag stripping and cannot appear in a page's text.
    private const val OPEN = '\uE000'
    private const val SHUT = '\uE001'
    private val HEADING = Regex("<h([1-4])\\b[^>]*>([\\s\\S]*?)</h\\1\\s*>", RegexOption.IGNORE_CASE)
    private val TITLE = Regex("<title\\b[^>]*>([\\s\\S]*?)</title\\s*>", RegexOption.IGNORE_CASE)
    private val HEAD = Regex("<head\\b[^>]*>[\\s\\S]*?</head\\s*>", RegexOption.IGNORE_CASE)
    private val TAGS = Regex("<[^>]*>")

    fun title(html: String): String? =
        TITLE.find(html)?.groupValues?.get(1)?.let { DocumentExtract.plainText(it) }?.replace(Regex("\\s+"), " ")?.trim()?.ifEmpty { null }

    fun read(html: String): List<DocSection> {
        val clean = html.replace(OPEN, ' ').replace(SHUT, ' ')
        val marked = HEADING.replace(HEAD.replace(clean, "")) { m ->
            "\n$OPEN${m.groupValues[2].replace(TAGS, " ").replace(Regex("\\s+"), " ").trim()}$SHUT\n"
        }
        val b = SectionBuilder()
        for (line in DocumentExtract.plainText(marked).lines()) {
            val t = line.trim()
            if (t.startsWith(OPEN)) {
                b.heading(t.substringAfter(OPEN).substringBefore(SHUT))
                b.paragraph(t.substringAfter(SHUT, ""))
            } else b.paragraph(t)
        }
        return b.build()
    }
}
