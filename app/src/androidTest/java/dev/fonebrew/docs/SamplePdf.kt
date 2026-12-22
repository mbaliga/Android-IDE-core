package dev.fonebrew.docs

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

/** A small real PDF, written by the platform, so nothing has to be checked in as a binary. */
object SamplePdf {
    val PAGES = listOf(
        listOf("Site safety plan", "Prepared for the north block. Everyone on site reads this first."),
        listOf("Scaffolds", "A competent person inspects every scaffold every seven days,", "and again after high wind. Each one carries a dated tag."),
        listOf("Ladders", "Set a ladder one out for every four up. Tie it off at the top.", "Nobody carries loads while climbing."),
        listOf("Reporting", "Report a near miss the same day. The site lead signs the log on Friday."),
    )

    fun bytes(pages: List<List<String>> = PAGES): ByteArray {
        val doc = PdfDocument()
        val paint = Paint().apply { textSize = 13f }
        val title = Paint().apply { textSize = 24f }
        pages.forEachIndexed { i, lines ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            lines.forEachIndexed { n, line -> page.canvas.drawText(line, 60f, 90f + n * 34f, if (n == 0) title else paint) }
            doc.finishPage(page)
        }
        return ByteArrayOutputStream().also { doc.writeTo(it); doc.close() }.toByteArray()
    }
}
