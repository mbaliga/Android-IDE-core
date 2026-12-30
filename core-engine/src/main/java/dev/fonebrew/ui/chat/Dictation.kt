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
import dev.fonebrew.service.PhoneEars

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

/** That the phone hasn't got its offline language, and what to do about it: [get] where it can be fetched from here. */
internal fun noLanguageText(canFetch: Boolean, get: String): String =
    "This phone hasn't got its offline language for speech yet. " + if (canFetch) get else "Add it in the phone's settings, under voice input."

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
    // Set once the offline language is missing: the next tap fetches it, as the words on the screen say.
    val offered = remember { mutableStateOf(false) }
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
            onNoLanguage = {
                control.listening = false
                control.heard = ""
                offered.value = PhoneEars.canFetchLanguage
                problem(noLanguageText(PhoneEars.canFetchLanguage, "Tap the microphone again to get it."))
            },
        )
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else problem("Fonebrew needs the microphone to hear you.")
    }
    control.toggleImpl = {
        when {
            control.listening -> engine.stop()
            offered.value -> { offered.value = false; PhoneEars.fetchLanguage(context); problem("Android is getting it. Tap the microphone when it is done.") }
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED -> begin()
            else -> askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    return control
}
