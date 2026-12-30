package dev.fonebrew.domain.voice

/** What a voice conversation is doing right now. */
enum class VoicePhase { LISTENING, THINKING, SPEAKING, MUTED, PAUSED, PROBLEM }

data class VoiceState(
    val phase: VoicePhase = VoicePhase.PAUSED,
    /** The words on screen: what it has heard so far, or the sentence being spoken. */
    val words: String = "",
    val problem: VoiceProblem? = null,
)

enum class VoiceProblem {
    /** This phone has no offline speech recognition at all. */
    NO_EARS,
    /** It has, but not for the phone's language yet: it can be fetched. */
    LANGUAGE_MISSING,
    NO_MICROPHONE,
    /** The microphone or the recognizer failed; trying again may work. */
    HEARING,
    /** The model did not answer. */
    REPLY,
}

/** Hears one utterance at a time, on the device. */
interface Ears {
    fun listen(heard: Heard)
    fun stop()

    interface Heard {
        fun partly(text: String)
        /** The person finished. Blank when nobody spoke. */
        fun finished(text: String)
        fun failed(problem: VoiceProblem)
    }
}

/** Says sentences in the order they are given, on the device. */
interface Mouth {
    /** Calls [started] as the sentence begins and [ended] once it is over or cannot be spoken. */
    fun say(sentence: String, started: () -> Unit, ended: () -> Unit)
    fun hush()
}

/** The chat a voice conversation is held in. */
interface VoiceChat {
    fun send(text: String)
    fun stopReply()
}

/**
 * A spoken conversation, turn by turn: listen, send what was said, speak the reply as it is written,
 * listen again. It opens the microphone only between [begin] and [end], never while it is speaking,
 * and it stops listening by itself when nobody has said anything for a few rounds.
 *
 * Everything runs on one thread (the main one). No Android here; JVM-tested with stand-ins.
 */
class VoiceSession(
    private val ears: Ears,
    private val mouth: Mouth,
    private val chat: VoiceChat,
    private val onState: (VoiceState) -> Unit,
) {
    var state = VoiceState()
        private set(value) { field = value; onState(value) }

    private var feed = SentenceFeed()
    private var speaking = 0
    private var replyFinished = false
    private var quietRounds = 0
    // Callbacks from a turn that was interrupted carry an old number and are ignored.
    private var turn = 0
    private var open = false

    fun begin() { open = true; muteAfter = false; listen() }

    fun end() {
        if (!open) return
        open = false
        turn++
        ears.stop()
        mouth.hush()
        state = VoiceState()
    }

    /** The big button: interrupts, or starts listening again when it has stopped. */
    fun tap() {
        if (!open) return
        when (state.phase) {
            VoicePhase.SPEAKING, VoicePhase.THINKING -> { chat.stopReply(); mouth.hush(); listenUnlessMuted() }
            VoicePhase.LISTENING -> ears.stop() // done talking: take what was heard
            VoicePhase.MUTED, VoicePhase.PAUSED, VoicePhase.PROBLEM -> { quietRounds = 0; listenUnlessMuted() }
        }
    }

    /** Muting closes the microphone. A reply being spoken carries on to its end. */
    fun mute(on: Boolean) {
        if (!open) return
        if (on) {
            if (state.phase == VoicePhase.LISTENING || state.phase == VoicePhase.PAUSED || state.phase == VoicePhase.PROBLEM) {
                turn++
                ears.stop()
                state = VoiceState(VoicePhase.MUTED)
            } else muteAfter = true
        } else {
            muteAfter = false
            if (state.phase == VoicePhase.MUTED) listen()
        }
    }

    private var muteAfter = false
    val muted: Boolean get() = muteAfter || state.phase == VoicePhase.MUTED

    /** The app left the screen: the microphone closes at once. */
    fun leave() {
        if (!open) return
        if (state.phase == VoicePhase.LISTENING) { turn++; ears.stop(); state = VoiceState(VoicePhase.PAUSED) }
        // A reply may be spoken to its end, but nothing listens after it until somebody is back.
        else if (state.phase == VoicePhase.THINKING || state.phase == VoicePhase.SPEAKING) pauseAfter = true
    }
    private var pauseAfter = false

    /** The reply so far, each time it grows, and once more when it is [finished]. */
    fun reply(text: String, finished: Boolean) {
        if (!open || (state.phase != VoicePhase.THINKING && state.phase != VoicePhase.SPEAKING) || replyFinished) return
        val mine = turn
        feed.more(text, finished).forEach { sentence ->
            speaking++
            mouth.say(sentence, { if (mine == turn) state = VoiceState(VoicePhase.SPEAKING, sentence) }, { if (mine == turn) { speaking--; next() } })
        }
        if (finished) { replyFinished = true; next() }
    }

    fun replyFailed() {
        if (!open || (state.phase != VoicePhase.THINKING && state.phase != VoicePhase.SPEAKING)) return
        turn++
        mouth.hush()
        state = VoiceState(VoicePhase.PROBLEM, problem = VoiceProblem.REPLY)
    }

    private fun next() {
        if (!replyFinished || speaking > 0) return
        if (!muteAfter && pauseAfter) { pauseAfter = false; turn++; state = VoiceState(VoicePhase.PAUSED) }
        else listenUnlessMuted()
    }

    /** Whatever ended the reply, a microphone that was muted during it stays closed until it is asked for. */
    private fun listenUnlessMuted() {
        if (!muteAfter) return listen()
        muteAfter = false
        turn++
        state = VoiceState(VoicePhase.MUTED)
    }

    private fun listen() {
        pauseAfter = false
        val mine = ++turn
        feed = SentenceFeed()
        speaking = 0
        replyFinished = false
        state = VoiceState(VoicePhase.LISTENING)
        ears.listen(object : Ears.Heard {
            override fun partly(text: String) {
                if (mine == turn && state.phase == VoicePhase.LISTENING) state = state.copy(words = text)
            }

            override fun finished(text: String) {
                if (mine != turn || state.phase != VoicePhase.LISTENING) return
                val said = text.trim()
                if (said.isEmpty()) {
                    if (++quietRounds >= QUIET_ROUNDS) { quietRounds = 0; turn++; state = VoiceState(VoicePhase.PAUSED) } else listen()
                    return
                }
                quietRounds = 0
                state = VoiceState(VoicePhase.THINKING, said)
                chat.send(said)
            }

            override fun failed(problem: VoiceProblem) {
                if (mine == turn) { turn++; state = VoiceState(VoicePhase.PROBLEM, problem = problem) }
            }
        })
    }

    private companion object { const val QUIET_ROUNDS = 3 }
}
