package dev.fonebrew.domain.tree

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CutShortTest {
    @Test fun `an answer that broke off says so and why`() {
        val m = CutShort.brokeOff("The connection was lost part of the way. Try again.")
        assertEquals("It broke off here. The connection was lost part of the way. Try again.", CutShort.line(m))
        assertEquals("The answer broke off before it was done.", CutShort.notice(m))
        assertEquals("a chat that only knows the old marks still reads it as cut", "true", m[Conversations.INTERRUPTED_KEY])
    }

    @Test fun `the older marks still read as they did`() {
        assertEquals("You stopped it here", CutShort.line(mapOf("stopped" to "true")))
        assertNull(CutShort.notice(mapOf("stopped" to "true")))
        val closed = mapOf("stopped" to "true", Conversations.INTERRUPTED_KEY to "true")
        assertEquals("It stopped here", CutShort.line(closed))
        assertEquals("The app was closed while this was being written.", CutShort.notice(closed))
        assertNull(CutShort.line(emptyMap()))
        assertNull(CutShort.notice(emptyMap()))
    }

    @Test fun `text that goes on to another step says it is only a part`() {
        assertEquals("one two\n\n[Not finished: It reached the longest answer it may give.]", CutShort.marked("one two\n", CutShort.LONGEST))
    }

    @Test fun `a long chat keeps how it began and where it got to`() {
        val chat = (1..5_000).joinToString("\n") { "User: line $it" }
        val fit = SummaryRoom.fit(chat, 4_096)
        org.junit.Assert.assertTrue(fit.length <= (4_096 - 1_024) * 3)
        org.junit.Assert.assertTrue(fit.startsWith("User: line 1\n") && fit.endsWith("User: line 5000") && "[The middle is left out.]" in fit)
        assertEquals("short", SummaryRoom.fit("short", 4_096))
    }
}
