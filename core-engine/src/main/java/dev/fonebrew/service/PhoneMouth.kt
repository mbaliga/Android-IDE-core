package dev.fonebrew.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.fonebrew.domain.voice.Mouth

/**
 * Speaks sentences one after another with the phone's offline voice. With no offline voice installed it
 * holds each sentence on screen for about as long as reading it takes, so the conversation still works.
 */
class PhoneMouth(context: Context, private val onVoiceKnown: (Boolean) -> Unit) : Mouth {
    private class Line(val text: String, val started: () -> Unit, val ended: () -> Unit)

    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).build()
    private val lines = LinkedHashMap<String, Line>()
    private var count = 0
    /** Null until the engine has said whether it works. Sentences wait for that. */
    private var speaks: Boolean? = null
    private var engine: TextToSpeech? = null

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            main.post {
                val e = engine ?: return@post
                val ok = status == TextToSpeech.SUCCESS && e.useOfflineVoice()
                if (ok) { e.setAudioAttributes(attributes); e.setOnUtteranceProgressListener(progress) }
                speaks = ok
                onVoiceKnown(ok)
                val waiting = lines.toMap()
                waiting.forEach { (id, line) -> start(id, line) }
            }
        }
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String?) { main.post { lines[id]?.started?.invoke() } }
        override fun onDone(id: String?) = over(id)
        @Deprecated("Replaced by the overload with a code; still abstract in the platform class.")
        override fun onError(id: String?) = over(id)
        override fun onError(id: String?, code: Int) = over(id)
        override fun onStop(id: String?, interrupted: Boolean) = over(id)
    }

    private fun over(id: String?) { main.post { lines.remove(id)?.ended?.invoke() } }

    override fun say(sentence: String, started: () -> Unit, ended: () -> Unit) {
        val id = "s${count++}"
        val line = Line(sentence, started, ended)
        lines[id] = line
        if (speaks != null) start(id, line)
    }

    private fun start(id: String, line: Line) {
        if (speaks == true) {
            audio?.requestAudioFocus(focus)
            if (engine?.speak(line.text, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) over(id)
        } else if (lines.keys.firstOrNull() == id) show(id, line)
    }

    private fun show(id: String, line: Line) {
        line.started()
        main.postDelayed({
            if (lines[id] !== line) return@postDelayed
            lines.remove(id)
            line.ended()
            lines.entries.firstOrNull()?.let { (next, l) -> show(next, l) }
        }, 600L + line.text.length * 45L)
    }

    override fun hush() {
        lines.clear()
        engine?.stop()
        audio?.abandonAudioFocusRequest(focus)
    }

    fun destroy() {
        hush()
        main.removeCallbacksAndMessages(null)
        engine?.shutdown()
        engine = null
    }
}
