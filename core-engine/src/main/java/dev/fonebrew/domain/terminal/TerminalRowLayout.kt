package dev.fonebrew.domain.terminal

import dev.fonebrew.domain.remote.term.Cell
import dev.fonebrew.domain.remote.term.Sgr

/** A run of consecutive cells drawn with one style. [text] is whole graphemes; [startCol] is the first cell's column. */
data class RowRun(val startCol: Int, val text: String, val sgr: Sgr, val atCursor: Boolean)

/**
 * Turns one terminal row into styled runs, reading each cell's full [Cell.glyph] and [Cell.width]
 * instead of only `Cell.char` (the old renderer dropped combining marks and the second UTF-16 unit of
 * every emoji, and drew the right half of a wide character as a stray blank).
 *
 * Rules (the cell grid is the truth; a renderer must not shift later columns):
 *  - a width-0 cell is the right half of the wide character to its left and contributes NO text;
 *  - a width-2 cell contributes its glyph once;
 *  - the cursor sitting on either half of a wide character highlights the whole character;
 *  - trailing untouched cells are dropped, but never the cursor cell;
 *  - an empty row still yields one blank run so it keeps its line height.
 * Pure; JVM-tested. How a given font draws a wide glyph is a rendering concern owner-verified on device.
 */
object TerminalRowLayout {
    fun runs(row: List<Cell>, cursorCol: Int): List<RowRun> {
        // Map the cursor off a continuation cell onto the character's lead cell.
        var cursor = cursorCol
        while (cursor > 0 && cursor < row.size && row[cursor].width == 0) cursor--
        val lastInk = row.indexOfLast { (it.char != ' ' || it.cluster != null || it.sgr != Sgr.DEFAULT) && it.width != 0 || (it.width == 0 && it.sgr != Sgr.DEFAULT) }
        val lastCol = maxOf(lastInk, cursor)
        if (lastCol < 0) return listOf(RowRun(0, " ", Sgr.DEFAULT, false))
        // include the continuation cell of a wide character that ends the row
        val end = minOf(row.size, lastCol + 1 + if (row.getOrNull(lastCol)?.width == 2) 1 else 0)

        val out = ArrayList<RowRun>()
        var i = 0
        while (i < end) {
            val sgr = row[i].sgr
            val atCursor = i == cursor
            val sb = StringBuilder()
            val start = i
            var j = i
            while (j < end) {
                val cell = row[j]
                if (j != i && (cell.sgr != sgr || j == cursor || atCursor)) break
                if (cell.width != 0) sb.append(cell.glyph)
                j++
            }
            // A run that is only continuation cells (a stray) has no text; skip it rather than emit "".
            if (sb.isNotEmpty()) out += RowRun(start, sb.toString(), sgr, atCursor)
            i = j
        }
        return out.ifEmpty { listOf(RowRun(0, " ", Sgr.DEFAULT, false)) }
    }
}

/** Where a pointer landed, in grid cells. */
object TerminalGeometry {
    /**
     * Pointer position inside the terminal panel → the live-grid cell under it, or null when it is over
     * the padding, the scrollback above the live grid, or outside the grid. [scrollX]/[scrollY] are the
     * scroll offsets of the content; [scrollbackRows] the rows drawn above the live grid.
     */
    fun cellAt(
        x: Float, y: Float, cellW: Int, cellH: Int, padPx: Int,
        scrollX: Int, scrollY: Int, scrollbackRows: Int, rows: Int, cols: Int,
    ): Pair<Int, Int>? {
        if (cellW <= 0 || cellH <= 0) return null
        val cx = x - padPx + scrollX
        val cy = y - padPx + scrollY - scrollbackRows * cellH
        if (cx < 0 || cy < 0) return null
        val col = (cx / cellW).toInt(); val row = (cy / cellH).toInt()
        return if (row in 0 until rows && col in 0 until cols) row to col else null
    }
}
