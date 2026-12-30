package dev.fonebrew.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.fonebrew.service.OnDeviceDictation

/** Tap to start, tap to stop. [available] is false where the phone has no offline recognizer. */
@Stable
class DictationControl internal constructor(val available: Boolean) {
    var listening by mutableStateOf(false)
        internal set
    var heard by mutableStateOf("")
        internal set
    internal var toggleImpl: () -> Unit = {}
    fun toggle() = toggleImpl()
}

/** Joins what was already typed with what was just said. */
fun appendSpoken(typed: String, spoken: String): String = when {
    spoken.isBlank() -> typed
    typed.isBlank() -> spoken.trim()
    typed.last().isWhitespace() -> typed + spoken.trim()
    else -> typed + " " + spoken.trim()
}

/**
 * Dictation for a text field, on-device recognizer only. Asks for the microphone the first time it
 * is used and starts listening as soon as the answer is yes, so one tap is enough.
 */
@Composable
fun rememberDictation(onText: (String) -> Unit, onProblem: (String) -> Unit): DictationControl {
    val context = LocalContext.current
    val text by rememberUpdatedState(onText)
    val problem by rememberUpdatedState(onProblem)
    val engine = remember { OnDeviceDictation(context) }
    val control = remember { DictationControl(available = OnDeviceDictation.isAvailable(context)) }
    DisposableEffect(Unit) { onDispose { engine.destroy() } }

    fun begin() {
        engine.destroy() // one recognizer at a time; a finished one is not reusable on every phone
        control.heard = ""
        control.listening = engine.start(
            onPartial = { control.heard = it },
            onFinal = {
                control.listening = false
                control.heard = ""
                text(it)
            },
            onError = {
                control.listening = false
                // What was on the screen already was heard, whatever came after it.
                val heard = control.heard
                control.heard = ""
                if (heard.isNotBlank()) text(heard) else problem(it)
            },
        )
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else problem("Fonebrew needs the microphone to hear you.")
    }
    control.toggleImpl = {
        when {
            control.listening -> engine.stop()
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED -> begin()
            else -> askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    return control
}
