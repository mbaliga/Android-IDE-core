package dev.fonebrew.domain.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunOnTest {
    @Test fun `a model caught in a loop is cut off where it began`() {
        val said = "The tests pass now. When they pass, commit. "
        val at = RunOn.from(said + "After the commit, finish. ".repeat(40))
        assertTrue("$at", at in said.length..said.length + 2 * "After the commit, finish. ".length)
        assertTrue(RunOn.from("Nothing left. " + "[END] ".repeat(200)) in 1..30)
        assertTrue(RunOn.from("x" + "\n".repeat(700)) > 0)
    }

    @Test fun `code that repeats itself as code does is left alone`() {
        assertEquals(-1, RunOn.from(""))
        assertEquals(-1, RunOn.from("=".repeat(120)))
        assertEquals(-1, RunOn.from("    0, 0, 0, 0,\n".repeat(20)))
        assertEquals(-1, RunOn.from((1..200).joinToString("\n") { "        self.assertEqual(page($it), $it)" }))
        assertEquals(-1, RunOn.from("a line that is long enough to matter, and is then said a second time\n".repeat(5)))
    }

    @Test fun `a whole function said again and again counts as well`() {
        val piece = "---\nreplace with:\ndef page(items, number, size):\n    start = (number - 1) * size\n    return items[start:start + size]\n\n\ndef page_count(items, size):\n    return len(items) // size + (1 if len(items) % size != 0 else 0)\n"
        assertTrue(RunOn.from("path: pages.py\n" + piece.repeat(4)) in 1..(piece.length * 2))
        assertEquals(-1, RunOn.from(piece.repeat(2)))
    }
}
