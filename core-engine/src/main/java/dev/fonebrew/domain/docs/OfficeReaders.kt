package dev.fonebrew.domain.docs

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import dev.fonebrew.domain.docs.DocPackage.Companion.attr
import dev.fonebrew.domain.docs.DocPackage.Companion.tag

/** Gathers prose under the heading above it. A document with no headings comes back as one run. */
internal class SectionBuilder {
    private val out = ArrayList<DocSection>()
    private var label = ""
    private val body = StringBuilder()

    fun heading(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        // A heading straight after another heading is a chapter over its first part.
        if (body.isBlank() && label.isNotEmpty()) { label = "$label: $t"; return }
        flush()
        label = t
    }

    fun paragraph(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        if (body.isNotEmpty()) body.append('\n')
        body.append(t)
    }

    private fun flush() {
        if (body.isNotBlank()) out += DocSection(label.take(MAX_LABEL), body.toString())
        body.setLength(0)
    }

    fun build(): List<DocSection> {
        flush()
        // A heading at the very end with nothing under it is still something the document says.
        if (out.isEmpty() && label.isNotEmpty()) out += DocSection("", label)
        return TextSplit.nameParts(out)
    }

    private companion object { const val MAX_LABEL = 90 }
}

/** Word (.docx): headings become the places, tables become rows of cells. */
internal object WordReader {
    fun read(pkg: DocPackage): List<DocSection> {
        val headingStyles = headingStyles(pkg)
        val b = SectionBuilder()
        val ok = pkg.parse("word/document.xml", object : DefaultHandler() {
            val para = StringBuilder()
            val row = ArrayList<String>()
            val cell = StringBuilder()
            var tables = 0
            var fallback = 0
            var inText = false
            var heading = false

            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                when (tag(q)) {
                    "Fallback" -> fallback++
                    "p" -> { if (tables == 0) para.setLength(0); heading = false }
                    "pStyle" -> heading = attr(a, "val") in headingStyles
                    "outlineLvl" -> if ((attr(a, "val")?.toIntOrNull() ?: 9) < 9) heading = true
                    "t" -> inText = true
                    "tab" -> if (fallback == 0) sink().append('\t')
                    "br", "cr" -> if (fallback == 0) sink().append('\n')
                    "tbl" -> tables++
                    "tr" -> if (tables == 1) row.clear()
                    "tc" -> if (tables == 1) cell.setLength(0)
                }
            }

            fun sink() = if (tables > 0) cell else para

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inText && fallback == 0) sink().append(ch, start, length)
            }

            override fun endElement(uri: String?, local: String?, q: String) {
                when (tag(q)) {
                    "Fallback" -> fallback--
                    "t" -> inText = false
                    "p" -> when {
                        tables > 0 -> cell.append(' ')
                        heading -> b.heading(para.toString().replace('\n', ' '))
                        else -> b.paragraph(para.toString())
                    }
                    "tc" -> if (tables == 1) row += cell.toString().trim()
                    "tr" -> if (tables == 1) b.paragraph(row.joinToString(" | "))
                    "tbl" -> tables--
                }
            }
        })
        if (!ok) throw UnreadableDocument("That Word file has no document inside it.")
        return b.build()
    }

    /** Style ids that mean a heading, whatever language Word was running in. */
    private fun headingStyles(pkg: DocPackage): Set<String> {
        val out = HashSet<String>()
        pkg.parse("word/styles.xml", object : DefaultHandler() {
            var id: String? = null
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                when (tag(q)) {
                    "style" -> id = attr(a, "styleId")
                    "name" -> {
                        val n = attr(a, "val")?.lowercase().orEmpty()
                        if (n.startsWith("heading") || n == "title") id?.let(out::add)
                    }
                }
            }
        })
        return out + listOf("Title", "Heading1", "Heading2", "Heading3")
    }
}

/** PowerPoint (.pptx): one place per slide, in the order they are shown, with speaker notes. */
internal object SlidesReader {
    fun read(pkg: DocPackage): Pair<List<DocSection>, Int> {
        val order = ArrayList<String>()
        val rels = pkg.relationships("ppt/presentation.xml")
        pkg.parse("ppt/presentation.xml", object : DefaultHandler() {
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                if (tag(q) != "sldId") return
                // Both a bare `id` and `r:id` are present; the relationship one is prefixed.
                for (i in 0 until a.length) if (a.getQName(i).endsWith(":id")) rels[a.getValue(i)]?.let(order::add)
            }
        })
        if (order.isEmpty()) {
            order += pkg.names.filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }
                .sortedBy { it.filter(Char::isDigit).toInt() }
        }
        if (order.isEmpty()) throw UnreadableDocument("That presentation has no slides inside it.")
        val sections = order.mapIndexedNotNull { i, part ->
            val text = text(pkg, part)
            val notes = pkg.relationships(part).values.firstOrNull { it.contains("notesSlide") }?.let { text(pkg, it) }.orEmpty()
                .lines().filterNot { it.trim().all(Char::isDigit) }.joinToString("\n").trim()
            val all = listOf(text, if (notes.isEmpty()) "" else "Notes: $notes").filter { it.isNotBlank() }.joinToString("\n")
            if (all.isBlank()) null else DocSection("Slide ${i + 1}", all)
        }
        return sections to order.size
    }

    private fun text(pkg: DocPackage, part: String): String {
        val out = StringBuilder()
        pkg.parse(part, object : DefaultHandler() {
            var inText = false
            var fallback = 0
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                when (tag(q)) {
                    "Fallback" -> fallback++
                    "t" -> inText = true
                    "br" -> out.append('\n')
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inText && fallback == 0) out.append(ch, start, length)
            }
            override fun endElement(uri: String?, local: String?, q: String) {
                when (tag(q)) {
                    "Fallback" -> fallback--
                    "t" -> inText = false
                    "p" -> out.append('\n')
                }
            }
        })
        return out.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }
}

/** Excel (.xlsx): each sheet in blocks of rows, every block repeating the top row so it reads alone. */
internal object SheetReader {
    fun read(pkg: DocPackage): Pair<List<DocSection>, Int> {
        val shared = sharedStrings(pkg)
        val dates = dateStyles(pkg)
        val rels = pkg.relationships("xl/workbook.xml")
        val sheets = ArrayList<Pair<String, String>>()
        pkg.parse("xl/workbook.xml", object : DefaultHandler() {
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                if (tag(q) != "sheet") return
                val id = (0 until a.length).firstOrNull { a.getQName(it).endsWith(":id") }?.let(a::getValue)
                rels[id]?.let { sheets += (a.getValue("name") ?: "Sheet") to it }
            }
        })
        if (sheets.isEmpty()) throw UnreadableDocument("That spreadsheet has no sheets inside it.")
        return sheets.flatMap { (name, part) -> TextSplit.rows(name, rows(pkg, part, shared, dates)) } to sheets.size
    }

    private fun sharedStrings(pkg: DocPackage): List<String> {
        val out = ArrayList<String>()
        pkg.parse("xl/sharedStrings.xml", object : DefaultHandler() {
            val sb = StringBuilder()
            var inText = false
            var phonetic = 0
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                when (tag(q)) { "si" -> sb.setLength(0); "t" -> inText = true; "rPh" -> phonetic++ }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (inText && phonetic == 0) sb.append(ch, start, length) }
            override fun endElement(uri: String?, local: String?, q: String) {
                when (tag(q)) { "si" -> out += sb.toString(); "t" -> inText = false; "rPh" -> phonetic-- }
            }
        })
        return out
    }

    /** Which cell styles show a number as a date: a date is otherwise a count of days. */
    private fun dateStyles(pkg: DocPackage): Set<Int> {
        val custom = HashSet<Int>()
        val out = HashSet<Int>()
        pkg.parse("xl/styles.xml", object : DefaultHandler() {
            var inCells = false
            var index = 0
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                when (tag(q)) {
                    "numFmt" -> {
                        val code = a.getValue("formatCode").orEmpty().lowercase().replace(Regex("\"[^\"]*\"|\\[[^]]*]|\\\\."), "")
                        if (code.contains('y') || (code.contains('d') && code.contains('m'))) a.getValue("numFmtId")?.toIntOrNull()?.let(custom::add)
                    }
                    "cellXfs" -> { inCells = true; index = 0 }
                    "xf" -> if (inCells) {
                        val f = a.getValue("numFmtId")?.toIntOrNull() ?: 0
                        if (f in 14..17 || f == 22 || f in custom) out += index
                        index++
                    }
                }
            }
            override fun endElement(uri: String?, local: String?, q: String) { if (tag(q) == "cellXfs") inCells = false }
        })
        return out
    }

    private fun rows(pkg: DocPackage, part: String, shared: List<String>, dates: Set<Int>): List<TextSplit.Row> {
        val out = ArrayList<TextSplit.Row>()
        pkg.parse(part, object : DefaultHandler() {
            var number = 0
            var cells = java.util.TreeMap<Int, String>()
            var type: String? = null
            var style = 0
            var column = -1
            val value = StringBuilder()
            var reading = false
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                when (tag(q)) {
                    "row" -> { number = a.getValue("r")?.toIntOrNull() ?: (number + 1); cells = java.util.TreeMap(); column = -1 }
                    "c" -> {
                        column = a.getValue("r")?.let(::columnOf) ?: (column + 1)
                        type = a.getValue("t"); style = a.getValue("s")?.toIntOrNull() ?: 0; value.setLength(0)
                    }
                    "v", "t" -> reading = true
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (reading) value.append(ch, start, length) }
            override fun endElement(uri: String?, local: String?, q: String) {
                when (tag(q)) {
                    "v", "t" -> reading = false
                    "c" -> {
                        val raw = value.toString()
                        val shown = when {
                            raw.isEmpty() -> ""
                            type == "s" -> raw.trim().toIntOrNull()?.let(shared::getOrNull).orEmpty()
                            type == "b" -> if (raw == "1") "yes" else "no"
                            type == null || type == "n" -> number(raw, style in dates)
                            else -> raw
                        }
                        if (shown.isNotBlank()) cells[column] = shown.replace('\n', ' ').trim()
                    }
                    "row" -> if (cells.isNotEmpty()) out += TextSplit.Row(number, (0..cells.lastKey()).map { cells[it].orEmpty() })
                }
            }
        })
        return out
    }

    private fun columnOf(ref: String): Int {
        var n = 0
        for (ch in ref) if (ch in 'A'..'Z') n = n * 26 + (ch - 'A' + 1) else break
        return n - 1
    }

    internal fun number(raw: String, date: Boolean): String {
        val d = raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: return raw
        if (date && d >= 1 && d < 2_958_466) {
            // Day 60 is a 29 February 1900 that never was, so the count starts a day early after it.
            val day = java.time.LocalDate.of(1899, 12, 30).plusDays(d.toLong())
            val minutes = Math.round((d - Math.floor(d)) * 24 * 60)
            return if (minutes in 1..1439) "$day %02d:%02d".format(minutes / 60, minutes % 60) else day.toString()
        }
        // 0.30000000000000004 is how the file stores 0.3; fifteen digits is all Excel means.
        return java.math.BigDecimal(d).round(java.math.MathContext(15)).stripTrailingZeros().toPlainString()
    }
}

/** OpenDocument text, slides and sheets (.odt, .odp, .ods): one format, three shapes. */
internal object OpenDocumentReader {
    fun read(pkg: DocPackage): ReadShape {
        val prose = SectionBuilder()
        val slides = ArrayList<StringBuilder>()
        val sheets = ArrayList<Pair<String, MutableList<TextSplit.Row>>>()
        var shape = DocKind.WORD
        val ok = pkg.parse("content.xml", object : DefaultHandler() {
            val text = StringBuilder()
            var depth = 0
            var notes = 0
            var tables = 0
            var row = ArrayList<String>()
            var rowNumber = 0
            var rowRepeat = 1
            var cellRepeat = 1
            val cell = StringBuilder()

            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                when (q) {
                    "office:presentation" -> shape = DocKind.SLIDES
                    "office:spreadsheet" -> shape = DocKind.SHEET
                    "draw:page" -> slides += StringBuilder()
                    "table:table" -> {
                        tables++
                        if (shape == DocKind.SHEET) { sheets += (a.getValue("table:name") ?: "Sheet") to ArrayList(); rowNumber = 0 }
                    }
                    "table:table-row" -> { row = ArrayList(); rowRepeat = a.getValue("table:number-rows-repeated")?.toIntOrNull() ?: 1 }
                    "table:table-cell", "table:covered-table-cell" -> {
                        cell.setLength(0); cellRepeat = a.getValue("table:number-columns-repeated")?.toIntOrNull() ?: 1
                    }
                    "text:p", "text:h" -> { if (depth == 0) text.setLength(0); depth++ }
                    "text:s" -> repeat(a.getValue("text:c")?.toIntOrNull()?.coerceIn(1, 200) ?: 1) { text.append(' ') }
                    "text:tab" -> text.append('\t')
                    "text:line-break" -> text.append('\n')
                    "text:tracked-changes", "office:annotation" -> notes++
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (depth > 0 && notes == 0) text.append(ch, start, length)
            }

            override fun endElement(uri: String?, local: String?, q: String) {
                when (q) {
                    "text:tracked-changes", "office:annotation" -> notes--
                    "text:p", "text:h" -> {
                        depth--
                        if (depth == 0 && notes == 0) {
                            val t = text.toString()
                            when {
                                tables > 0 -> cell.append(t.trim()).append(' ')
                                shape == DocKind.SLIDES -> if (t.isNotBlank()) slides.lastOrNull()?.append(t.trim())?.append('\n')
                                q == "text:h" -> prose.heading(t)
                                else -> prose.paragraph(t)
                            }
                        }
                    }
                    "table:table-cell", "table:covered-table-cell" -> {
                        val t = cell.toString().replace('\n', ' ').trim()
                        // Trailing blanks are stored as one cell repeated a thousand times.
                        repeat(if (t.isEmpty()) minOf(cellRepeat, 50) else minOf(cellRepeat, 1000)) { row.add(t) }
                    }
                    "table:table-row" -> {
                        val cells = row.dropLastWhile { it.isEmpty() }
                        when (shape) {
                            DocKind.SHEET -> {
                                if (cells.isNotEmpty()) sheets.lastOrNull()?.second?.add(TextSplit.Row(rowNumber + 1, cells))
                                rowNumber += rowRepeat
                            }
                            DocKind.SLIDES -> if (cells.isNotEmpty()) slides.lastOrNull()?.append(cells.joinToString(" | "))?.append('\n')
                            else -> prose.paragraph(cells.joinToString(" | "))
                        }
                    }
                    "table:table" -> tables--
                }
            }
        })
        if (!ok) throw UnreadableDocument("That file has no document inside it.")
        return when (shape) {
            DocKind.SLIDES -> ReadShape(shape, slides.mapIndexedNotNull { i, s -> if (s.isBlank()) null else DocSection("Slide ${i + 1}", s.toString().trim()) }, slides.size)
            DocKind.SHEET -> ReadShape(shape, sheets.flatMap { TextSplit.rows(it.first, it.second) }, sheets.size)
            else -> prose.build().let { ReadShape(DocKind.WORD, it, it.size) }
        }
    }
}

internal data class ReadShape(val kind: DocKind, val sections: List<DocSection>, val units: Int, val title: String? = null)

/** EPUB: the chapters in reading order. */
internal object BookReader {
    fun read(pkg: DocPackage): ReadShape {
        if (pkg.has("META-INF/encryption.xml") && pkg.has("META-INF/rights.xml")) {
            throw UnreadableDocument("That book is locked by the shop it came from, so it can't be read here.")
        }
        var opf: String? = null
        pkg.parse("META-INF/container.xml", object : DefaultHandler() {
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                if (tag(q) == "rootfile" && opf == null) opf = a.getValue("full-path")
            }
        })
        val root = opf ?: throw UnreadableDocument("That book is missing its list of chapters.")
        val items = HashMap<String, String>()
        val spine = ArrayList<String>()
        val title = StringBuilder()
        pkg.parse(root, object : DefaultHandler() {
            var inTitle = false
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes) {
                when (tag(q)) {
                    "title" -> inTitle = title.isEmpty()
                    "item" -> if (a.getValue("media-type").orEmpty().contains("html") && a.getValue("properties").orEmpty().split(' ').none { it == "nav" }) {
                        items[a.getValue("id").orEmpty()] = a.getValue("href").orEmpty()
                    }
                    "itemref" -> a.getValue("idref")?.let(spine::add)
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (inTitle) title.append(ch, start, length) }
            override fun endElement(uri: String?, local: String?, q: String) { if (tag(q) == "title") inTitle = false }
        })
        val dir = root.substringBeforeLast('/', "")
        var chapter = 0
        val sections = spine.mapNotNull { items[it] }.flatMap { href ->
            val path = DocPackage.resolve(dir, href.substringBefore('#').let { h -> runCatching { java.net.URLDecoder.decode(h.replace("+", "%2B"), "UTF-8") }.getOrDefault(h) })
            val html = pkg.bytes(path)?.let(TextSplit::decode) ?: return@flatMap emptyList()
            val parts = HtmlSections.read(html)
            if (parts.isEmpty()) return@flatMap emptyList()
            chapter++
            parts.map { if (it.label.startsWith("Part ")) it.copy(label = if (parts.size == 1) "Chapter $chapter" else "Chapter $chapter, ${it.label.lowercase()}") else it }
        }
        return ReadShape(DocKind.BOOK, sections, chapter, title.toString().trim().ifEmpty { null })
    }
}
