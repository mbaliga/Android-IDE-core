package dev.fonebrew.flavor

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * FULL: words in a picture, read on the phone by the same recogniser the screen capture uses. Latin
 * script only. Everything that wants this goes through [reader], so a build without the recogniser
 * only has to answer null. Blocks: call it off the main thread.
 */
object PictureText {
    val reader: ((Bitmap) -> String)? = { picture ->
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use {
            Tasks.await(it.process(InputImage.fromBitmap(picture, 0)), 30, TimeUnit.SECONDS).text
        }
    }
}
