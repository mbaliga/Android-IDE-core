package dev.fonebrew.domain.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(name: String, vararg parts: Pair<String, String>): File {
        val f = tmp.newFile(name)
        ZipOutputStream(f.outputStream()).use { z -> parts.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        return f
    }

    private fun file(name: String, bytes: ByteArray) = tmp.newFile(name).apply { writeBytes(bytes) }
    private fun ok(r: ReadResult): ReadDocument = (r as? ReadResult.Ok)?.document ?: throw AssertionError((r as ReadResult.Failed).reason)
    private fun failed(r: ReadResult): String = (r as ReadResult.Failed).reason

    private val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\""
    private val r = "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""

    @Test fun `word keeps headings, joins split runs, and lays tables out in rows`() {
        val doc = ok(DocumentReader().read(zip("Site_plan v2.docx",
            "word/styles.xml" to "<w:styles $w><w:style w:styleId=\"berschrift1\"><w:name w:val=\"heading 1\"/></w:style></w:styles>",
            "word/document.xml" to """<w:document $w><w:body>
                <w:p><w:pPr><w:pStyle w:val="berschrift1"/></w:pPr><w:r><w:t>Scaffold</w:t></w:r></w:p>
                <w:p><w:r><w:t>Check the </w:t></w:r><w:r><w:t>base plates.</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Height</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>4 m</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                <w:p><w:pPr><w:pStyle w:val="berschrift1"/></w:pPr><w:r><w:t>Ladders</w:t></w:r></w:p>
                <w:p><w:r><w:t>Tie off at the top.</w:t></w:r><w:del><w:r><w:delText>Old words</w:delText></w:r></w:del>
                <mc:AlternateContent><mc:Choice><w:r><w:t> Always.</w:t></w:r></mc:Choice><mc:Fallback><w:r><w:t> Always.</w:t></w:r></mc:Fallback></mc:AlternateContent></w:p>
                </w:body></w:document>"""), "Site_plan v2.docx"))
        assertEquals("Site plan v2", doc.title)
        assertEquals(DocKind.WORD, doc.kind)
        assertEquals(listOf("Scaffold", "Ladders"), doc.sections.map { it.label })
        assertEquals("Check the base plates.\nHeight | 4 m", doc.sections[0].text)
        assertEquals("Tie off at the top. Always.", doc.sections[1].text)
    }

    @Test fun `slides come in the order they are shown, not the order they are stored`() {
        fun slide(t: String) = "<p:sld xmlns:p=\"p\" xmlns:a=\"a\"><a:p><a:t>$t</a:t></a:p></p:sld>"
        val doc = ok(DocumentReader().read(zip("deck.pptx",
            "ppt/presentation.xml" to "<p:presentation xmlns:p=\"p\" $r><p:sldIdLst><p:sldId id=\"256\" r:id=\"rId2\"/><p:sldId id=\"257\" r:id=\"rId1\"/><p:sldId id=\"258\" r:id=\"rId3\"/></p:sldIdLst></p:presentation>",
            "ppt/_rels/presentation.xml.rels" to "<Relationships><Relationship Id=\"rId1\" Target=\"slides/slide1.xml\"/><Relationship Id=\"rId2\" Target=\"slides/slide2.xml\"/><Relationship Id=\"rId3\" Target=\"slides/slide3.xml\"/></Relationships>",
            "ppt/slides/slide1.xml" to slide("Second"), "ppt/slides/slide2.xml" to slide("First"), "ppt/slides/slide3.xml" to slide(""),
            "ppt/slides/_rels/slide1.xml.rels" to "<Relationships><Relationship Id=\"rId1\" Target=\"../notesSlides/notesSlide1.xml\"/></Relationships>",
            "ppt/notesSlides/notesSlide1.xml" to slide("Say it slowly")), "deck.pptx"))
        assertEquals(listOf("Slide 1" to "First", "Slide 2" to "Second\nNotes: Say it slowly"), doc.sections.map { it.label to it.text })
        assertEquals("3 slides", sizeText(doc.kind, doc.units, doc.words))
    }

    @Test fun `a sheet shows its dates as dates and keeps empty cells in place`() {
        val doc = ok(DocumentReader().read(zip("budget.xlsx",
            "xl/workbook.xml" to "<workbook $r><sheets><sheet name=\"Costs\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id=\"rId1\" Target=\"/xl/worksheets/sheet1.xml\"/></Relationships>",
            "xl/sharedStrings.xml" to "<sst><si><t>Item</t></si><si><r><t>Ce</t></r><r><t>ment</t></r></si></sst>",
            "xl/styles.xml" to "<styleSheet><cellStyleXfs><xf numFmtId=\"14\"/></cellStyleXfs><cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"14\"/></cellXfs></styleSheet>",
            "xl/worksheets/sheet1.xml" to "<worksheet><sheetData><row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"C1\" t=\"inlineStr\"><is><t>Due</t></is></c></row>" +
                "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>1</v></c><c r=\"B2\"><v>0.30000000000000004</v></c><c r=\"C2\" s=\"1\"><v>46378</v></c></row></sheetData></worksheet>"), "budget.xlsx"))
        assertEquals("Item |  | Due\nCement | 0.3 | 2026-12-22", doc.sections.single().text)
        assertEquals("Costs", doc.sections.single().label)
        assertEquals("1 sheet", sizeText(doc.kind, doc.units, doc.words))
    }

    @Test fun `a book reads in spine order under its own chapter names`() {
        val doc = ok(DocumentReader().read(zip("b.epub",
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path=\"OEBPS/c.opf\"/></rootfiles></container>",
            "OEBPS/c.opf" to "<package xmlns:dc=\"dc\"><metadata><dc:title>On Rivers</dc:title></metadata><manifest><item id=\"n\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/><item id=\"a\" href=\"a%201.xhtml\" media-type=\"application/xhtml+xml\"/><item id=\"b\" href=\"b.xhtml\" media-type=\"application/xhtml+xml\"/></manifest><spine><itemref idref=\"n\"/><itemref idref=\"b\"/><itemref idref=\"a\"/></spine></package>",
            "OEBPS/nav.xhtml" to "<html><body>Contents</body></html>",
            "OEBPS/a 1.xhtml" to "<!DOCTYPE html><html><head><title>x</title></head><body><p>No heading here.</p></body></html>",
            "OEBPS/b.xhtml" to "<html><body><h1>The <em>Source</em></h1><p>Water &amp; stone.</p></body></html>"), "b.epub"))
        assertEquals("On Rivers", doc.title)
        assertEquals(listOf("The Source" to "Water & stone.", "Chapter 2" to "No heading here."), doc.sections.map { it.label to it.text })
        assertEquals(2, doc.units)
    }

    @Test fun `a slightly broken file is read or refused, never thrown`() {
        val book = ok(DocumentReader().read(zip("p.epub",
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path=\"c.opf\"/></rootfiles></container>",
            "c.opf" to "<package><manifest><item id=\"a\" href=\"50%.xhtml\" media-type=\"application/xhtml+xml\"/></manifest><spine><itemref idref=\"a\"/></spine></package>",
            "50%.xhtml" to "<html><body><p>Half way.</p></body></html>"), "p.epub"))
        assertEquals("Half way.", book.sections.single().text)
        assertEquals("NaN", SheetReader.number("NaN", false)); assertEquals("1e999", SheetReader.number("1e999", true))
    }

    @Test fun `open document text and sheets`() {
        val ns = "xmlns:office=\"o\" xmlns:text=\"t\" xmlns:table=\"b\" xmlns:draw=\"d\""
        val text = ok(DocumentReader().read(zip("a.odt", "content.xml" to
            "<office:document-content $ns><office:body><office:text><text:h>Aim</text:h><text:p>One<text:s text:c=\"2\"/>two</text:p></office:text></office:body></office:document-content>"), "a.odt"))
        assertEquals(listOf(DocSection("Aim", "One  two")), text.sections)
        val sheet = ok(DocumentReader().read(zip("a.ods", "content.xml" to
            "<office:document-content $ns><office:body><office:spreadsheet><table:table table:name=\"S\"><table:table-row><table:table-cell><text:p>a</text:p></table:table-cell><table:table-cell table:number-columns-repeated=\"2\"/><table:table-cell><text:p>d</text:p></table:table-cell><table:table-cell table:number-columns-repeated=\"16000\"/></table:table-row></table:table></office:spreadsheet></office:body></office:document-content>"), "a.ods"))
        assertEquals("a |  |  | d", sheet.sections.single().text)
    }

    @Test fun `markdown splits at headings but not inside code`() {
        val doc = ok(DocumentReader().text("intro\n\n# Setup\nRun it.\n```\n# not a heading\n```\n## Ports ##\n8080", "notes.md"))
        assertEquals(listOf("Opening", "Setup", "Ports"), doc.sections.map { it.label })
        assertTrue(doc.sections[1].text.contains("# not a heading"))
    }

    @Test fun `long prose with no headings becomes parts, and a long section keeps its name`() {
        val para = (1..120).joinToString(" ") { "word$it" }
        val plain = ok(DocumentReader().text(List(12) { para }.joinToString("\n\n"), "essay.txt"))
        assertEquals("Part 1", plain.sections.first().label)
        assertTrue(plain.sections.size in 3..5)
        assertEquals(1440, plain.words)
        val headed = TextSplit.nameParts(listOf(DocSection("Method", List(8) { para }.joinToString("\n"))))
        assertEquals(listOf("Method", "Method, part 2", "Method, part 3"), headed.map { it.label })
    }

    @Test fun `csv with quoted commas and many rows repeats its header`() {
        val rows = (1..100).joinToString("\n") { "\"Row, $it\";$it" }
        val doc = ok(DocumentReader().text("Name;Value\n$rows", "data.csv"))
        assertEquals("data, rows 2 to 41", doc.sections.first().label)
        assertTrue(doc.sections.all { it.text.startsWith("Name | Value\n") })
        assertTrue(doc.sections.last().text.endsWith("Row, 100 | 100"))
    }

    @Test fun `rich text loses its codes and keeps its words`() {
        val rtf = "{\\rtf1\\ansi{\\fonttbl{\\f0 Arial;}}{\\*\\generator Word;}\\f0 Caf\\'e9 \\u8212? open\\par Second \\b line\\b0 .}"
        val doc = ok(DocumentReader().read(file("a.rtf", rtf.toByteArray()), "a.rtf"))
        assertEquals("Café \u2014 open\nSecond line.", doc.sections.single().text)
    }

    @Test fun `text in an old encoding still reads`() {
        val doc = ok(DocumentReader().read(file("a.txt", "Déjà vu".toByteArray(Charsets.ISO_8859_1)), "a.txt"))
        assertEquals("Déjà vu", doc.sections.single().text)
        val wide = ok(DocumentReader().read(file("b.txt", byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "hello".toByteArray(Charsets.UTF_16LE)), "b.txt"))
        assertEquals("hello", wide.sections.single().text)
    }

    @Test fun `a pdf is known by its contents, whatever it is called`() {
        val pdf = file("scan.dat", "junk%PDF-1.7 ...".toByteArray())
        val doc = ok(DocumentReader(pdf = { listOf("one exam-\nple", "", "three") }).read(pdf, "scan.dat"))
        assertEquals(listOf("Page 1" to "one example", "Page 3" to "three"), doc.sections.map { it.label to it.text })
        assertEquals("3 pages", sizeText(doc.kind, doc.units, doc.words))
        assertTrue(failed(DocumentReader(pdf = { listOf("", " ") }).read(pdf, "scan.dat")).contains("no words"))
        assertEquals("Locked.", failed(DocumentReader(pdf = { throw UnreadableDocument("Locked.") }).read(pdf, "scan.dat")))
    }

    @Test fun `files that can't be read say why`() {
        assertTrue(failed(DocumentReader().read(file("e.txt", ByteArray(0)), "e.txt")).contains("empty"))
        assertTrue(failed(DocumentReader().read(file("o.doc", byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0, 0)), "o.doc")).contains("before 2007"))
        assertTrue(failed(DocumentReader().read(zip("z.zip", "a.txt" to "x"), "z.zip")).contains("compressed folder"))
        assertTrue(failed(DocumentReader().read(file("b.bin", ByteArray(400) { (it % 30).toByte() }), "b.bin")).contains("doesn't know"))
        assertTrue(failed(DocumentReader().read(file("d.docx", byteArrayOf(0x50, 0x4B, 3, 4, 9, 9)), "d.docx")).contains("damaged"))
        val broken = zip("x.docx", "word/document.xml" to "<w:document $w><w:body>")
        assertTrue(failed(DocumentReader().read(broken, "x.docx")).contains("damaged"))
    }

    @Test fun `xml that declares its own entities is refused`() {
        val f = zip("evil.docx", "word/document.xml" to "<!DOCTYPE x [<!ENTITY a \"aaaa\"><!ENTITY b SYSTEM \"file:///etc/passwd\">]><w:document $w><w:body><w:p><w:r><w:t>&b;</w:t></w:r></w:p></w:body></w:document>")
        assertTrue(failed(DocumentReader().read(f, "evil.docx")).contains("not opened"))
    }

    @Test fun `part paths inside a package never climb out of it`() {
        assertEquals("etc/passwd", DocPackage.resolve("a/b", "../../../../etc/passwd"))
        assertEquals("ppt/notes/n.xml", DocPackage.resolve("ppt/slides", "../notes/n.xml"))
    }

    @Test fun `titles`() {
        assertEquals("Site safety plan v3", DocumentReader.titleOf("Site_safety plan v3.pdf"))
        assertEquals("Vol. 2 notes", DocumentReader.titleOf("Vol. 2 notes"))
        assertFalse(DocumentReader.titleOf(".pdf").isBlank())
    }
}
