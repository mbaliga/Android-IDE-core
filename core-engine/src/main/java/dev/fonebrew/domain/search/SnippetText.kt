package dev.fonebrew.domain.search

/**
 * A line or two of a message as it reads, without the marks that format it. A snippet is cut out of the
 * middle of something, so its marks rarely come in pairs and can't be drawn, only dropped.
 */
object SnippetText {
    private val LINK = Regex("!?\\[([^\\]]*)]\\([^)\\s]*\\)")
    private val MARKS = Regex("\\*\\*|__|~~|`+")
    private val LINE_START = Regex("(?m)^\\s*(#{1,6}|>)\\s+")
    private val SPACE = Regex("\\s+")

    fun clean(raw: String): String =
        raw.replace(LINK, "$1").replace(MARKS, "").replace(LINE_START, " ").replace(SPACE, " ").trim()
}
