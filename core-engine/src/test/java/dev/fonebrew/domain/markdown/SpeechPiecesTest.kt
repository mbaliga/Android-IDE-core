package dev.fonebrew.domain.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechPiecesTest {
    @Test fun aLongAnswerIsCutBetweenSentencesAndLosesNothing() {
        val text = (1..400).joinToString(" ") { "Sentence number $it ends here." }
        val pieces = SpeechPieces.of(text, 3_900)
        assertTrue(pieces.size > 1); assertTrue(pieces.all { it.length <= 3_900 && it.endsWith(".") })
        assertEquals(text, pieces.joinToString(" "))
        assertEquals(listOf("Short."), SpeechPieces.of("Short.", 3_900))
        assertEquals(10_000, SpeechPieces.of("x".repeat(10_000), 3_900).sumOf { it.length })
    }
}
