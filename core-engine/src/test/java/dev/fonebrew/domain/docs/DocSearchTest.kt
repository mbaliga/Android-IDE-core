package dev.fonebrew.domain.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocSearchTest {
    private val filler = (1..150).joinToString(" ") { "The river ran past field $it." }
    private val doc = ReadDocument(
        "Site plan", DocKind.PDF,
        (1..30).map {
            DocSection("Page $it", when (it) {
                4 -> "Scaffolds must be inspected every seven days by a competent person. $filler"
                9 -> "Ladder angle is one out for every four up."
                else -> filler
            })
        },
    )
    private val search = DocSearch("d1", doc)

    @Test fun `finds the page that answers, through word endings`() {
        assertEquals("Page 4", search.ranked("How often do I inspect a scaffold?").first().first.label)
        assertEquals("Page 9", search.ranked("angle for ladders").first().first.label)
    }

    @Test fun `naming a page fetches that page`() {
        assertEquals("Page 17", search.ranked("what does page 17 say").first().first.label)
        assertTrue(search.ranked("page 17").take(1).none { it.first.label == "Page 1" })
    }

    @Test fun `a small document goes in whole and a large one stays inside its budget`() {
        val small = DocSearch("s", ReadDocument("s", DocKind.TEXT, listOf(DocSection("Part 1", "short"))))
        assertEquals(1, DocSearch.select(listOf(small), "unrelated", 2000).size)
        for (q in listOf("inspect scaffold", "summarise this", "zzz")) {
            val got = DocSearch.select(listOf(search), q, 1500)
            assertTrue(got.isNotEmpty())
            assertTrue(got.sumOf(DocSearch::cost) <= 1500)
            assertEquals(got.map { it.order }.sorted(), got.map { it.order })
        }
    }

    @Test fun `a summary sees the whole length of the document`() {
        val labels = DocSearch.select(listOf(search), "Summarise this", 3000).map { it.section }
        assertEquals(0, labels.first())
        assertTrue(labels.last() > 20)
    }

    @Test fun `a step's own places come before better matches elsewhere`() {
        val got = DocSearch.select(listOf(search), "inspect scaffold", 700, mapOf("d1" to setOf(8)))
        assertTrue(got.any { it.label == "Page 9" })
    }

    @Test fun `one passage larger than the budget is cut, not dropped`() {
        val got = DocSearch.select(listOf(search), "inspect scaffold", 120)
        assertEquals(1, got.size)
        assertTrue(roughTokens(got.single().text) <= 120)
    }

    @Test fun `chunks cover all the text`() {
        val text = (1..1000).joinToString(" ") { "w$it" }
        val chunks = DocSearch.chunks(text)
        assertTrue(chunks.first().startsWith("w1 "))
        assertTrue(chunks.last().endsWith("w1000"))
        val seen = chunks.flatMap { it.split(' ') }.toSet()
        assertEquals(1000, seen.size)
    }

    @Test fun `places read the way a person would say them`() {
        assertEquals("Pages 3 to 5", Grounding.placesText(listOf("Page 3", "Page 4", "Page 5")))
        assertEquals("Page 3", Grounding.placesText(listOf("Page 3", "Page 3")))
        assertEquals("Pages 1, 4 to 6 and 9", Grounding.placesText(listOf("Page 1", "Page 4", "Page 5", "Page 6", "Page 9")))
        assertEquals("Slides 2 and 3", Grounding.placesText(listOf("Slide 2", "Slide 3")))
        assertEquals("Setup, Ports", Grounding.placesText(listOf("Setup", "Ports")))
        assertEquals("Setup, Ports, Users and 1 more", Grounding.placesText(listOf("Setup", "Ports", "Users", "Logs")))
    }

    @Test fun `the budget leaves room to answer`() {
        assertEquals(1638, Grounding.budget(4096, 500))
        assertEquals(300, Grounding.budget(2048, 1900))
        assertEquals(12_000, Grounding.budget(200_000, 100))
    }

    @Test fun `metadata survives a round trip and junk`() {
        val refs = listOf(DocRef("a", "One \"two\""))
        assertEquals(refs, DocMetadata.decodeRefs(DocMetadata.encodeRefs(refs)))
        val places = listOf(DocPlace("a", "One", 3, "Page 4"))
        assertEquals(places, DocMetadata.decodePlaces(DocMetadata.encodePlaces(places)))
        assertTrue(DocMetadata.decodeRefs("{nope").isEmpty())
    }

    @Test fun `the prompt names its places`() {
        val p = Grounding.prompt("When?", search.ranked("scaffold inspected").take(1).map { it.first })
        assertTrue(p.contains("[Page 4]"))
        assertTrue(p.endsWith("When?"))
        assertEquals("When?", Grounding.prompt("When?", emptyList()))
    }
}
