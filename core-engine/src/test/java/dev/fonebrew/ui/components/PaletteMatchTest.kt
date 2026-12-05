package dev.fonebrew.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteMatchTest {
    @Test
    fun `slash prefix is emphasised case-insensitively`() {
        assertEquals(listOf(0, 1, 2), slashMatchPositions("/cl", "/clear"))
        assertEquals(listOf(0, 1, 2), slashMatchPositions("/CL", "/clear"))
        assertEquals(listOf(0, 1, 2), slashMatchPositions("  /cl ", "/clear"))
    }

    @Test
    fun `slash with nothing typed or no prefix match emphasises nothing`() {
        assertTrue(slashMatchPositions("", "/clear").isEmpty())
        assertTrue(slashMatchPositions("/x", "/clear").isEmpty())
        assertTrue(slashMatchPositions("/clearer", "/clear").isEmpty())
    }

    @Test
    fun `mention emphasis covers the at sign and the typed letters`() {
        assertEquals(listOf(0, 1, 2), mentionMatchPositions("hey @Sk", "Skeptic"))
        assertEquals(listOf(0), mentionMatchPositions("hey @", "Skeptic"))
        assertEquals(listOf(0, 1), mentionMatchPositions("@s", "Skeptic"))
    }

    @Test
    fun `mention emphasises nothing once the token is closed or does not match`() {
        assertTrue(mentionMatchPositions("hey @Skeptic, thanks", "Skeptic").isEmpty())
        assertTrue(mentionMatchPositions("hey @Op", "Skeptic").isEmpty())
        assertTrue(mentionMatchPositions("no mention", "Skeptic").isEmpty())
    }
}
