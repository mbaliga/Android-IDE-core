package dev.fonebrew.docs

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fonebrew.data.docs.PdfBoxPages
import dev.fonebrew.data.docs.PhotoPages
import dev.fonebrew.flavor.PictureText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Words in a picture, read by the library this build carries, on Android itself. No Google code, no network. */
@RunWith(AndroidJUnit4::class)
class PictureWordsOnAndroidTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun page(ink: Int, ground: Int, size: Float = 40f) = Bitmap.createBitmap(1080, 700, Bitmap.Config.ARGB_8888).also { b ->
        b.eraseColor(ground)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = size }
        Canvas(b).run {
            drawText("Site safety plan", 60f, 120f, paint)
            drawText("A scaffold is inspected every seven days", 60f, 220f, paint)
        }
    }

    @Test fun aPhotoStoredSidewaysIsTurnedBeforeItIsUsed() {
        val lying = page(Color.BLACK, Color.WHITE).let { p -> Bitmap.createBitmap(p, 0, 0, p.width, p.height, android.graphics.Matrix().apply { postRotate(270f) }, true) }
        val file = File(context.cacheDir, "lying.jpg").apply { outputStream().use { lying.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        android.media.ExifInterface(file.path).apply { setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }
        val words = PhotoPages().read(file)
        assertTrue(words, words.contains("Site safety plan"))
    }

    @Test fun darkOnLightAndLightOnDarkAreBothRead() {
        val read = PictureText.reader
        assertNotNull("this build has no way to read a picture", read)
        for (picture in listOf(page(Color.BLACK, Color.WHITE), page(Color.WHITE, Color.rgb(7, 7, 10), 30f))) {
            val words = read!!(picture)
            assertTrue(words, words.contains("Site safety plan"))
            assertTrue(words, words.contains("inspected every seven days"))
        }
        assertEquals("", read!!(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }))
    }

    @Test fun aPhotoOfAPageAndAScannedPdfAreRead() {
        val photo = File(context.cacheDir, "page.png").apply { outputStream().use { page(Color.BLACK, Color.WHITE).compress(Bitmap.CompressFormat.PNG, 100, it) } }
        assertTrue(PhotoPages().read(photo).contains("Site safety plan"))

        val scan = File(context.cacheDir, "scan.pdf")
        PdfDocument().run {
            val p = startPage(PdfDocument.PageInfo.Builder(540, 350, 1).create())
            p.canvas.drawBitmap(page(Color.BLACK, Color.WHITE), null, android.graphics.Rect(0, 0, 540, 350), null)
            finishPage(p)
            scan.outputStream().use { writeTo(it) }
            close()
        }
        val pages = PdfBoxPages(context).read(scan)
        assertEquals(1, pages.size)
        assertTrue(pages[0], pages[0].contains("every seven days"))
        photo.delete(); scan.delete()
    }
}
