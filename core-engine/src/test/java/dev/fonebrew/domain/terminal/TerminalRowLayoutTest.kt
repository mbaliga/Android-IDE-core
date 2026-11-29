package dev.fonebrew.domain.terminal

import dev.fonebrew.domain.remote.term.Cell
import dev.fonebrew.domain.remote.term.PtyChannel
import dev.fonebrew.domain.remote.term.Sgr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalRowLayoutTest {
    private fun rowOf(feed: String, cols: Int = 20): List<Cell> {
        val ch = PtyChannel(rows = 4, cols = cols, maxScrollback = 10)
        ch.onOutput(feed)
        return ch.screen.rowsSnapshot()[0]
    }

    private fun text(row: List<Cell>, cursor: Int = -1) = TerminalRowLayout.runs(row, cursor).joinToString("") { it.text }

    @Test fun `wide character is drawn once and its continuation cell adds nothing`() {
        val row = rowOf("a漢b")
        assertEquals(listOf(1, 2, 0, 1), row.take(4).map { it.width })
        assertEquals("a漢b", text(row))
    }

    @Test fun `emoji and combining marks keep the whole grapheme not just the first UTF-16 unit`() {
        val row = rowOf("x😀éy")
        assertEquals("x😀éy", text(row))
        assertTrue(row.any { it.cluster != null })
    }

    @Test fun `cursor on either half of a wide character highlights the whole character`() {
        val row = rowOf("a漢b")
        for (c in listOf(1, 2)) {
            val runs = TerminalRowLayout.runs(row, c)
            val hit = runs.single { it.atCursor }
            assertEquals("cursor col $c", "漢", hit.text)
            assertEquals(1, hit.startCol)
        }
    }

    @Test fun `styles split runs and column offsets stay truthful after wide characters`() {
        val row = rowOf("漢\u001B[31mred\u001B[0m!")
        val runs = TerminalRowLayout.runs(row, -1)
        assertEquals(listOf("漢", "red", "!"), runs.map { it.text })
        assertEquals(listOf(0, 2, 5), runs.map { it.startCol })   // 漢 occupies columns 0-1
    }

    @Test fun `empty row keeps a blank run and the cursor cell is never trimmed`() {
        val blank = rowOf("")
        assertEquals(" ", text(blank))
        val runs = TerminalRowLayout.runs(blank, 7)
        assertTrue(runs.any { it.atCursor && it.startCol == 7 })
    }

    @Test fun `wide character at the end of the row keeps its glyph`() {
        val row = rowOf("ab漢", cols = 4)
        assertEquals("ab漢", text(row))
    }

    @Test fun `geometry maps pointers to live grid cells and ignores padding and scrollback`() {
        val g = { x: Float, y: Float, sx: Int, sy: Int -> TerminalGeometry.cellAt(x, y, 10, 20, 10, sx, sy, 3, 24, 80) }
        // pad 10, scrollback 3 rows (60px): first live row starts at y = 10 + 60 - scrollY
        assertNull(g(5f, 100f, 0, 0))                 // in the left padding
        assertNull(g(15f, 40f, 0, 0))                 // over scrollback
        assertEquals(0 to 0, g(15f, 75f, 0, 0))
        assertEquals(2 to 5, g(65f, 115f, 0, 0))
        assertEquals(0 to 0, g(15f, 15f, 0, 60))      // scrolled down to the live grid
        assertEquals(0 to 3, g(15f, 75f, 30, 0))      // horizontally scrolled by 3 cells
        assertNull(g(15f, 10f + 60f + 24 * 20f + 1f, 0, 0)) // below the grid
    }
}
