package dev.fonebrew.domain.council

import org.junit.Assert.assertEquals
import org.junit.Test

class WhoAnswersTest {
    @Test fun `it follows from who is on`() {
        assertEquals(WhoAnswers.ONE, WhoAnswers.from(0, false, 3))
        assertEquals(WhoAnswers.ONE, WhoAnswers.from(1, false, 3))
        assertEquals(WhoAnswers.VOICES, WhoAnswers.from(2, false, 1))
        assertEquals(WhoAnswers.MODELS, WhoAnswers.from(2, true, 2))
        assertEquals("one model can't be every model", WhoAnswers.ONE, WhoAnswers.from(0, true, 1))
    }

    @Test fun `it is said in one sentence`() {
        assertEquals("Qwen answers.", WhoAnswers.line(emptyList(), false, 1, "Qwen"))
        assertEquals("The model you choose answers.", WhoAnswers.line(emptyList(), false, 0, null))
        assertEquals("Qwen answers alone until a second voice is on.", WhoAnswers.line(listOf("Skeptic"), false, 1, "Qwen"))
        assertEquals("Ada and Bo answer, one after the other.", WhoAnswers.line(listOf("Ada", "Bo"), false, 1, "Qwen"))
        assertEquals("Ada, Bo and Cy answer, one after another.", WhoAnswers.line(listOf("Ada", "Bo", "Cy"), false, 1, "Qwen"))
        assertEquals("Ada, Bo and 3 more answer, one after another.", WhoAnswers.line(listOf("Ada", "Bo", "Cy", "Di", "Ed"), false, 1, "Qwen"))
        assertEquals("Both of your models answer, one after the other.", WhoAnswers.line(listOf("Ada"), true, 2, "Qwen"))
        assertEquals("All 4 of your models answer, one after another.", WhoAnswers.line(emptyList(), true, 4, "Qwen"))
    }
}
