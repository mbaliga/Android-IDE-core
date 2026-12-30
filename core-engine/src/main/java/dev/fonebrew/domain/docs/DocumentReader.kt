package dev.fonebrew.domain.docs

import java.io.File

/**
 * Any document in, text with its places out. What a file is gets decided by what is in it, and only
 * then by its name, because files arrive renamed. Everything is read on the device. A file that
 * cannot be read comes back with a sentence that says why and, where there is one, the way round.
 */
class DocumentReader(
    private val pdf: PdfPages? = null,
    private val picture: PicturePages? = null,
) {
    fun read(file: File, name: String): ReadResult = try {
        when {
            file.length() == 0L -> ReadResult.Failed("That file is empty.")
            file.length() > MAX_BYTES -> ReadResult.Failed("That file is larger than ${MAX_BYTES / (1024 * 1024)} MB, more than this phone can read at once.")
            else -> shape(file, name).let { s ->
                val sections = s.sections.map { it.copy(text = tidy(it.text)) }.filter { it.text.isNotBlank() }
                if (sections.isEmpty()) ReadResult.Failed(noWords(s.kind))
                else ReadResult.Ok(ReadDocument(s.title ?: titleOf(name), s.kind, sections, maxOf(s.units, 1)))
            }
        }
    } catch (e: UnreadableDocument) {
        ReadResult.Failed(e.message.orEmpty())
    } catch (_: java.util.zip.ZipException) {
        ReadResult.Failed("That file is damaged, so it can't be opened.")
    } catch (_: org.xml.sax.SAXException) {
        ReadResult.Failed("That file is damaged, so it can't be read.")
    } catch (_: java.io.IOException) {
        // PdfBox reports a broken PDF this way too.
        ReadResult.Failed("That file couldn't be read.")
    } catch (_: RuntimeException) {
        ReadResult.Failed("That file is damaged, so it can't be read.")
    } catch (_: OutOfMemoryError) {
        ReadResult.Failed("That file is more than this phone has memory for.")
    }

    private fun shape(file: File, name: String): ReadShape {
        val head = file.inputStream().use { s -> ByteArray(1024).let { b -> b.copyOf(maxOf(s.read(b), 0)) } }
        val ext = name.substringAfterLast('.', "").lowercase()
        // A PDF may carry a few stray bytes before its mark.
        if (String(head, Charsets.ISO_8859_1).contains("%PDF-")) {
            val pages = (pdf ?: throw UnreadableDocument("This build can't read PDFs.")).read(file)
            return ReadShape(DocKind.PDF, pages.mapIndexed { i, t -> DocSection("Page ${i + 1}", t) }, pages.size)
        }
        if (starts(head, 0x50, 0x4B, 0x03, 0x04)) return DocPackage(file).use(::packaged)
        if (starts(head, 0xD0, 0xCF, 0x11, 0xE0)) {
            throw UnreadableDocument("That file is locked with a password or in the format Office used before 2007. Save it as a PDF or a newer Office file and add that.")
        }
        if (isPicture(head)) {
            val text = (picture ?: throw UnreadableDocument("This build can't read the words in a picture.")).read(file)
            return ReadShape(DocKind.IMAGE, listOf(DocSection("Picture", text)), 1)
        }
        val bytes = file.readBytes()
        if (starts(head, '{'.code, '\\'.code, 'r'.code, 't'.code, 'f'.code)) {
            return TextSplit.nameParts(listOf(DocSection("", RichText.plain(String(bytes, Charsets.ISO_8859_1))))).let { ReadShape(DocKind.WORD, it, it.size) }
        }
        return text(TextSplit.decode(bytes), name, ext)
    }

    /** Text already in hand: pasted, fetched from a page, or a chat. */
    fun text(text: String, name: String): ReadResult {
        val s = try { text(text, name, name.substringAfterLast('.', "").lowercase()) } catch (e: UnreadableDocument) { return ReadResult.Failed(e.message.orEmpty()) }
        val sections = s.sections.filter { it.text.isNotBlank() }
        return if (sections.isEmpty()) ReadResult.Failed(noWords(s.kind)) else ReadResult.Ok(ReadDocument(s.title ?: titleOf(name), s.kind, sections, s.units))
    }

    private fun text(text: String, name: String, ext: String): ReadShape {
        if (!TextSplit.looksLikeText(text)) {
            throw UnreadableDocument("Fonebrew doesn't know how to read that kind of file. A PDF, an Office file, a book, a web page or plain text will work.")
        }
        val start = text.take(400).trimStart().lowercase()
        return when {
            ext in HTML || start.startsWith("<!doctype html") || start.startsWith("<html") ->
                HtmlSections.read(text).let { ReadShape(DocKind.WEB, it, it.size, HtmlSections.title(text)) }
            ext == "csv" || ext == "tsv" -> ReadShape(DocKind.SHEET, TextSplit.csv(titleOf(name), text), 1)
            ext in CODE -> TextSplit.code(text).let { ReadShape(DocKind.TEXT, it, it.size) }
            else -> {
                val markdown = ext == "md" || ext == "markdown" || MARKDOWN_HEADING.containsMatchIn(text)
                TextSplit.plain(text.replace("\r\n", "\n"), markdown).let { ReadShape(DocKind.TEXT, it, it.size) }
            }
        }
    }

    private fun packaged(pkg: DocPackage): ReadShape = when {
        pkg.has("word/document.xml") -> WordReader.read(pkg).let { ReadShape(DocKind.WORD, it, it.size) }
        pkg.has("ppt/presentation.xml") -> SlidesReader.read(pkg).let { (s, n) -> ReadShape(DocKind.SLIDES, s, n) }
        pkg.has("xl/workbook.xml") -> SheetReader.read(pkg).let { (s, n) -> ReadShape(DocKind.SHEET, s, n) }
        pkg.has("META-INF/container.xml") -> BookReader.read(pkg)
        pkg.has("content.xml") -> OpenDocumentReader.read(pkg)
        pkg.names.any { it.startsWith("word/") || it.startsWith("xl/") || it.startsWith("Index/") } ->
            throw UnreadableDocument("That file is in a format only its own app reads. Export it as a PDF or a Word file and add that.")
        else -> throw UnreadableDocument("That is a compressed folder. Open it and add the documents inside.")
    }

    private fun noWords(kind: DocKind) = when (kind) {
        DocKind.PDF -> "There are no words to read in that PDF. It may be a scan that came out too faint."
        DocKind.IMAGE -> "There are no words to read in that picture."
        else -> "There are no words in that file."
    }

    companion object {
        const val MAX_BYTES = 100L * 1024 * 1024
        private val HTML = setOf("html", "htm", "xhtml")
        private val CODE = setOf(
            "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "c", "h", "cpp", "hpp", "cc", "rs", "go", "rb", "swift", "sh", "bat",
            "json", "xml", "yaml", "yml", "toml", "ini", "gradle", "sql", "css", "scss", "php", "lua", "r", "ipynb", "log", "diff", "patch",
        )
        private val MARKDOWN_HEADING = Regex("(?m)^#{1,3} \\S.*$[\\s\\S]*^#{1,3} \\S")

        /** "Site safety plan v3.pdf" is titled "Site safety plan v3": the name its owner knows it by. */
        fun titleOf(name: String): String {
            val base = name.substringAfterLast('/').trim()
            val dot = base.lastIndexOf('.')
            val cut = if (dot > 0 && base.length - dot <= 6 && !base.substring(dot + 1).contains(' ')) base.substring(0, dot) else base
            return cut.replace('_', ' ').trim().ifEmpty { "Untitled" }.take(120)
        }

        private fun starts(b: ByteArray, vararg want: Int) = b.size >= want.size && want.indices.all { (b[it].toInt() and 0xFF) == want[it] }

        private fun isPicture(b: ByteArray): Boolean =
            starts(b, 0xFF, 0xD8, 0xFF) || starts(b, 0x89, 0x50, 0x4E, 0x47) || starts(b, 'G'.code, 'I'.code, 'F'.code, '8'.code) ||
                (b.size > 12 && starts(b, 'R'.code, 'I'.code, 'F'.code, 'F'.code) && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP") ||
                (b.size > 12 && String(b, 4, 8, Charsets.ISO_8859_1).let { it.startsWith("ftyphei") || it.startsWith("ftypmif") || it.startsWith("ftypavif") })

        /** Extraction leaves odd spaces and hyphens split over lines; retrieval needs whole words. */
        internal fun tidy(text: String): String = text
            .replace('\u00A0', ' ').replace("\u00AD", "").replace("\u0000", "")
            .replace(Regex("(\\p{Ll})-\\n(\\p{Ll})"), "$1$2")
            .replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}

/** Rich text (.rtf): the words, without the formatting codes. */
internal object RichText {
    private val SKIP = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "object", "themedata", "datastore", "listtable", "listoverridetable", "generator", "latentstyles")

    fun plain(rtf: String): String {
        val out = StringBuilder()
        // One entry per open brace: whether what is inside it is hidden, and how many characters
        // stand in for each Unicode one.
        val stack = ArrayDeque<Pair<Boolean, Int>>()
        var hidden = false
        var uc = 1
        var skipChars = 0
        var i = 0
        fun put(s: String) { if (skipChars > 0) skipChars-- else if (!hidden) out.append(s) }
        while (i < rtf.length) {
            when (val ch = rtf[i]) {
                '{' -> { stack.addLast(hidden to uc); i++ }
                '}' -> { stack.removeLastOrNull()?.let { hidden = it.first; uc = it.second }; skipChars = 0; i++ }
                '\r', '\n' -> i++
                '\\' -> {
                    val n = rtf.getOrNull(i + 1) ?: break
                    when {
                        n == '\'' -> {
                            val code = rtf.substring(minOf(i + 2, rtf.length), minOf(i + 4, rtf.length)).toIntOrNull(16)
                            if (code != null) put(String(byteArrayOf(code.toByte()), java.nio.charset.Charset.forName("windows-1252")))
                            i += 4
                        }
                        n.isLetter() -> {
                            var j = i + 1
                            while (j < rtf.length && rtf[j].isLetter()) j++
                            val word = rtf.substring(i + 1, j)
                            val numStart = j
                            if (j < rtf.length && rtf[j] == '-') j++
                            while (j < rtf.length && rtf[j].isDigit()) j++
                            val num = rtf.substring(numStart, j).toIntOrNull()
                            if (j < rtf.length && rtf[j] == ' ') j++
                            i = j
                            when (word) {
                                "par", "line", "sect", "row" -> put("\n")
                                "page" -> put("\n")
                                "tab" -> put("\t")
                                "cell" -> put(" | ")
                                "emdash" -> put("\u2014")
                                "endash" -> put("\u2013")
                                "rquote" -> put("\u2019")
                                "lquote" -> put("\u2018")
                                "rdblquote" -> put("\u201D")
                                "ldblquote" -> put("\u201C")
                                "bullet" -> put("\u2022")
                                "uc" -> uc = num ?: 1
                                "u" -> if (num != null) {
                                    if (!hidden) out.append((if (num < 0) num + 65536 else num).toChar())
                                    skipChars = uc
                                }
                                in SKIP -> hidden = true
                            }
                        }
                        n == '*' -> { hidden = true; i += 2 }
                        n == '~' -> { put(" "); i += 2 }
                        n == '-' || n == '_' -> { if (n == '_') put("-"); i += 2 }
                        else -> { put(n.toString()); i += 2 }
                    }
                }
                else -> { put(ch.toString()); i++ }
            }
        }
        return out.toString()
    }
}
