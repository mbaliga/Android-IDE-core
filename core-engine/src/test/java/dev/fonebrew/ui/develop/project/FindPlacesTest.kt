package dev.fonebrew.ui.develop.project

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FindPlacesTest {
    private fun words(line: String, w: String): String {
        val at = line.indexOf(w)
        val (text, marks) = excerpt(line, at, at + w.length)
        return text.substring(marks.first, marks.last + 1)
    }

    @Test fun `the marked words are the ones looked for, however long the line`() {
        assertEquals("tag", words("tag", "tag"))
        assertEquals("tag", words("        val tag = 1", "tag"))
        assertEquals("tag", words("x".repeat(300) + " tag " + "y".repeat(500), "tag"))
        assertTrue(excerpt("x".repeat(300) + "tag", 300, 303).first.startsWith("…"))
        assertEquals("val tag", excerpt("    val tag", 8, 11).first)
    }

    @Test fun `a line and its columns become a place in the text`() {
        val text = "one\ntwo words\nthree"
        assertEquals("words", rangeOf(text, FileSpot("a", 2, 4, 9))!!.let { text.substring(it.start, it.end) })
        assertEquals("three", rangeOf(text, FileSpot("a", 3, 0, 5))!!.let { text.substring(it.start, it.end) })
    }

    @Test fun `a file that has changed since is never read past its end`() {
        assertNull(rangeOf("one\ntwo", FileSpot("a", 9, 0, 3)))
        assertEquals(3, rangeOf("one", FileSpot("a", 1, 1, 40))!!.end)
    }
}
