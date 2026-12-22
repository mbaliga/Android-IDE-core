package dev.fonebrew.ui.loops

import org.junit.Assert.assertEquals
import org.junit.Test

class LoopSpacingTest {
    @Test fun `steps drawn for a small screen are spread for a dense one`() {
        assertEquals(3f, LoopSpacing.factor(listOf(0f to 0f, 100f to 0f, 200f to 0f), 300f, 90f), 0.001f)
    }

    @Test fun `a loop that already fits is left alone, and so are two steps in one spot`() {
        assertEquals(1f, LoopSpacing.factor(listOf(0f to 0f, 400f to 0f), 300f, 90f), 0f)
        assertEquals(1f, LoopSpacing.factor(listOf(5f to 5f, 5f to 5f), 300f, 90f), 0f)
    }

    @Test fun `the cheaper direction decides`() {
        assertEquals(1.5f, LoopSpacing.factor(listOf(0f to 0f, 10f to 60f), 300f, 90f), 0.001f)
    }
}
