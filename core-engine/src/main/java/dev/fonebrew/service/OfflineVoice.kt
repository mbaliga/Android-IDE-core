package dev.fonebrew.service

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/**
 * A speech engine may read with a voice that sends the text to a server. Fonebrew never uses one: this
 * keeps the current voice when it works offline, and otherwise moves to the best offline one for the
 * phone's language. False when the phone has none, and then nothing is spoken.
 */
internal fun TextToSpeech.useOfflineVoice(locale: Locale = Locale.getDefault()): Boolean {
    // Engines are other people's apps, and some throw where the platform says they return null.
    val current: Voice? = runCatching { voice }.getOrNull()
    if (current != null && current.isOffline()) return true
    val all: Collection<Voice> = runCatching { voices }.getOrNull().orEmpty()
    val best = all.filter { it.isOffline() && it.locale.language == locale.language }
        .maxWithOrNull(compareBy({ it.locale.country == locale.country }, { it.quality }))
        ?: return false
    return runCatching { setVoice(best) }.getOrDefault(TextToSpeech.ERROR) == TextToSpeech.SUCCESS
}

private fun Voice.isOffline(): Boolean =
    !isNetworkConnectionRequired && features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
