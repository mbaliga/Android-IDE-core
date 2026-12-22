// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.editor.lex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ColouringTest {
    private val kotlin = Languages.forFileName("A.kt")
    private fun Coloured.said() = runs.map { it.category to text.substring(it.start, it.end) }
    private fun Coloured.sound() {
        var at = 0
        runs.forEach { assertTrue("$it", it.start >= at && it.end > it.start && it.end <= text.length); at = it.end }
    }

    @Test fun `words are found at their own place in the whole text`() {
        val c = Colouring.of("val a = 1\n// why\nval s = \"x\"\n", kotlin)!!
        c.sound()
        assertEquals(
            listOf(TokenCategory.KEYWORD to "val", TokenCategory.NUMBER to "1", TokenCategory.COMMENT to "// why", TokenCategory.KEYWORD to "val", TokenCategory.STRING to "\"x\""),
            c.said(),
        )
    }

    @Test fun `windows line ends do not shift anything`() {
        val c = Colouring.of("val a = 1\r\nval b = 2\r\n", kotlin)!!
        assertEquals(listOf("val", "1", "val", "2"), c.said().map { it.second })
    }

    @Test fun `a comment over several lines is one stretch`() {
        val c = Colouring.of("/* one\n   two */\nval a", kotlin)!!
        c.sound()
        assertEquals("/* one\n   two */", c.said().first().second)
    }

    @Test fun `no kind of word is told apart by color alone`() {
        // What is painted either carries a weight, slant or line, or is known by its own characters.
        val c = Colouring.of("class A { val n = 1; val s = \"a\\n\" } // end", kotlin)!!
        c.runs.forEach { assertTrue("$it", !it.style.isNone || it.category in TokenStyle.glyphIntrinsic) }
    }

    @Test fun `plain and very long texts are left alone`() {
        assertNull(Colouring.of("hello", Languages.forFileName("notes.txt")))
        assertNull(Colouring.of("a".repeat(Colouring.MOST_CHARS + 1), kotlin))
        assertNotNull(Colouring.of("", kotlin))
    }

    @Test fun `every language the editor knows reads its own kind of text soundly`() {
        val text = "# a\nkey: 'v' \"w\" <b c=\"d\">e</b>\n/* x */ function f(a) { return 0x1F }\n\t\"\"\"doc\n"
        Languages.ALL.forEach { l -> Colouring.of(text, l)!!.sound() }
    }

    @Test fun `typing moves the paint after it and keeps the paint before it`() {
        val c = Colouring.of("val a = 1\nval b = 2", kotlin)!!
        val now = c.carriedTo("val abc = 1\nval b = 2")
        now.sound()
        assertEquals(listOf("val", "1", "val", "2"), now.said().map { it.second })
        assertSame(now, now.carriedTo(now.text))
    }

    @Test fun `typing inside a comment keeps it whole and deleting across words lets them go`() {
        val c = Colouring.of("val a // note", kotlin)!!
        assertEquals("// a note", c.carriedTo("val a // a note").said().last().second)
        val cut = c.carriedTo("va note"); cut.sound()
        assertEquals(listOf("va", " note"), cut.said().map { it.second })
        assertTrue(c.carriedTo("").runs.isEmpty())
    }

    @Test fun `a file at the limit is read quickly`() {
        val line = "val name = call(\"text\", 12) // note\n"
        val text = line.repeat(Colouring.MOST_CHARS / line.length)
        Colouring.of(text, kotlin)
        val began = System.nanoTime()
        Colouring.of(text, kotlin)
        assertTrue("took ${(System.nanoTime() - began) / 1_000_000} ms", System.nanoTime() - began < 1_500_000_000)
    }
}
