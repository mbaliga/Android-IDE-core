package dev.fonebrew.domain.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SnippetTextTest {
    @Test fun `marks go, words stay`() {
        assertEquals("Two days is enough. Saturday: Virupaksha temple at dawn", SnippetText.clean("Two days is enough.\n\n**Saturday:** Virupaksha temple at `dawn`"))
        assertEquals("Plan Bring water", SnippetText.clean("## Plan\n> Bring ~~water~~"))
        assertEquals("see the map for more", SnippetText.clean("see [the map](https://example.org/a_b) for more"))
    }

    @Test fun `a pair cut in half goes too`() = assertEquals("day: walk", SnippetText.clean("day:** walk"))

    @Test fun `what isn't formatting is left alone`() {
        assertEquals("2 * 3 = 6 and snake_case, issue #12, a > b? no", SnippetText.clean("2 * 3 = 6 and snake_case, issue #12, a > b? no"))
        assertEquals("", SnippetText.clean("  "))
    }
}
