package dev.fonebrew.domain.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditHistoryTest {
    private val h = EditHistory<String>(most = 3)

    @Test fun `each pause is one step back, and forward again`() {
        h.settle("a"); h.settle("ab"); h.settle("ab"); h.settle("abc")
        assertEquals("ab", h.undo("abc"))
        assertEquals("a", h.undo("ab"))
        assertNull(h.undo("a"))
        assertEquals("ab", h.redo("a"))
        assertEquals("abc", h.redo("ab"))
        assertFalse(h.canRedo)
    }

    @Test fun `a change still being made is what the first undo takes back`() {
        h.settle("a"); h.settle("ab")
        assertEquals("ab", h.undo("abx"))
        assertEquals("abx", h.redo("ab"))
    }

    @Test fun `changing something after an undo forgets what was undone`() {
        h.settle("a"); h.settle("ab"); h.undo("ab"); h.settle("ac")
        assertFalse(h.canRedo)
        assertEquals("a", h.undo("ac"))
    }

    @Test fun `it keeps the last few and starts over for another loop`() {
        listOf("1", "2", "3", "4", "5").forEach(h::settle)
        var at = "5"; while (h.canUndo) at = h.undo(at)!!
        assertEquals("2", at)
        h.startOver(); h.settle("x")
        assertFalse(h.canUndo || h.canRedo)
        assertTrue(h.undo("x") == null)
    }
}
