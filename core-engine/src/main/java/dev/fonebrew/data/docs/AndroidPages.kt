package dev.fonebrew.data.docs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import dev.fonebrew.domain.docs.PdfPages
import dev.fonebrew.domain.docs.PicturePages
import dev.fonebrew.domain.docs.UnreadableDocument
import dev.fonebrew.flavor.PictureText
import java.io.File

/**
 * PDF text, page by page, with PdfBox. A page that holds almost no text is most likely a scan: where
 * this build can read words in a picture, the page is drawn and read that way. All on the phone.
 */
class PdfBoxPages(private val context: Context) : PdfPages {
    override fun read(file: File): List<String> {
        PDFBoxResourceLoader.init(context.applicationContext)
        val memory = MemoryUsageSetting.setupMixed(24L * 1024 * 1024).setTempDir(context.cacheDir)
        val document = try {
            PDDocument.load(file, memory)
        } catch (_: InvalidPasswordException) {
            throw UnreadableDocument("That PDF is locked with a password. Save a copy without one and add that.")
        }
        val pages = document.use { doc ->
            val allowed = doc.currentAccessPermission
            if (!allowed.canExtractContent() && !allowed.canExtractForAccessibility()) {
                throw UnreadableDocument("Whoever made that PDF turned off copying its text, so it can't be read here.")
            }
            val stripper = PDFTextStripper()
            (1..doc.numberOfPages).map { n ->
                stripper.startPage = n
                stripper.endPage = n
                // One page with a broken font should not cost the other two hundred.
                runCatching { stripper.getText(doc) }.getOrDefault("")
            }
        }
        val read = PictureText.reader ?: return pages
        val scans = pages.indices.filter { i -> pages[i].count(Char::isLetterOrDigit) < FEW }
        if (scans.isEmpty()) return pages
        val out = pages.toMutableList()
        // Said where the reading stops, so nobody takes the rest for read.
        if (scans.size > MOST_SCANS) scans[MOST_SCANS].let { out[it] = (out[it] + "\nThe scans from here on weren't read. Fonebrew reads the first $MOST_SCANS scanned pages of a PDF.").trim() }
        PdfPictures.use(file) { draw ->
            for (i in scans.take(MOST_SCANS)) draw(i, SCAN_WIDTH)?.let { page ->
                val words = runCatching { read(page) }.getOrDefault("")
                if (words.length > out[i].length) out[i] = words
                page.recycle()
            }
        }
        return out
    }

    private companion object {
        const val FEW = 12
        const val MOST_SCANS = 200
        const val SCAN_WIDTH = 1600
    }
}

/** Draws PDF pages with the platform's own renderer. */
object PdfPictures {
    fun use(file: File, block: ((page: Int, width: Int) -> Bitmap?) -> Unit) {
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    block { page, width ->
                        if (page !in 0 until pdf.pageCount) null
                        else pdf.openPage(page).use { p ->
                            val height = (width.toLong() * p.height / maxOf(p.width, 1)).toInt().coerceIn(1, width * 4)
                            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(Color.WHITE)
                                p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            }
        }
    }

    fun page(file: File, page: Int, width: Int): Bitmap? {
        var out: Bitmap? = null
        use(file) { draw -> out = draw(page, width) }
        return out
    }
}

/** A photo of a page: read on the phone where this build can. */
class PhotoPages : PicturePages {
    override fun read(file: File): String {
        val read = PictureText.reader ?: throw UnreadableDocument("This build can't read the words in a picture.")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val options = BitmapFactory.Options()
        while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize.coerceAtLeast(1) > 3200) options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        val picture = BitmapFactory.decodeFile(file.path, options) ?: throw UnreadableDocument("That picture couldn't be opened.")
        val upright = Upright.of(picture, file.inputStream().use(Upright::turn))
        return read(upright).also { upright.recycle() }
    }
}
