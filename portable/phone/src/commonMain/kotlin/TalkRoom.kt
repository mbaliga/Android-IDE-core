// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.domain.Role
import dev.fonebrew.domain.voice.Ears
import dev.fonebrew.domain.voice.Mouth
import dev.fonebrew.domain.voice.VoiceChat
import dev.fonebrew.domain.voice.VoicePhase
import dev.fonebrew.domain.voice.VoiceProblem
import dev.fonebrew.domain.voice.VoiceSession
import dev.fonebrew.domain.voice.VoiceState
import dev.fonebrew.ui.GenPhase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** iOS's own speech recogniser, on this device only. Answers on the main thread. */
interface VoiceEars { fun listen(to: Hearing); fun stop() }
/** Where the ears say what they heard. [failed] takes "ears", "language", "microphone" or "hearing". */
class Hearing internal constructor(private val h: Ears.Heard) {
    fun partly(text: String) = h.partly(text)
    fun finished(text: String) = h.finished(text)
    fun failed(why: String) = h.failed(when (why) { "ears" -> VoiceProblem.NO_EARS; "language" -> VoiceProblem.LANGUAGE_MISSING; "microphone" -> VoiceProblem.NO_MICROPHONE; else -> VoiceProblem.HEARING })
}
interface VoiceMouth { fun say(sentence: String, started: () -> Unit, ended: () -> Unit); fun hush() }

class TalkState(val phase: String, val line: String, val words: String, val muted: Boolean, val model: String, val cloud: Boolean, val problem: String?)

/** Talking with the open chat. The turns land in it like any others. */
class TalkRoom internal constructor(private val f: Fonebrew, ears: VoiceEars, mouth: VoiceMouth) {
    private val vm = f.chatModel; private val now = MutableStateFlow(VoiceState()); private val muted = MutableStateFlow(false)
    private var waiting = false; private var before: String? = null; private var watching: Job? = null
    private val session: VoiceSession = VoiceSession(
        object : Ears { override fun listen(heard: Ears.Heard) = ears.listen(Hearing(heard)); override fun stop() = ears.stop() },
        object : Mouth { override fun say(sentence: String, started: () -> Unit, ended: () -> Unit) = mouth.say(sentence, started, ended); override fun hush() = mouth.hush() },
        object : VoiceChat {
            override fun send(text: String) { f.go { ask(text) } }
            override fun stopReply() { waiting = false; vm.stopGeneration() }
        },
    ) { now.value = it; muted.value = mutedNow() }
    private fun mutedNow(): Boolean = runCatching { session.muted }.getOrDefault(false)

    val state: Feed<TalkState> = combine(now, muted, vm.uiState) { v, m, c ->
        val loading = v.phase == VoicePhase.THINKING && c.genPhase == GenPhase.LOADING
        TalkState(v.phase.name.lowercase(), when {
            loading -> "Getting the model ready. The first time takes longest"
            v.phase == VoicePhase.LISTENING -> "Listening"; v.phase == VoicePhase.THINKING -> "Thinking"; v.phase == VoicePhase.SPEAKING -> "Tap to interrupt"
            v.phase == VoicePhase.MUTED -> "Muted. Tap to talk"; v.phase == VoicePhase.PAUSED -> "Tap to talk"; else -> "Tap to try again"
        }, v.words, m, c.activeModelLabel.removePrefix("☁").trim(), c.activeIsCloud, v.problem?.let(::problemLine))
    }.feed(f.scope, TalkState("paused", "Tap to talk", "", false, "", false, null))

    private suspend fun ask(text: String) {
        withTimeoutOrNull(8_000) { vm.uiState.first { it.genPhase == GenPhase.IDLE } }
        before = vm.uiState.value.steps.lastOrNull { it.node.role == Role.ASSISTANT }?.node?.id
        vm.clearError(); waiting = vm.sendSpoken(text)
        if (!waiting) session.replyFailed()
    }
    fun begin() {
        watching = f.go { vm.uiState.collect { s ->
            if (!waiting) return@collect
            val last = s.steps.lastOrNull()?.node
            when {
                s.error != null -> { waiting = false; session.replyFailed() }
                s.isGenerating -> session.reply(s.streamingText.orEmpty(), finished = false)
                s.genPhase == GenPhase.IDLE && last?.role == Role.ASSISTANT && last.id != before -> { waiting = false; session.reply(last.content, finished = true) }
            }
        } }
        session.begin()
    }
    fun tap() = session.tap()
    fun mute(on: Boolean) { session.mute(on); muted.value = session.muted }
    fun leave() = session.leave()
    fun end() { watching?.cancel(); waiting = false; session.end() }
}

/** Speaking instead of typing. [words] gets everything heard so far; [ended] gets what went wrong, or null. */
class Dictation internal constructor(private val ears: VoiceEars) {
    var on = false; private set
    fun begin(words: (String) -> Unit, ended: (String?) -> Unit) {
        on = true
        ears.listen(Hearing(object : Ears.Heard {
            override fun partly(text: String) { if (on) words(text) }
            override fun finished(text: String) { if (on) { on = false; if (text.isNotBlank()) words(text); ended(null) } }
            override fun failed(problem: VoiceProblem) { if (on) { on = false; ended(problemLine(problem)) } }
        }))
    }
    fun end() { if (on) { on = false; ears.stop() } }
}

internal fun problemLine(p: VoiceProblem): String = when (p) {
    VoiceProblem.NO_EARS -> "This device can't turn speech into text by itself, and Fonebrew won't send your voice anywhere."
    VoiceProblem.LANGUAGE_MISSING -> "iOS hasn't got your language for speech on this device yet. Turn on Dictation in Settings, General, Keyboard, and it is fetched once."
    VoiceProblem.NO_MICROPHONE -> "Fonebrew needs the microphone and speech recognition for this. It listens only while you ask it to."
    VoiceProblem.HEARING -> "It couldn't hear you just then."
    VoiceProblem.REPLY -> "The model didn't answer."
}
