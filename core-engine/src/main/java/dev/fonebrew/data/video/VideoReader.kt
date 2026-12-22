// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import dev.fonebrew.domain.video.VideoFrames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Takes the pictures a model is shown out of a video, with Android's own decoder, on this phone. */
class VideoReader(private val context: Context) {
    class Read(val durationMs: Long, val times: List<Long>, val pictures: List<ByteArray>, val hasSound: Boolean)

    suspend fun read(uri: Uri): Read = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            val times = ArrayList<Long>()
            val pictures = ArrayList<ByteArray>()
            for (at in VideoFrames.times(duration)) {
                ensureActive()
                val frame = r.getScaledFrameAtTime(at * 1_000, MediaMetadataRetriever.OPTION_CLOSEST, EDGE, EDGE) ?: continue
                pictures += ByteArrayOutputStream().also { frame.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                times += at
                frame.recycle()
            }
            if (pictures.isEmpty()) throw IOException("This phone can't read that video.")
            Read(duration, times, pictures, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
        } catch (e: RuntimeException) {
            throw IOException("This phone can't read that video.", e)
        } finally {
            runCatching { r.release() }
        }
    }

    private companion object { const val EDGE = 1_024 }
}
