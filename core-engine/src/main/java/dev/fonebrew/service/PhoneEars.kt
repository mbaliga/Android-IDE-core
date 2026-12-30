package dev.fonebrew.service

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.fonebrew.domain.voice.Ears
import dev.fonebrew.domain.voice.VoiceProblem

/**
 * Hears one utterance at a time with Android's on-device recognizer, and only that one: the ordinary
 * recognizer may send audio away, so a phone without the on-device kind has no voice mode. Main thread
 * only, as the platform requires.
 */
class PhoneEars(private val context: Context, private val onLevel: (Float) -> Unit) : Ears {
    private var recognizer: SpeechRecognizer? = null

    override fun listen(heard: Ears.Heard) {
        recognizer?.destroy()
        recognizer = null
        if (!isAvailable(context)) { heard.failed(VoiceProblem.NO_EARS); return }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer = r
        var latest = ""
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partial: Bundle?) { partial.words()?.let { latest = it; heard.partly(it) } }
            override fun onResults(results: Bundle?) { quiet(); heard.finished(results.words() ?: latest) }
            override fun onRmsChanged(db: Float) = onLevel(((db + 2f) / 12f).coerceIn(0f, 1f))
            override fun onError(error: Int) {
                quiet()
                when (error) {
                    // Ending with nothing recognised, after words were already showing, keeps the words.
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> heard.finished(latest)
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> heard.failed(VoiceProblem.NO_MICROPHONE)
                    in NO_LANGUAGE -> heard.failed(VoiceProblem.LANGUAGE_MISSING)
                    else -> heard.failed(VoiceProblem.HEARING)
                }
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = quiet()
            override fun onEvent(type: Int, params: Bundle?) = Unit
        })
        r.startListening(request())
    }

    override fun stop() { recognizer?.stopListening(); quiet() }

    fun destroy() { recognizer?.destroy(); recognizer = null; quiet() }

    private fun quiet() = onLevel(0f)

    private fun Bundle?.words(): String? = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    companion object {
        // Named constants for these arrived in a later platform version than the oldest one supported.
        private const val LANGUAGE_NOT_SUPPORTED = 12
        private const val LANGUAGE_UNAVAILABLE = 13
        /** The errors that mean the phone hasn't got its offline language. */
        val NO_LANGUAGE = setOf(LANGUAGE_NOT_SUPPORTED, LANGUAGE_UNAVAILABLE)

        fun isAvailable(context: Context): Boolean = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

        /** Whether the phone can fetch its offline language when asked ([fetchLanguage]). */
        val canFetchLanguage: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        /** Asks Android to download the offline language. It shows its own progress; no audio is involved. */
        fun fetchLanguage(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isAvailable(context)) return
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            r.triggerModelDownload(request())
            // Closing it now would drop the request before Android's service has picked it up.
            Handler(Looper.getMainLooper()).postDelayed({ r.destroy() }, 60_000)
        }

        private fun request() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // Thinking mid-sentence is normal when talking to something; the default cuts in too soon.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_200L)
        }
    }
}
