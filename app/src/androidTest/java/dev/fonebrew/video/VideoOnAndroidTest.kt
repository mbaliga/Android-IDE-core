// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.video

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.fonebrew.data.video.VideoReader
import dev.fonebrew.service.SpeechInFile
import dev.fonebrew.ui.components.toGallery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

/** A real four second video, read by Android's own decoder and handed to its gallery and to other apps. */
@RunWith(AndroidJUnit4::class)
class VideoOnAndroidTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clip = File(context.filesDir, "videos/test-clip.mp4").apply {
        parentFile!!.mkdirs()
        InstrumentationRegistry.getInstrumentation().context.assets.open("clip.mp4").use { from -> outputStream().use { from.copyTo(it) } }
    }

    @Test fun picturesComeOutOfItInOrder() = runBlocking {
        val read = VideoReader(context).read(Uri.fromFile(clip))
        assertTrue("${read.durationMs}", read.durationMs in 3_800..4_300)
        assertTrue(read.hasSound)
        assertTrue(read.pictures.size in 2..8 && read.pictures.size == read.times.size)
        fun green(jpeg: ByteArray) = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size).let { b -> Color.green(b.getPixel(b.width / 2, b.height / 2)) }
        // The first half is violet on black, the second pale green and blue.
        assertTrue(green(read.pictures.last()) > green(read.pictures.first()) + 40)
    }

    @Test fun aFileThatIsNoVideoIsSaidSo() {
        val f = File(context.cacheDir, "no.mp4").apply { writeText("not a video") }
        val e = runCatching { runBlocking { VideoReader(context).read(Uri.fromFile(f)) } }.exceptionOrNull()
        assertTrue("$e", e is IOException && e.message == "This phone can't read that video.")
    }

    /** An emulator has no offline recognizer. It has to say that and go on, not hang or reach for another one. */
    @Test fun withoutOfflineSpeechItSaysWhy() = runBlocking {
        val ears = SpeechInFile(context)
        if (ears.whyNot() != null) assertNull(ears.words(Uri.fromFile(clip)))
    }

    @Test fun itGoesToTheGalleryWholeAndCanBeShared() = runBlocking {
        assertEquals("Saved in Movies, Fonebrew.", toGallery(context, clip, "video/mp4"))
        val videos = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        context.contentResolver.query(videos, arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.SIZE), "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("Fonebrew test-cli%"), null)!!.use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(clip.length(), c.getLong(1))
            context.contentResolver.delete(android.content.ContentUris.withAppendedId(videos, c.getLong(0)), null, null)
        }
        val shared = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", clip)
        assertEquals(clip.length(), context.contentResolver.openInputStream(shared)!!.use { it.readBytes().size.toLong() })
    }
}
