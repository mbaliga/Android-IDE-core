package dev.fonebrew.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindToggleSpecsTest {
    private val none = InChatFindPresenter.FindOptions()

    @Test
    fun `every toggle has a glyph and a word so state never rides on hue`() {
        val specs = findToggleSpecs(none)
        assertEquals(listOf("Aa", "ab", ".*"), specs.map { it.glyph })
        assertEquals(listOf("CASE", "WORD", "REGEX"), specs.map { it.word })
        assertTrue(specs.none { it.checked })
    }

    @Test
    fun `checked flags follow the options`() {
        val specs = findToggleSpecs(InChatFindPresenter.FindOptions(caseSensitive = true, useRegex = true))
        assertEquals(listOf(true, false, true), specs.map { it.checked })
    }

    @Test
    fun `withToggled flips only the named option and flips back`() {
        for (kind in FindOptionKind.values()) {
            val on = none.withToggled(kind)
            assertEquals(1, findToggleSpecs(on).count { it.checked })
            assertTrue(findToggleSpecs(on).single { it.checked }.kind == kind)
            assertEquals(none, on.withToggled(kind))
        }
    }

    @Test
    fun `ranges flatten to sorted distinct positions and clamp to the text`() {
        assertEquals(listOf(1, 2, 3, 6), rangesToPositions(listOf(1..3, 6..6), 10))
        assertEquals(listOf(0, 1, 2), rangesToPositions(listOf(0..1, 1..2), 3))
        assertEquals(listOf(8, 9), rangesToPositions(listOf(8..20), 10))
        assertTrue(rangesToPositions(listOf(12..14), 10).isEmpty())
        assertTrue(rangesToPositions(emptyList(), 10).isEmpty())
        assertEquals(listOf(0), rangesToPositions(listOf(-3..0), 5))
    }
}
