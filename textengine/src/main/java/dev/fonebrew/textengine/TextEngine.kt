package dev.fonebrew.textengine

/**
 * The words in a picture, read by Tesseract in this process. Latin letters, tuned for English.
 * Blocks for as long as the reading takes (at most the limit): call it off the main thread.
 */
object TextEngine {
    /** Whether this build carries the library. False on a phone type it wasn't built for. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("fonebrew_text") }.isSuccess }

    // Four megabytes, wanted only while something is being read.
    private val kept = HashMap<String, java.lang.ref.SoftReference<ByteArray>>()

    @Synchronized
    private fun data(language: String): ByteArray? = kept[language]?.get()
        ?: TextEngine::class.java.getResourceAsStream("/tessdata/$language.traineddata")?.use { it.readBytes() }
            ?.also { kept[language] = java.lang.ref.SoftReference(it) }

    /** [argb] is what Bitmap.getPixels gives. Null: it couldn't be read, or took too long. Empty: no words. */
    fun words(argb: IntArray, width: Int, height: Int, language: String = "eng", limitMillis: Int = 30_000): String? {
        if (!available) return null
        val out = read(data(language) ?: return null, language, argb, width, height, limitMillis) ?: return null
        return if (out.size == 1 && out[0] in 1..2) null else String(out, Charsets.UTF_8).trim()
    }

    // Looked up by name from text_jni.cpp: renaming it, or this object, breaks reading.
    @JvmStatic
    private external fun read(data: ByteArray, language: String, argb: IntArray, width: Int, height: Int, limitMillis: Int): ByteArray?
}
