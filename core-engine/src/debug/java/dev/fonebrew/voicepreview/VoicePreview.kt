package dev.fonebrew.voicepreview

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.fonebrew.domain.voice.VoicePhase
import dev.fonebrew.ui.theme.FonebrewTheme
import dev.fonebrew.ui.voice.VoiceFace
import dev.fonebrew.ui.voice.voiceLine

/**
 * Draws the voice screen in [activity] with made-up words, for pictures: an emulator has no speech
 * recognizer to hold a real conversation with. Debug builds only; nothing in the app calls it.
 */
fun showVoicePreview(activity: Activity, phase: VoicePhase, words: String) {
    (activity as ComponentActivity).setContent {
        FonebrewTheme {
            VoiceFace(
                model = "Qwen3 4B, on this phone", cloud = false, phase = phase, words = words, line = voiceLine(phase, false),
                level = 0.6f, silent = false, muted = false, action = null, onAction = {}, onTap = {}, onMute = {}, onEnd = {},
            )
        }
    }
}
