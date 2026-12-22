package dev.fonebrew.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceFeedTest {
    /** Feeds [text] a few characters at a time, the way a model writes it. */
    private fun stream(text: String, step: Int = 3): List<String> {
        val feed = SentenceFeed()
        val out = ArrayList<String>()
        for (n in step until text.length step step) out += feed.more(text.substring(0, n), false)
        return out + feed.more(text, true)
    }

    @Test fun `sentences come out whole and once, however they arrive`() {
        val text = "It is ready. Should I start? Yes! Then we go"
        for (step in 1..9) assertEquals(listOf("It is ready.", "Should I start?", "Yes!", "Then we go"), stream(text, step))
    }

    @Test fun `the first sentence is spoken before the reply is finished`() {
        assertEquals(listOf("Done."), SentenceFeed().more("Done. Now the", false))
        assertTrue(SentenceFeed().more("Done.", false).isEmpty())
    }

    @Test fun `a full stop inside a number, a name or a short form is not an end`() {
        assertEquals(listOf("Use 3.5 or fonebrew.dev, e.g. now.", "Ask Dr. Rao."), stream("Use 3.5 or fonebrew.dev, e.g. now. Ask Dr. Rao."))
    }

    @Test fun `marks are not read out, and code is only announced`() {
        assertEquals(listOf("Steps", "Mix it.", "Code block.", "That is all."), stream("## Steps\n1. **Mix** it.\n```kt\nval a = 1.0\nprint(a). b\n```\nThat is all."))
    }

    @Test fun `reasoning is never spoken`() {
        assertEquals(listOf("Four."), stream("<think>Two and two. That is four.</think>\nFour."))
        assertTrue(SentenceFeed().more("<think>Two and two. That", false).isEmpty())
    }

    @Test fun `hindi stops at its own mark`() {
        assertEquals(listOf("काम हो गया।", "आगे बढ़ें"), stream("काम हो गया। आगे बढ़ें", 1))
    }
}
