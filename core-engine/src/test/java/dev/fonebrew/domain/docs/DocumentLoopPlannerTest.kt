package dev.fonebrew.domain.docs

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.council.Generator
import dev.fonebrew.domain.loop.GraphRunner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentLoopPlannerTest {
    private class Scripted(vararg val replies: String) : Generator {
        val asked = ArrayList<Pair<String, String>>()
        override suspend fun complete(system: String, user: String): String {
            asked += system to user
            return replies[minOf(asked.size - 1, replies.size - 1)]
        }
    }

    private fun doc(pages: Int, words: Int = 60) = ReadDocument("Plan", DocKind.PDF, (1..pages).map { p ->
        DocSection("Page $p", "Rule $p. " + (1..words).joinToString(" ") { "text$it" })
    })

    private val good = """
        **LOOP:** Weekly scaffold check
        GOAL: A signed list of what passed and what didn't.
        1. STEP: List scaffolds | List every scaffold on site with its tag. | 3-5
        - STEP 2: Inspect | Go through the seven day checks for each. | [4], 9, 400
        CHECK: Every scaffold has a result and a date.

        LOOP: Ladder briefing
        GOAL: A two minute talk.
        STEP: Write it | Use the one in four rule.
        """.trimIndent()

    @Test fun `reads dressed up lines and drops places that don't exist`() {
        val loops = DocumentLoopPlanner.parse(good, 18)
        assertEquals(listOf("Weekly scaffold check", "Ladder briefing"), loops.map { it.name })
        assertEquals(listOf(2, 3, 4), loops[0].steps[0].sections)
        assertEquals(listOf(3, 8), loops[0].steps[1].sections)
        assertEquals("Go through the seven day checks for each.", loops[0].steps[1].instruction)
        assertEquals(emptyList<Int>(), loops[1].steps[0].sections)
        assertTrue(loops[1].check.isNotBlank())
        assertTrue(DocumentLoopPlanner.parse("I think you should inspect things.", 18).isEmpty())
    }

    @Test fun `a short document is read whole in one go`() = runBlocking {
        val model = Scripted(good)
        val r = DocumentLoopPlanner(model, 4000).plan(DocSearch("d", doc(6))) as PlanResult.Ok
        assertEquals(1, model.asked.size)
        assertTrue(model.asked[0].second.contains("[6] Page 6"))
        assertEquals(6 to 6, r.sectionsRead to r.sectionsTotal)
    }

    @Test fun `a long one is read in pieces that each fit, and says how much it read`() = runBlocking {
        val model = object : Generator {
            val sizes = ArrayList<Int>()
            override suspend fun complete(system: String, user: String): String {
                sizes += roughTokens(user)
                return if (user.contains("NOTES FROM")) good else "[1] a rule"
            }
        }
        val said = ArrayList<String>()
        val r = DocumentLoopPlanner(model, 1200).plan(DocSearch("d", doc(200, 300)), "a weekly check") { said += it } as PlanResult.Ok
        assertTrue(model.sizes.size in 3..(DocumentLoopPlanner.MAX_BATCHES + 2))
        assertTrue("${model.sizes}", model.sizes.all { it < 1500 })
        assertTrue(r.sectionsRead < r.sectionsTotal)
        assertTrue(said.first().startsWith("Reading page"))
    }

    @Test fun `asks once more, then says so`() = runBlocking {
        val r = DocumentLoopPlanner(Scripted("Sure! Here is a plan."), 4000).plan(DocSearch("d", doc(2)))
        assertTrue(r is PlanResult.Failed)
        val second = DocumentLoopPlanner(Scripted("nonsense", good), 4000).plan(DocSearch("d", doc(18)))
        assertTrue(second is PlanResult.Ok)
    }

    @Test fun `the loop it builds is a valid file, runs, and goes round once when the check fails`() = runBlocking {
        val document = doc(18)
        val proposed = DocumentLoopPlanner.parse(good, 18).first()
        val loop = DocumentLoopPlanner.build(proposed, "d", document, "L1", "Test model", "2026-12-22", 5L)
        val graph = BpmnArchive.read(loop.bpmnXml!!)
        assertEquals(graph, BpmnArchive.read(BpmnArchive.write(graph)))
        val start = graph.node("start")!!
        assertEquals("Pages 3 to 5 and 9", start.ext[DocLoopKeys.PLACES])
        assertEquals("A signed list of what passed and what didn't.", start.ext["objective"])

        val search = DocSearch("d", document)
        val model = Scripted("list", "first try", "REFINE no dates", "second try", "APPROVE done, with dates")
        val result = GraphRunner({ node ->
            GroundedGenerator(model, search, DocLoopKeys.sections(node.ext), 800, proposed.goal)
        }).run(graph, "check them")
        assertTrue(result.reachedEnd)
        assertEquals(listOf("step1", "step2", "check", "step2", "check"), result.steps.map { it.nodeId })
        assertTrue(model.asked[0].second.contains("[Page 3]"))
        assertTrue(model.asked[0].second.contains("Rule 4."))
    }
}
