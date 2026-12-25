// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.docs

import android.content.Context
import dev.fonebrew.domain.docs.PdfPages
import dev.fonebrew.domain.docs.PicturePages
import dev.fonebrew.domain.docs.UnreadableDocument
import org.apache.pdfbox.io.MemoryUsageSetting
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.text.PDFTextStripper
import java.io.File

/** AndroidPages.kt's reader, over the Apache PDFBox that its library is a port of. */
class PdfBoxPages(private val context: Context) : PdfPages {
    override fun read(file: File): List<String> {
        val memory = MemoryUsageSetting.setupMixed(24L * 1024 * 1024).setTempDir(context.cacheDir)
        val document = try { PDDocument.load(file, memory) } catch (_: InvalidPasswordException) {
            throw UnreadableDocument("That PDF is locked with a password. Save a copy without one and add that.")
        }
        return document.use { doc ->
            val allowed = doc.currentAccessPermission
            if (!allowed.canExtractContent() && !allowed.canExtractForAccessibility()) {
                throw UnreadableDocument("Whoever made that PDF turned off copying its text, so it can't be read here.")
            }
            val stripper = PDFTextStripper()
            (1..doc.numberOfPages).map { n -> stripper.startPage = n; stripper.endPage = n; runCatching { stripper.getText(doc) }.getOrDefault("") }
        }
    }
}

class PhotoPages : PicturePages {
    override fun read(file: File): String = throw UnreadableDocument("Words in a picture can't be read on Ubuntu Touch yet.")
}
