// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.council

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.loop.DistillResult
import dev.fonebrew.domain.loop.Distiller
import dev.fonebrew.domain.loop.GraphRunResult
import dev.fonebrew.domain.loop.GraphRunner
import dev.fonebrew.domain.loop.LoopTrial
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the four loops every install starts with, and some made from a description, and looks at who was asked what. */
class PatternRunTest {
    private class Asked(val node: String, val told: String, val given: String)
    private val asked = ArrayList<Asked>()

    /** As the app keeps it: written to a file and read again. */
    private suspend fun run(graph: BpmnGraph, answer: (String, Int) -> String = { id, n -> "<$id/$n>" }): GraphRunResult {
        asked.clear()
        val times = HashMap<String, Int>()
        return GraphRunner({ node -> Generator { system, user -> asked += Asked(node.id, system, user); answer(node.id, times.merge(node.id, 1, Int::plus)!!) } })
            .run(BpmnArchive.read(BpmnArchive.write(graph)), "What is it?")
    }
    private val voices get() = asked.joinToString(" ") { it.node }

    @Test fun `mixture of agents asks three proposers and the aggregator in each of three layers`() = runTest {
        val r = run(PatternLibrary.mixtureOfAgents.graph)
        assertTrue(r.stoppedBecause, r.reachedEnd)
        assertEquals(List(3) { "moa_p0 moa_p1 moa_p2 moa_agg" }.joinToString(" "), voices)
        assertTrue((0..2).all { "<moa_p$it/1>" in asked[3].given })
        assertTrue("a layer starts from the aggregate", "<moa_agg/1>" in asked[4].given)
        assertEquals("<moa_agg/3>", r.finalOutput)
    }

    @Test fun `self-consistency asks three times without showing one the others, then votes`() = runTest {
        val r = run(PatternLibrary.selfConsistency.graph)
        assertTrue(r.stoppedBecause, r.reachedEnd)
        assertEquals("sc_s0 sc_s1 sc_s2 sc_vote", voices)
        assertTrue(asked.take(3).none { "<sc_s" in it.given }); assertTrue((0..2).all { "<sc_s$it/1>" in asked[3].given })
        assertTrue("most of them" in asked[3].told)
    }

    @Test fun `reflexion tries again with the feedback until the evaluator approves`() = runTest {
        val r = run(PatternLibrary.reflexion.graph) { id, n -> if (id == "rx_eval" && n == 2) "APPROVE. It holds." else "<$id/$n>" }
        assertTrue(r.stoppedBecause, r.reachedEnd)
        assertEquals("rx_actor rx_eval rx_reflect rx_actor rx_eval", voices)
        assertTrue("begin your answer with APPROVE" in asked[1].told); assertTrue("<rx_reflect/1>" in asked[3].given)
    }

    @Test fun `reflexion ends after its tries when nothing is approved`() = runTest {
        val r = run(PatternLibrary.reflexion.graph)
        assertTrue(r.stoppedBecause, r.reachedEnd)
        assertEquals(4, asked.count { it.node == "rx_actor" }); assertEquals(3, asked.count { it.node == "rx_reflect" })
        assertEquals("rx_eval", asked.last().node)
    }

    @Test fun `a debate goes three rounds, each seeing the one before, and the judge ends it`() = runTest {
        val r = run(PatternLibrary.multiAgentDebate.graph)
        assertTrue(r.stoppedBecause, r.reachedEnd)
        assertEquals("dbt_d0 dbt_d1 dbt_d2 ".repeat(3) + "dbt_judge", voices)
        assertTrue(asked.take(3).none { "<dbt_" in it.given }); assertTrue((0..2).all { "<dbt_d$it/1>" in asked[3].given })
        assertEquals("<dbt_judge/1>", r.finalOutput)
    }

    @Test fun `each voice is told in words what to do`() {
        for (p in PatternLibrary.all) for (n in p.graph.nodes) if ("systemPrompt" !in n.ext) assertTrue(n.id, n.kind.element.endsWith("Event") || n.kind.element.endsWith("Gateway"))
    }

    private suspend fun described(pattern: String, agents: Int, rounds: Int, vararg roles: String): BpmnGraph {
        val reply = "TITLE: T\nPATTERN: $pattern\nAGENTS: $agents\nROUNDS: $rounds\nSUMMARY: s\n" + roles.joinToString("\n") { "ROLE: $it" }
        val made = Distiller({ _, _ -> reply }).distill("a method", "a page", "a model", "2026-12-30", "l") as DistillResult.Ok
        return BpmnArchive.read(made.loop.bpmnXml!!)
    }

    @Test fun `a debate made from a description asks everyone each round and then the judge`() = runTest {
        val r = run(described("debate", 2, 3, "Debater | argue", "Judge | decide"))
        assertTrue(r.stoppedBecause, r.reachedEnd)
        assertEquals("d0 d1 d0 d1 d0 d1 judge", voices)
    }

    @Test fun `a refine loop made from a description tells whoever judges how to approve`() = runTest {
        val g = described("refine-loop", 1, 3, "Writer | write", "Editor | check the facts", "Coach | say what to change")
        val r = run(g) { id, n -> if (id == "eval" && n == 2) "APPROVE" else "<$id/$n>" }
        assertTrue(r.stoppedBecause, r.reachedEnd); assertEquals("actor eval reflect actor eval", voices)
        assertTrue(asked[1].told, asked[1].told.startsWith("check the facts. If it is good enough, begin your answer with APPROVE."))
        assertEquals("actor eval reflect actor eval reflect actor eval", run(g).let { assertTrue(it.reachedEnd); voices })
    }

    @Test fun `layers, a vote and one pass made from a description do what they say`() = runTest {
        assertTrue(run(described("fan-out-aggregate", 3, 2, "Proposer | answer", "Aggregator | merge")).reachedEnd)
        assertEquals("p0 p1 p2 agg p0 p1 p2 agg", voices)
        assertTrue(run(described("fan-out-aggregate", 2, 1, "Proposer | answer", "Aggregator | merge")).reachedEnd); assertEquals("p0 p1 agg", voices)
        assertTrue(run(described("sample-vote", 5, 1, "Solver | reason")).reachedEnd); assertEquals("s0 s1 s2 s3 s4 vote", voices)
        assertTrue("most of them" in asked.last().told)
    }

    @Test fun `however many are asked for, the end is within the steps a run may take`() = runTest {
        for (kind in listOf("debate", "fan-out-aggregate", "sample-vote", "refine-loop")) for (agents in 1..6) for (rounds in 1..5) {
            val r = run(described(kind, agents, rounds, "A | a", "B | b", "C | c"))
            assertTrue("$kind, $agents, $rounds: ${r.stoppedBecause}", r.reachedEnd && r.steps.size <= LoopTrial.HARD_CAP)
        }
    }
}
