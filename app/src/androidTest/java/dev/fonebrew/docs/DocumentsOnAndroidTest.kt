package dev.fonebrew.docs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.data.docs.DocumentStore
import dev.fonebrew.data.docs.PdfBoxPages
import dev.fonebrew.data.docs.PdfPictures
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.docs.DocumentReader
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What the JVM tests can't reach: the PDF library, and Android's own XML parser and word breaks. */
@RunWith(AndroidJUnit4::class)
class DocumentsOnAndroidTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val root = File(context.cacheDir, "documents-test")
    private val store = DocumentStore(File(root, "kept"), File(root, "temp"), DocumentReader(PdfBoxPages(context)))

    @After fun clean() { root.deleteRecursively() }

    @Test fun aPdfIsReadPageByPageAndAnswersAQuestion() = runBlocking {
        val r = store.add(SamplePdf.bytes().inputStream(), "Site safety plan.pdf")
        val record = (r as? AddResult.Added)?.record ?: throw AssertionError((r as AddResult.Failed).reason)
        assertEquals("4 pages", record.size)
        val search = store.search(record.id)!!
        assertTrue(search.document.sections[1].text, search.document.sections[1].text.contains("every seven days"))
        assertEquals("Page 2", search.ranked("How often is a scaffold inspected?").first().first.label)
        assertNotNull(PdfPictures.page(store.original(record.id)!!, 1, 400))
        assertTrue(DocSearch.select(listOf(search), "ladders", 4000).size == 4)
    }

    @Test fun aWordFileIsReadByAndroidsOwnXmlParser() = runBlocking {
        val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("word/document.xml"))
                z.write(
                    ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document $w><w:body><w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:t>Aim</w:t></w:r></w:p>" +
                        "<w:p><w:r><w:t xml:space=\"preserve\">Finish </w:t></w:r><w:r><w:t>by &amp; before May.</w:t></w:r></w:p></w:body></w:document>").toByteArray(),
                )
                z.closeEntry()
            }
        }.toByteArray()
        val r = store.add(bytes.inputStream(), "plan.docx")
        val record = (r as? AddResult.Added)?.record ?: throw AssertionError((r as AddResult.Failed).reason)
        val section = store.search(record.id)!!.document.sections.single()
        assertEquals("Aim", section.label)
        assertEquals("Finish by & before May.", section.text)
    }

    @Test fun aLockedOrBrokenPdfSaysSo() = runBlocking {
        val r = store.add("%PDF-1.7\nnothing here".byteInputStream(), "broken.pdf")
        assertTrue(r is AddResult.Failed && r.reason.isNotBlank())
    }
}
