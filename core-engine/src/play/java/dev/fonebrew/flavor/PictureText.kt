package dev.fonebrew.flavor

import android.graphics.Bitmap

/** PLAY ships no picture recogniser, so scans and photos say they can't be read instead of coming back empty. */
object PictureText {
    val reader: ((Bitmap) -> String)? = null
}
