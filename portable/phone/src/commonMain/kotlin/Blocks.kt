// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

/** One piece of a reply, ready to lay out. [text] keeps its inline Markdown (bold, links, code), which iOS draws itself. */
class UiBlock(val id: Int, val kind: Kind, val text: String, val level: Int = 0, val language: String = "", val marker: String = "", val cells: List<List<String>> = emptyList(), val lines: List<UiDiffLine> = emptyList()) {
    enum class Kind { PARAGRAPH, HEADING, BULLET, QUOTE, CODE, DIFF, TABLE, RULE }
}

/** [sign] is "+", "-" or " ": what a line of a change is, in a character as well as a colour. */
class UiDiffLine(val sign: String, val text: String)

/** Splits Markdown into blocks. A reply still being written may end in the middle of anything, so an open fence is code to its end. */
object Blocks {
    private val FENCE = Regex("^ {0,3}(`{3,}|~{3,})\\s*([^`]*)$")
    private val HEADING = Regex("^ {0,3}(#{1,6})\\s+(.*?)\\s*#*$")
    private val ITEM = Regex("^(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)$")
    private val RULE = Regex("^ {0,3}([-*_])(\\s*\\1){2,}\\s*$")
    private val TABLE_RULE = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

    fun of(markdown: String): List<UiBlock> {
        val out = ArrayList<UiBlock>(); val para = ArrayList<String>()
        fun add(kind: UiBlock.Kind, text: String, level: Int = 0, language: String = "", marker: String = "", cells: List<List<String>> = emptyList(), lines: List<UiDiffLine> = emptyList()) {
            out += UiBlock(out.size, kind, text, level, language, marker, cells, lines)
        }
        fun close() { if (para.isNotEmpty()) { add(UiBlock.Kind.PARAGRAPH, para.joinToString("\n")); para.clear() } }
        val lines = markdown.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val fence = FENCE.matchEntire(line)
            if (fence != null) {
                close()
                val mark = fence.groupValues[1]; val language = fence.groupValues[2].trim().substringBefore(' ').lowercase()
                val body = ArrayList<String>(); i++
                while (i < lines.size && !(lines[i].trim().length >= mark.length && lines[i].trim().all { it == mark[0] })) { body += lines[i]; i++ }
                i++
                val text = body.joinToString("\n")
                if (language == "diff" || language == "patch") add(UiBlock.Kind.DIFF, text, language = language, lines = diff(text)) else add(UiBlock.Kind.CODE, text, language = language)
                continue
            }
            val heading = HEADING.matchEntire(line)
            val item = ITEM.matchEntire(line)
            when {
                line.isBlank() -> close()
                heading != null -> { close(); add(UiBlock.Kind.HEADING, heading.groupValues[2], level = heading.groupValues[1].length) }
                RULE.matches(line) -> { close(); add(UiBlock.Kind.RULE, "") }
                item != null -> {
                    close()
                    val mark = item.groupValues[2]
                    add(UiBlock.Kind.BULLET, item.groupValues[3], level = (item.groupValues[1].replace("\t", "  ").length / 2).coerceAtMost(4), marker = if (mark[0].isDigit()) mark.dropLast(1) + "." else "•")
                }
                line.trimStart().startsWith(">") -> {
                    close(); val quote = ArrayList<String>()
                    while (i < lines.size && lines[i].trimStart().startsWith(">")) { quote += lines[i].trimStart().drop(1).removePrefix(" "); i++ }
                    add(UiBlock.Kind.QUOTE, quote.joinToString("\n")); continue
                }
                '|' in line && i + 1 < lines.size && '-' in lines[i + 1] && TABLE_RULE.matches(lines[i + 1]) -> {
                    close(); val rows = arrayListOf(cells(line)); i += 2
                    while (i < lines.size && '|' in lines[i] && lines[i].isNotBlank()) { rows += cells(lines[i]); i++ }
                    val wide = rows.maxOf { it.size }
                    add(UiBlock.Kind.TABLE, "", cells = rows.map { r -> r + List(wide - r.size) { "" } }); continue
                }
                // A line under a list item, set in, still belongs to it.
                line.startsWith("  ") && para.isEmpty() && out.lastOrNull()?.kind == UiBlock.Kind.BULLET -> {
                    val last = out.removeAt(out.size - 1)
                    out += UiBlock(last.id, last.kind, last.text + "\n" + line.trim(), last.level, marker = last.marker)
                }
                else -> para += line.trimEnd()
            }
            i++
        }
        close()
        return out
    }

    fun diff(text: String): List<UiDiffLine> = text.split('\n').filterNot { it.startsWith("diff ") || it.startsWith("index ") || it.startsWith("--- ") || it.startsWith("+++ ") || it.startsWith("\\ No newline") }.map {
        when { it.startsWith("+") -> UiDiffLine("+", it.drop(1)); it.startsWith("-") -> UiDiffLine("-", it.drop(1)); it.startsWith("@@") -> UiDiffLine("@", it); else -> UiDiffLine(" ", it.removePrefix(" ")) }
    }

    private fun cells(line: String): List<String> = line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }
}
