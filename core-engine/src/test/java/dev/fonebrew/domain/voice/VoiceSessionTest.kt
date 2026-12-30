package dev.fonebrew.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSessionTest {
    private class FakeEars : Ears {
        var heard: Ears.Heard? = null
        var opens = 0
        var open = false
        override fun listen(heard: Ears.Heard) { this.heard = heard; opens++; open = true }
        override fun stop() { open = false }
    }

    private class FakeMouth : Mouth {
        val queue = ArrayDeque<Triple<String, () -> Unit, () -> Unit>>()
        var hushes = 0
        override fun say(sentence: String, started: () -> Unit, ended: () -> Unit) { queue.addLast(Triple(sentence, started, ended)); if (queue.size == 1) started() }
        override fun hush() { hushes++; queue.clear() }
        fun finishOne() { val (_, _, ended) = queue.removeFirst(); queue.firstOrNull()?.second?.invoke(); ended() }
    }

    private class FakeChat : VoiceChat {
        val sent = ArrayList<String>()
        var stops = 0
        override fun send(text: String) { sent += text }
        override fun stopReply() { stops++ }
    }

    private val ears = FakeEars()
    private val mouth = FakeMouth()
    private val chat = FakeChat()
    private val session = VoiceSession(ears, mouth, chat) {}
    private val phase get() = session.state.phase

    @Test fun `a whole turn, spoken as it is written, then it listens again`() {
        session.begin()
        ears.heard!!.partly("what time")
        assertEquals("what time", session.state.words)
        ears.heard!!.finished("What time is it?")
        assertEquals(VoicePhase.THINKING, phase)
        assertEquals(listOf("What time is it?"), chat.sent)

        session.reply("It is six. You", false)
        assertEquals(VoiceState(VoicePhase.SPEAKING, "It is six."), session.state)
        session.reply("It is six. You have an hour.", true)
        mouth.finishOne()
        assertEquals("You have an hour.", session.state.words)
        assertEquals(1, ears.opens)
        mouth.finishOne()
        assertEquals(VoicePhase.LISTENING, phase)
        assertEquals(2, ears.opens)
    }

    @Test fun `tapping while it speaks cuts it off and listens`() {
        session.begin(); ears.heard!!.finished("Go on")
        session.reply("One. Two. Three. ", false)
        val late = mouth.queue.first().third
        session.tap()
        assertEquals(1, chat.stops)
        assertEquals(VoicePhase.LISTENING, phase)
        late() // the old sentence reports back afterwards
        session.reply("One. Two. Three. Four.", true) // and so does the old reply
        assertEquals(VoicePhase.LISTENING, phase)
        assertTrue(mouth.queue.isEmpty())
    }

    @Test fun `nobody speaking closes the microphone after a few rounds`() {
        session.begin()
        repeat(3) { ears.heard!!.finished(" ") }
        assertEquals(VoicePhase.PAUSED, phase)
        assertEquals(3, ears.opens)
        assertTrue(chat.sent.isEmpty())
        session.tap()
        assertEquals(VoicePhase.LISTENING, phase)
    }

    @Test fun `muting closes the microphone, and during a reply it waits for the end`() {
        session.begin(); session.mute(true)
        assertFalse(ears.open)
        assertEquals(VoicePhase.MUTED, phase)
        session.mute(false)
        ears.heard!!.finished("Hello")
        session.reply("Hi there. ", false)
        session.mute(true)
        assertTrue(session.muted)
        assertEquals(VoicePhase.SPEAKING, phase)
        session.reply("Hi there. ", true); mouth.finishOne()
        assertEquals(VoicePhase.MUTED, phase)
    }

    @Test fun `interrupting while muted stops the speech and leaves the microphone closed`() {
        session.begin(); ears.heard!!.finished("Hello")
        session.reply("One. Two. ", false); session.mute(true)
        val late = mouth.queue.first().third; val opens = ears.opens
        session.tap()
        assertEquals(1, chat.stops); assertTrue(mouth.queue.isEmpty())
        assertEquals(VoicePhase.MUTED, phase); assertTrue(session.muted)
        late(); session.reply("One. Two. Three.", true)
        assertEquals(VoicePhase.MUTED, phase); assertEquals(opens, ears.opens)
        session.tap()
        assertEquals(VoicePhase.LISTENING, phase); assertFalse(session.muted)
    }

    @Test fun `interrupting before the first word while muted ends muted too`() {
        session.begin(); ears.heard!!.finished("Hello"); session.mute(true); session.tap()
        assertEquals(VoicePhase.MUTED, phase); assertEquals(1, ears.opens)
    }

    @Test fun `a reply that fails while muted is explained, and the tap after it doesn't open the microphone`() {
        session.begin(); ears.heard!!.finished("Hello"); session.mute(true); session.replyFailed()
        assertEquals(VoiceProblem.REPLY, session.state.problem); assertTrue(session.muted)
        session.tap()
        assertEquals(VoicePhase.MUTED, phase); assertEquals(1, ears.opens)
        session.mute(false)
        assertEquals(VoicePhase.LISTENING, phase); assertFalse(session.muted)
    }

    @Test fun `starting again after an end forgets an old mute`() {
        session.begin(); ears.heard!!.finished("Hello"); session.mute(true); session.end(); session.begin()
        assertEquals(VoicePhase.LISTENING, phase); assertFalse(session.muted)
    }

    @Test fun `a reply spoken after leaving isn't followed by listening`() {
        session.begin(); val first = ears.heard; first!!.finished("Hello")
        session.reply("Hi there. ", true); session.leave(); mouth.finishOne()
        assertEquals(VoicePhase.PAUSED, phase); assertTrue("nothing listens again", ears.heard === first)
        session.tap(); assertEquals(VoicePhase.LISTENING, phase)
    }

    @Test fun `leaving the app stops listening, ending stops everything`() {
        session.begin(); session.leave()
        assertFalse(ears.open)
        assertEquals(VoicePhase.PAUSED, phase)
        session.tap(); val heard = ears.heard!!
        session.end()
        heard.finished("too late")
        assertTrue(chat.sent.isEmpty())
        assertFalse(ears.open)
    }

    @Test fun `a reply with nothing to say goes straight back to listening`() {
        session.begin(); ears.heard!!.finished("Hm")
        session.reply("", true)
        assertEquals(VoicePhase.LISTENING, phase)
    }

    @Test fun `problems say which they are and a tap tries again`() {
        session.begin(); ears.heard!!.failed(VoiceProblem.LANGUAGE_MISSING)
        assertEquals(VoiceProblem.LANGUAGE_MISSING, session.state.problem)
        session.tap(); ears.heard!!.finished("Hello"); session.replyFailed()
        assertEquals(VoiceProblem.REPLY, session.state.problem)
    }
}
