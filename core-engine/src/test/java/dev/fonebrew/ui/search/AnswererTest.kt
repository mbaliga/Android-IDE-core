package dev.fonebrew.ui.search

import dev.fonebrew.domain.ask.AskSource
import dev.fonebrew.domain.council.Generator
import dev.fonebrew.domain.docs.Passage
import dev.fonebrew.domain.loop.StreamingGenerator
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.ui.chatharness.ECHO_A
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswererTest {
    private val places = listOf(1, 2).map { AskSource(it, Passage("d", "Plan", it, "Page $it", "text", it)) }

    private class Writes(vararg val parts: String) : StreamingGenerator {
        var asked = ""
        override suspend fun stream(system: String, user: String, onDelta: suspend (String) -> Unit): String {
            asked = user
            parts.forEach { onDelta(it) }
            return parts.joinToString("")
        }
    }

    private fun answerer(spec: ModelSpec? = ECHO_A, busy: Boolean = false, found: List<AskSource> = places, writer: Generator? = Writes("ok")) =
        Answerer(flowOf(spec), { spec }, { busy }, { _, _ -> found }, { writer })

    private fun run(a: Answerer) = runBlocking { a.answer("Which day?").toList() }

    @Test fun `it looks, writes, and ends on the places the answer names`() {
        val writer = Writes("Friday ", "[2].")
        val states = run(answerer(writer = writer))
        assertEquals(AskState.Looking, states.first())
        assertEquals(listOf("", "Friday ", "Friday [2].", "Friday [2]."), states.drop(1).map { (it as AskState.Answer).text })
        val end = states.last() as AskState.Answer
        assertTrue(end.done && end.named)
        assertEquals(listOf(2), end.sources.map { it.number })
        assertTrue(writer.asked.startsWith("[1] Plan, Page 1"))
    }

    @Test fun `an answer that names no place shows all it was given, and says so`() {
        val end = run(answerer(writer = Writes("It doesn't say."))).last() as AskState.Answer
        assertFalse(end.named)
        assertEquals(places, end.sources)
    }

    @Test fun `no model is asked when nothing was found`() {
        val writer = Writes("made up")
        assertEquals(listOf(AskState.Looking, AskState.NothingFound), run(answerer(found = emptyList(), writer = writer)))
        assertEquals("", writer.asked)
    }

    @Test fun `it says what stands in the way`() {
        assertEquals("Choose a model in Chat first, then ask again.", (run(answerer(spec = null)).single() as AskState.Failed).reason)
        assertTrue((run(answerer(busy = true)).single() as AskState.Failed).reason.startsWith("Your model is still answering"))
        val broken = object : StreamingGenerator { override suspend fun stream(system: String, user: String, onDelta: suspend (String) -> Unit): String = throw IllegalStateException("out of memory") }
        assertEquals("This phone ran out of memory for that. Close other apps, or use a smaller model.", (run(answerer(writer = broken)).last() as AskState.Failed).reason)
        assertTrue((run(answerer(writer = Writes(" "))).last() as AskState.Failed).reason.endsWith("stopped without an answer."))
    }
}
