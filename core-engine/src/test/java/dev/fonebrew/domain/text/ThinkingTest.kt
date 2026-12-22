package dev.fonebrew.domain.text

import org.junit.Assert.assertEquals
import org.junit.Test

class ThinkingTest {
    @Test fun `reasoning is set apart from the answer`() {
        assertEquals(Thinking("hm, 4", "It is 4.", false), Thinking.split("<think>\nhm, 4\n</think>\n\nIt is 4."))
        assertEquals(Thinking("hm", "4", false), Thinking.split("hm</think>4"))
        assertEquals(Thinking("", "4", false), Thinking.split("<think>\n\n</think>\n4"))
    }

    @Test fun `while it is still thinking there is no answer`() {
        assertEquals(Thinking("hm", "", true), Thinking.split("<think>hm"))
    }

    @Test fun `ordinary text is left alone, even when it talks about the tags`() {
        for (t in listOf("Plain.", "Use the <think> tag like <think>this</think>.", "")) assertEquals(t, Thinking.answer(t))
    }
}
