// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.video

import android.content.Context
import android.net.Uri

/** Taking pictures out of a video needs a decoder that isn't in the package yet. */
class VideoReader(private val context: Context) {
    class Read(val durationMs: Long, val times: List<Long>, val pictures: List<ByteArray>, val hasSound: Boolean)
    suspend fun read(uri: Uri): Read = throw java.io.IOException("Videos can't be opened on Ubuntu Touch yet.")
}
