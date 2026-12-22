// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentExcerptTest {
    private fun doc(vararg s: Pair<String, String>) = ReadDocument("Method", DocKind.PDF, s.map { DocSection(it.first, it.second) })

    @Test fun `a short document goes in whole, each place under its name`() {
        val e = DocumentExcerpt.of(doc("Page 1" to "Plan the work.", "Page 2" to "Do it."), 500)
        assertEquals("Page 1\nPlan the work.\n\nPage 2\nDo it.", e.text)
        assertTrue(e.whole)
        assertEquals(2, e.read)
    }

    @Test fun `a long one stops at the last place that fits and says how far it got`() {
        val page = "word ".repeat(200)
        val e = DocumentExcerpt.of(doc("Page 1" to page, "Page 2" to page, "Page 3" to page), 600)
        assertEquals(2, e.read)
        assertEquals(3, e.total)
        assertFalse(e.whole)
        assertTrue(roughTokens(e.text) <= 602)
    }

    @Test fun `a first place that is too long by itself is cut at a word`() {
        val e = DocumentExcerpt.of(doc("Page 1" to "steady ".repeat(2_000)), 100)
        assertTrue(e.text.isNotEmpty() && e.text.endsWith("steady"))
        assertTrue(roughTokens(e.text) <= 100)
        assertFalse(e.whole)
    }

    @Test fun `blank pages are not places and a heading that opens its own text is not said twice`() {
        val e = DocumentExcerpt.of(doc("Page 1" to "  ", "Methods" to "Methods\nAsk three times."), 500)
        assertEquals("Methods\nAsk three times.", e.text)
        assertTrue(e.whole)
    }

    @Test fun `text without spaces is still cut to size`() {
        val cut = DocumentExcerpt.cut("界".repeat(500), 50)
        assertTrue(cut.length in 40..50)
    }

    @Test fun `an empty document gives nothing`() {
        assertEquals("", DocumentExcerpt.of(doc(), 100).text)
    }
}
