package dev.fonebrew.flavor

import android.graphics.Bitmap
import dev.fonebrew.textengine.TextEngine

/**
 * The words in a picture, read on the phone by Tesseract (:textengine, built from source). Latin
 * letters, tuned for English. It opens no connection, and it is the same in every build. Everything
 * that wants this goes through [reader], so where the library is missing the answer is one null and
 * the screens say the picture can't be read. Blocks: call it off the main thread.
 */
object PictureText {
    val reader: ((Bitmap) -> String)? by lazy { if (TextEngine.available) ::read else null }

    private fun read(picture: Bitmap): String {
        val pixels = IntArray(picture.width * picture.height)
        // getPixels can't read a picture that lives on the graphics chip.
        val soft = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) ?: return "" else picture
        soft.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        if (soft !== picture) soft.recycle()
        return TextEngine.words(pixels, picture.width, picture.height).orEmpty()
    }
}
