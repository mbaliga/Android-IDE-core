// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import org.json.JSONArray

/**
 * An answer's Markdown as plain blocks for app/qml/rooms/Blocks.qml. A run of words becomes Qt's small
 * rich text, made here from escaped characters, so nothing a model or a page wrote can bring its own tags.
 */
object Words {
    fun blocks(markdown: String): JSONArray {
        val out = JSONArray()
        val lines = markdown.replace("\r\n", "\n").split('\n')
        var i = 0
        val para = ArrayList<String>()
        fun flush() { if (para.isNotEmpty()) { out.put(obj("k" to "p", "h" to rich(para.joinToString("\n")))); para.clear() } }
        while (i < lines.size) {
            val line = lines[i]
            val bare = line.trim()
            val fence = FENCE.matchEntire(line)
            when {
                fence != null -> {
                    flush()
                    val mark = fence.groupValues[1]
                    val body = ArrayList<String>()
                    i++
                    while (i < lines.size && !(lines[i].trim().let { it.length >= mark.length && it.all { c -> c == mark[0] } })) body += lines[i++]
                    out.put(obj("k" to "code", "lang" to fence.groupValues[2].trim().substringBefore(' '), "text" to body.joinToString("\n")))
                }
                bare.isEmpty() -> flush()
                RULE.matches(bare) -> { flush(); out.put(obj("k" to "rule")) }
                HEAD.matchEntire(bare) != null -> {
                    flush()
                    val m = HEAD.matchEntire(bare)!!
                    out.put(obj("k" to "head", "deep" to m.groupValues[1].length, "h" to rich(m.groupValues[2].trimEnd('#', ' '))))
                }
                bare.startsWith(">") -> {
                    flush()
                    val said = ArrayList<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) said += lines[i++].trim().removePrefix(">").trim()
                    i--
                    out.put(obj("k" to "quote", "h" to rich(said.joinToString("\n"))))
                }
                ITEM.matchEntire(line) != null -> {
                    flush()
                    val m = ITEM.matchEntire(line)!!
                    val (space, mark, words) = m.destructured
                    val said = arrayListOf(words)
                    // A line that carries on below its item belongs to it.
                    while (i + 1 < lines.size && lines[i + 1].isNotBlank() && lines[i + 1].startsWith("  ") && ITEM.matchEntire(lines[i + 1]) == null && FENCE.matchEntire(lines[i + 1]) == null) said += lines[++i].trim()
                    val text = said.joinToString("\n")
                    val tick = TICK.matchEntire(text)
                    out.put(
                        obj(
                            "k" to "item", "deep" to (space.replace("\t", "    ").length / 2).coerceAtMost(4),
                            "mark" to when { tick != null -> if (tick.groupValues[1].isBlank()) "○" else "✓"; mark[0].isDigit() -> mark.dropLast(1) + "."; else -> "•" },
                            "h" to rich(tick?.groupValues?.get(2) ?: text),
                        ),
                    )
                }
                bare.startsWith("|") && i + 1 < lines.size && SEPARATOR.matches(lines[i + 1].trim()) -> {
                    flush()
                    val rows = arrayListOf(cells(bare))
                    i += 2
                    while (i < lines.size && lines[i].trim().startsWith("|")) rows += cells(lines[i++].trim())
                    i--
                    val wide = rows.first().size
                    out.put(obj("k" to "table", "rows" to rows.map { r -> List(wide) { r.getOrElse(it) { "" } } }))
                }
                else -> para += line.trimEnd()
            }
            i++
        }
        flush()
        return out
    }

    fun escape(s: String): String = buildString(s.length + 16) {
        for (c in s) when (c) { '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); else -> append(c) }
    }

    /** Bold, italic, struck, code and web links. Everything else is the characters themselves. */
    fun rich(text: String): String {
        // Code first, put aside, so the marks inside it stay as they are.
        val kept = ArrayList<String>()
        fun keep(html: String): String { kept += html; return "\u0001${kept.size - 1}\u0002" }
        var s = text.replace("\u0001", "").replace("\u0002", "")
        s = CODE.replace(s) { keep("<font face=\"monospace\">${escape(it.groupValues[2].trim())}</font>") }
        s = LINK.replace(s) { m ->
            val (words, to) = m.destructured
            if (WEB.matches(to)) keep("<a href=\"${escape(to)}\">") + words + keep("</a>") else "$words ($to)"
        }
        s = BARE.replace(s) { m -> val to = m.value.trimEnd('.', ',', ')', ';'); keep("<a href=\"${escape(to)}\">${escape(to)}</a>") + m.value.drop(to.length) }
        s = escape(s)
        s = BOLD.replace(s) { "<b>${it.groupValues[2]}</b>" }
        s = ITALIC.replace(s) { "<i>${it.groupValues[2]}</i>" }
        s = STRUCK.replace(s) { "<s>${it.groupValues[1]}</s>" }
        s = s.replace("\n", "<br>")
        repeat(2) { s = KEPT.replace(s) { kept[it.groupValues[1].toInt()] } }
        return s
    }

    /** The words alone, for a line in a list. */
    fun plain(text: String, most: Int = 160): String = text.lineSequence().map { it.trim().trimStart('#', '>', '-', '*', ' ') }
        .filter { it.isNotEmpty() && !it.startsWith("```") }.joinToString(" ").replace("**", "").replace("`", "").let { if (it.length <= most) it else it.take(most - 1).trimEnd() + "…" }

    private fun cells(row: String): List<String> = row.trim().removePrefix("|").removeSuffix("|").split(Regex("(?<!\\\\)\\|")).map { rich(it.trim().replace("\\|", "|")) }

    private val FENCE = Regex("^\\s{0,3}(`{3,}|~{3,})([^`]*)$")
    private val RULE = Regex("^([-*_])( ?\\1){2,}$")
    private val HEAD = Regex("^(#{1,6})\\s+(.*)$")
    private val ITEM = Regex("^(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)$")
    private val TICK = Regex("^\\[([ xX])]\\s+(.*)$", RegexOption.DOT_MATCHES_ALL)
    private val SEPARATOR = Regex("^\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?$")
    private val CODE = Regex("(`+)(.+?)\\1(?!`)")
    private val LINK = Regex("!?\\[([^\\]\\n]+)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)")
    private val WEB = Regex("https?://\\S+")
    private val BARE = Regex("(?<![\\w\"'>=(])https?://[^\\s<>\"\u0001\u0002]+")
    private val BOLD = Regex("(\\*\\*|__)(?=\\S)(.+?)(?<=\\S)\\1")
    private val ITALIC = Regex("(?<![\\w*_])([*_])(?=[^\\s*_])([^*_\\n]*?[^\\s*_])\\1(?![\\w*_])")
    private val STRUCK = Regex("~~(?=\\S)(.+?)(?<=\\S)~~")
    private val KEPT = Regex("\u0001(\\d+)\u0002")
}
