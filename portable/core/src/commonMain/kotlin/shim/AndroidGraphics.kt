// SPDX-License-Identifier: GPL-3.0-or-later
package android.graphics

import java.io.OutputStream

/** A picture as it came. Whoever keeps it makes it smaller: [shrink] is the phone's own. */
class Bitmap(private val bytes: ByteArray, val width: Int, val height: Int) {
    fun compress(f: CompressFormat, quality: Int, out: OutputStream): Boolean { out.write(shrink(bytes) ?: throw IllegalArgumentException("not a picture")); return true }
    fun recycle() {}
    enum class CompressFormat { JPEG, PNG }
    companion object { var shrink: (ByteArray) -> ByteArray? = { null }; fun createScaledBitmap(b: Bitmap, w: Int, h: Int, filter: Boolean) = b }
}
object BitmapFactory { fun decodeByteArray(b: ByteArray, off: Int, len: Int): Bitmap? = Bitmap(b, 1, 1) }
