package dev.fonebrew.data.docs

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.InputStream

/** Many phones store a photo the way the camera lay and add a mark that says how to turn it. Decoding leaves the mark out. */
object Upright {
    /** How [photo] says it has to be turned, or null when it is upright already. */
    fun turn(photo: InputStream): Matrix? {
        val how = runCatching { ExifInterface(photo).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val degrees = when (how) { 3, 4 -> 180f; 5, 6 -> 90f; 7, 8 -> 270f; else -> 0f }
        val mirrored = how == 2 || how == 4 || how == 5 || how == 7
        if (degrees == 0f && !mirrored) return null
        return Matrix().apply { if (degrees != 0f) postRotate(degrees); if (mirrored) postScale(-1f, 1f) }
    }

    /** [picture] turned by [turn]. The one handed in is let go of when a new one is made. */
    fun of(picture: Bitmap, turn: Matrix?): Bitmap {
        if (turn == null) return picture
        return Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, turn, true).also { if (it !== picture) picture.recycle() }
    }
}
