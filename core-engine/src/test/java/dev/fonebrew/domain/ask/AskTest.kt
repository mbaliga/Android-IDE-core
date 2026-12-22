package dev.fonebrew.domain.ask

import dev.fonebrew.domain.docs.DocKind
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.docs.DocSection
import dev.fonebrew.domain.docs.Passage
import dev.fonebrew.domain.docs.ReadDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AskTest {
    private fun doc(id: String, vararg sections: String) =
        DocSearch(id, ReadDocument(id, DocKind.TEXT, sections.mapIndexed { i, t -> DocSection("Part ${i + 1}", t) }, sections.size))

    private fun source(n: Int) = AskSource(n, Passage("d", "Plan", n, "Page $n", "text $n", n))

    @Test fun `a question is worth answering and a lone word is not`() {
        fun worth(t: String) = Ask.worthAnswering(t, DocSearch.subject(t))
        assertTrue(worth("When did we pick the caterer?"))
        assertTrue(worth("scaffold inspection rules"))
        assertFalse(worth("gradle"))
        assertFalse("nothing in it to look for", worth("what is this about?"))
    }

    @Test fun `the search looks for any of its own words, never a command`() {
        assertEquals("caterer OR friday", Ask.anyOf(DocSearch.subject("Is the caterer not on Friday or what?")))
    }

    @Test fun `the best passages come first, wherever they are`() {
        val chat = doc("chat", "The caterer confirmed for Friday at noon.", "Print the badges.")
        val plan = doc("plan", "Every scaffold is inspected every seven days.", "Friday is a half day on site.")
        val best = DocSearch.bestAcross(listOf(plan, chat), "Which day is the caterer confirmed, Friday?", budget = 2000, most = 8)
        assertEquals("chat", best.first().docId)
        assertEquals("Part 1", best.first().label)
        assertTrue("what shares nothing is left out", best.none { "badges" in it.text || "scaffold" in it.text })
    }

    @Test fun `nothing is made up when nothing fits`() {
        assertEquals(emptyList<Passage>(), DocSearch.bestAcross(listOf(doc("plan", "Every scaffold is inspected.")), "Who won the cricket?", 2000, 8))
        assertEquals(emptyList<Passage>(), DocSearch.bestAcross(emptyList(), "Who won?", 2000, 8))
    }

    @Test fun `it stays inside its budget and its number of places`() {
        val many = doc("many", *Array(30) { "The caterer said ${"word ".repeat(40)} number $it." })
        val best = DocSearch.bestAcross(listOf(many), "caterer", budget = 300, most = 8)
        assertTrue(best.sumOf { DocSearch.cost(it) } <= 300)
        assertEquals(8, DocSearch.bestAcross(listOf(many), "caterer", budget = 100_000, most = 8).size)
    }

    @Test fun `an answer's numbers lead back to its places`() {
        val given = listOf(source(1), source(2), source(3))
        assertEquals(listOf(3, 1), Ask.named("Friday [3]. The hall is booked [1, 3], and [9] is not a place.", given).map { it.number })
        assertEquals(emptyList<AskSource>(), Ask.named("It doesn't say.", given))
    }

    @Test fun `the prompt numbers every place`() {
        val p = Ask.prompt("Which day?", listOf(source(1), source(2)))
        assertTrue(p.startsWith("[1] Plan, Page 1\ntext 1\n\n[2] Plan, Page 2\n"))
        assertTrue(p.endsWith("Question: Which day?"))
    }
}
