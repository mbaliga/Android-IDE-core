package dev.fonebrew.domain.docs

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Turns text that has no pages into places you can point at. */
object TextSplit {
    /** About a page of prose: long enough to follow, short enough to find something on. */
    const val PART_WORDS = 400
    private const val ROWS_PER_BLOCK = 40

    data class Row(val number: Int, val cells: List<String>)

    /**
     * Gives every section a name and breaks up the ones too long to be a place. With no headings at
     * all the pieces are "Part 1", "Part 2"; under a heading they are "Setup, part 2".
     */
    fun nameParts(sections: List<DocSection>): List<DocSection> {
        val named = sections.any { it.label.isNotBlank() }
        val out = ArrayList<DocSection>()
        var unnamed = 0
        for (s in sections) {
            val pieces = splitProse(s.text)
            pieces.forEachIndexed { i, piece ->
                val label = when {
                    s.label.isBlank() && named && out.isEmpty() -> "Opening"
                    s.label.isBlank() -> "Part ${++unnamed}"
                    pieces.size == 1 || i == 0 -> s.label
                    else -> "${s.label}, part ${i + 1}"
                }
                out += DocSection(label, piece)
            }
        }
        return out
    }

    /** Cuts at paragraph ends, and inside a paragraph only when it alone is longer than a part. */
    fun splitProse(text: String, max: Int = PART_WORDS): List<String> {
        if (ReadDocument.countWords(text) <= max * 3 / 2) return listOf(text.trim()).filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var words = 0
        fun flush() { if (cur.isNotBlank()) out += cur.toString().trim(); cur.setLength(0); words = 0 }
        for (para in text.split('\n')) {
            val n = ReadDocument.countWords(para)
            if (n > max * 3 / 2) {
                flush()
                para.trim().split(Regex("\\s+")).chunked(max).forEach { out += it.joinToString(" ") }
                continue
            }
            if (words > 0 && words + n > max) flush()
            cur.append(para).append('\n')
            words += n
        }
        flush()
        return out
    }

    /** Rows in blocks, the first row on top of each so a block means something by itself. */
    fun rows(sheet: String, rows: List<Row>): List<DocSection> {
        if (rows.isEmpty()) return emptyList()
        fun line(r: Row) = r.cells.joinToString(" | ")
        if (rows.size <= ROWS_PER_BLOCK + 1) return listOf(DocSection(sheet, rows.joinToString("\n", transform = ::line)))
        val head = line(rows.first())
        return rows.drop(1).chunked(ROWS_PER_BLOCK).map { block ->
            DocSection("$sheet, rows ${block.first().number} to ${block.last().number}", (listOf(head) + block.map(::line)).joinToString("\n"))
        }
    }

    /** Markdown and plain text: headings where it has them, printed pages where it has those. */
    fun plain(text: String, markdown: Boolean): List<DocSection> {
        if (text.contains('\u000C')) {
            return text.split('\u000C').mapIndexedNotNull { i, p -> if (p.isBlank()) null else DocSection("Page ${i + 1}", p.trim()) }
        }
        if (!markdown) return nameParts(listOf(DocSection("", text)))
        val b = SectionBuilder()
        var fence = false
        val para = StringBuilder()
        fun flush() { b.paragraph(para.toString()); para.setLength(0) }
        for (line in text.lines()) {
            if (line.trimStart().startsWith("```")) fence = !fence
            val h = if (fence) null else HEADING.matchEntire(line)
            if (h != null) { flush(); b.heading(h.groupValues[1].trim().trim('*', '_', '`').trim()) } else para.append(line).append('\n')
        }
        flush()
        return b.build()
    }

    fun csv(name: String, text: String): List<DocSection> {
        val first = text.lineSequence().firstOrNull().orEmpty()
        val sep = listOf(',', '\t', ';', '|').maxBy { s -> first.count { it == s } }
        val rows = ArrayList<Row>()
        var cells = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { cells.add(cell.toString().replace('\n', ' ').trim()); cell.setLength(0) }
        fun endRow() {
            endCell()
            if (cells.any { it.isNotEmpty() }) rows += Row(rows.size + 1, cells)
            cells = ArrayList()
        }
        while (i < text.length) {
            val ch = text[i]
            when {
                quoted && ch == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                ch == '"' && (quoted || cell.isBlank()) -> quoted = !quoted
                quoted -> cell.append(ch)
                ch == sep -> endCell()
                ch == '\n' -> endRow()
                ch != '\r' -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || cells.isNotEmpty()) endRow()
        return rows(name, rows)
    }

    fun code(text: String): List<DocSection> {
        val lines = text.trimEnd().lines()
        if (lines.size <= 120) return listOf(DocSection("Lines 1 to ${lines.size}", text.trimEnd()))
        return lines.chunked(80).mapIndexedNotNull { i, block ->
            if (block.all { it.isBlank() }) null else DocSection("Lines ${i * 80 + 1} to ${i * 80 + block.size}", block.joinToString("\n"))
        }
    }

    /** Bytes to text: a byte order mark if there is one, then UTF-8, then the old Windows default. */
    fun decode(bytes: ByteArray): String {
        fun b(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
        if (b(0) == 0xEF && b(1) == 0xBB && b(2) == 0xBF) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (b(0) == 0xFF && b(1) == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (b(0) == 0xFE && b(1) == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
    }

    /** Whether bytes that nothing else recognised are text at all. */
    fun looksLikeText(text: String): Boolean {
        val sample = text.take(8000)
        if (sample.isBlank()) return false
        val odd = sample.count { it == '\uFFFD' || (it.code < 32 && it !in "\n\r\t\u000C") }
        return odd * 200 <= sample.length
    }

    private val HEADING = Regex("\\s{0,3}#{1,6}\\s+(.+?)\\s*#*\\s*")
}
