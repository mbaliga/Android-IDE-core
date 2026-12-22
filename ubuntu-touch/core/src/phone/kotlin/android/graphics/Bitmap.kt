// SPDX-License-Identifier: GPL-3.0-or-later
package android.graphics

import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.io.OutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Pictures through the Java runtime's own readers: JPEG, PNG, GIF, BMP and TIFF. */
class Bitmap internal constructor(internal val image: BufferedImage) {
    val width: Int get() = image.width
    val height: Int get() = image.height
    fun recycle() = image.flush()

    enum class CompressFormat { JPEG, PNG }

    fun compress(format: CompressFormat, quality: Int, out: OutputStream): Boolean {
        if (format == CompressFormat.PNG) return ImageIO.write(image, "png", out)
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        try {
            ImageIO.createImageOutputStream(out).use { to ->
                writer.output = to
                val how = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality / 100f }
                writer.write(null, IIOImage(scaled(image, width, height), null, null), how)
            }
        } finally { writer.dispose() }
        return true
    }

    companion object {
        fun createScaledBitmap(from: Bitmap, width: Int, height: Int, filter: Boolean) = Bitmap(scaled(from.image, width, height))

        private fun scaled(from: BufferedImage, width: Int, height: Int): BufferedImage {
            val to = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            to.createGraphics().run {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                color = Color.WHITE
                fillRect(0, 0, width, height)
                drawImage(from, 0, 0, width, height, null)
                dispose()
            }
            return to
        }
    }
}

object BitmapFactory {
    fun decodeByteArray(bytes: ByteArray, from: Int, length: Int): Bitmap? = ImageIO.read(bytes.inputStream(from, length))?.let(::Bitmap)
    fun decodeFile(path: String): Bitmap? = ImageIO.read(File(path))?.let(::Bitmap)
}
