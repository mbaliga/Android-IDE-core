// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.council.Generator
import dev.fonebrew.domain.drift.CourseGate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parallel forks and ways that go by a count. */
class GraphRunnerForkTest {
    private class Ways(val from: String, val to: String, val name: String? = null, val condition: String? = null)
    private infix fun String.to(target: String) = Ways(this, target)
    private fun way(from: String, to: String, condition: String? = null, name: String? = null) = Ways(from, to, name, condition)

    /** Names starting with F or J are parallel gateways, with G choices, `start` and those starting with `end` are the events. */
    private fun graph(vararg ways: Ways, start: Map<String, String> = emptyMap()): BpmnGraph {
        val ids = ways.flatMap { listOf(it.from, it.to) }.distinct()
        return BpmnGraph(
            "g",
            nodes = ids.map { id ->
                val kind = when {
                    id == "start" -> BpmnNodeKind.START_EVENT
                    id.startsWith("end") -> BpmnNodeKind.END_EVENT
                    id[0] == 'F' || id[0] == 'J' -> BpmnNodeKind.PARALLEL_GATEWAY
                    id[0] == 'G' -> BpmnNodeKind.EXCLUSIVE_GATEWAY
                    else -> BpmnNodeKind.TASK
                }
                BpmnNode(id, kind, id, ext = if (id == "start") start else emptyMap())
            },
            edges = ways.mapIndexed { i, w -> BpmnEdge("e$i", w.from, w.to, w.name, w.condition) },
        )
    }

    private val given = ArrayList<Pair<String, String>>()
    private suspend fun run(g: BpmnGraph, cap: Int = 24, budget: LoopBudget? = null, events: MutableList<RunProgress>? = null, answer: (String, Int) -> String = { id, n -> "$id$n" }): GraphRunResult {
        val times = HashMap<String, Int>()
        return GraphRunner({ node -> Generator { _, user -> given.add(Pair(node.id, user)); answer(node.id, times.merge(node.id, 1, Int::plus)!!) } })
            .run(g, "do it", hardCap = cap, budget = budget, onEvent = events?.let { l -> { e -> l += e } })
    }
    private val GraphRunResult.path get() = steps.joinToString(" ") { it.nodeId }

    @Test fun `every branch runs in the order it was drawn, and what follows runs once`() = runTest {
        val r = run(graph("start" to "F", "F" to "b", "F" to "a", "F" to "c", "a" to "J", "b" to "J", "c" to "J", "J" to "sum", "sum" to "end"))
        assertEquals("b a c sum", r.path); assertTrue(r.reachedEnd); assertEquals(listOf(0, 1, 2, 3), r.steps.map { it.index })
        assertTrue("a fork is no choice", r.gatewayDecisions.isEmpty())
    }

    @Test fun `a branch isn't told what the others said, and what follows is told all of it`() = runTest {
        run(graph("start" to "first", "first" to "F", "F" to "a", "F" to "b", "b" to "b2", "a" to "J", "b2" to "J", "J" to "sum", "sum" to "end"))
        val told = given.toMap()
        for (id in listOf("a", "b", "b2", "sum")) assertTrue("first1" in told.getValue(id))
        assertFalse("a1" in told.getValue("b")); assertFalse("a1" in told.getValue("b2")); assertTrue("b1" in told.getValue("b2"))
        val all = told.getValue("sum")
        assertTrue(all.indexOf("a1") in 0 until all.indexOf("b1") && all.indexOf("b1") < all.indexOf("b21"))
        assertEquals("said once each", 1, all.split("first1").size - 1)
    }

    @Test fun `branches that meet at a step and not at a gateway wait for each other too`() = runTest {
        val r = run(graph("start" to "F", "F" to "a", "F" to "b", "a" to "sum", "b" to "sum", "sum" to "end"))
        assertEquals("a b sum", r.path); assertTrue(r.reachedEnd)
    }

    @Test fun `a fork inside a fork comes together before the outer one does`() = runTest {
        val r = run(graph("start" to "F1", "F1" to "a", "F1" to "z", "a" to "F2", "F2" to "x", "F2" to "y", "x" to "J2", "y" to "J2", "J2" to "m", "m" to "J1", "z" to "J1", "J1" to "sum", "sum" to "end"))
        assertEquals("a x y m z sum", r.path); assertTrue(r.reachedEnd)
        val told = given.toMap()
        assertFalse("x1" in told.getValue("y")); assertTrue("x1" in told.getValue("m") && "y1" in told.getValue("m")); assertFalse("m1" in told.getValue("z"))
        assertTrue(listOf("a1", "x1", "y1", "m1", "z1").all { it in told.getValue("sum") })
    }

    @Test fun `an inner and an outer fork can share where they meet`() = runTest {
        val r = run(graph("start" to "F1", "F1" to "F2", "F1" to "z", "F2" to "x", "F2" to "y", "x" to "J", "y" to "J", "z" to "J", "J" to "sum", "sum" to "end"))
        assertEquals("x y z sum", r.path); assertTrue(r.reachedEnd)
    }

    @Test fun `branches that never meet each run to their own end`() = runTest {
        val r = run(graph("start" to "F", "F" to "a", "F" to "b", "a" to "end1", "b" to "b2", "b2" to "end2"))
        assertEquals("a b b2", r.path); assertEquals("reached end", r.stoppedBecause); assertTrue(r.reachedEnd)
        val nowhere = run(graph("start" to "F", "F" to "a", "F" to "b"))
        assertEquals("a b", nowhere.path); assertEquals("no outgoing edge", nowhere.stoppedBecause); assertFalse(nowhere.reachedEnd)
    }

    @Test fun `one branch that ends by itself doesn't stop the others from going on together`() = runTest {
        val r = run(graph("start" to "F", "F" to "a", "F" to "b", "F" to "c", "a" to "end1", "b" to "J", "c" to "J", "J" to "sum", "sum" to "end2"))
        assertEquals("a b c sum", r.path); assertTrue(r.reachedEnd)
    }

    @Test fun `a branch can have choices and go round by itself`() = runTest {
        val g = graph("start" to "F", "F" to "a", "a" to "G", way("G", "J", "approved"), way("G", "a", "!approved"), "F" to "b", "b" to "J", "J" to "sum", "sum" to "end")
        val r = run(g) { id, n -> if (id == "a" && n == 3) "APPROVE" else "$id$n" }
        assertEquals("a a a b sum", r.path); assertTrue(r.reachedEnd)
    }

    @Test fun `a branch that goes back to the fork has them all go again`() = runTest {
        val g = graph("start" to "F", "F" to "a", "a" to "G", way("G", "J", "approved"), way("G", "F", "!approved"), "F" to "b", "b" to "J", "J" to "sum", "sum" to "end")
        val r = run(g) { id, n -> if (id == "a" && n == 2) "APPROVE" else "$id$n" }
        assertEquals("a b a b sum", r.path); assertTrue(r.reachedEnd)
    }

    @Test fun `several who judge approve only together`() = runTest {
        val g = graph("start" to "w", "w" to "F", "F" to "a", "F" to "b", "a" to "J", "b" to "J", "J" to "G", way("G", "end", "approved"), way("G", "w", "!approved"))
        val r = run(g) { id, n -> if (id == "b" || n == 2) "APPROVE" else "$id$n" }
        assertEquals("w a b w a b", r.path); assertTrue(r.reachedEnd)
    }

    @Test fun `limits, stops and mistakes in a branch end the whole run`() = runTest {
        val g = graph("start" to "F", "F" to "a", "F" to "b", "F" to "c", "a" to "J", "b" to "J", "c" to "J", "J" to "sum", "sum" to "end")
        assertEquals("a b", run(g, cap = 2).also { assertEquals("hit step cap (2)", it.stoppedBecause) }.path)
        assertEquals("a", run(g, budget = LoopBudget(maxSteps = 1)).also { assertEquals("budget:steps", it.stoppedBecause) }.path)
        val events = ArrayList<RunProgress>()
        val e = runCatching { run(g, events = events) { id, _ -> if (id == "b") error("no") else id } }
        assertEquals("no", e.exceptionOrNull()?.message)
        assertEquals(1, events.count { it is RunProgress.RunFinished })
        val off = GraphRunner({ Generator { _, _ -> "x" } }, course = { if (it.nodeId == "b") "lost" else null }).run(g, "x")
        assertEquals("off course: lost", off.stoppedBecause); assertEquals("a b", off.path)
    }

    @Test fun `the run is told of every way taken, and that it ended once`() = runTest {
        val events = ArrayList<RunProgress>()
        run(graph("start" to "F", "F" to "a", "F" to "b", "a" to "J", "b" to "J", "J" to "sum", "sum" to "end"), events = events)
        val view = RunViewReducer.fold(events)
        assertEquals((0..6).associate { Pair("e$it", 1) }, view.edgeTraversals); assertTrue(view.gateways.isEmpty())
        assertEquals(RunPhase.FINISHED, view.phase); assertEquals(1, events.count { it is RunProgress.RunFinished })
    }

    // ── Counting ────────────────────────────────────────────────────────────────

    @Test fun `what counts and what doesn't`() {
        assertEquals(RoundCount("round", "3", again = true), RoundCount.parse("round < 3"))
        assertEquals(RoundCount("layer", "layers", again = false), RoundCount.parse("layer==layers"))
        for (not in listOf(null, "", "approved", "length<5", "length < 5", "contains(a<b)", "a<b<c", "score > 3", "round <", "< 3", "round < 2.5", "a b < 3")) assertNull(not, RoundCount.parse(not))
    }

    private fun counted(again: String, on: String?, start: Map<String, String> = emptyMap()) =
        graph("start" to "a", "a" to "G", way("G", "a", again), way("G", "end", on), start = start)

    @Test fun `it goes round as often as the number, the loop's own word for it or the usual says`() = runTest {
        assertEquals("a a a a", run(counted("round < 4", "round == 4")).path)
        assertEquals("a a", run(counted("layer < layers", "layer == layers", mapOf(Pair("layers", "2")))).path)
        assertEquals("a a a", run(counted("round < max", "round == max")).also { assertTrue(it.reachedEnd) }.path)
        assertEquals("with a plain way on", "a a", run(counted("round < 2", null)).path)
        assertEquals("a", run(counted("round < 0", "round == 0")).path)
        val r = run(counted("round < 2", "round == 2"))
        assertEquals(listOf("round 1 of 2 was done, so it went round again.", "round 2 of 2 was done, so it went on."), r.gatewayDecisions.map { it.reason })
        assertEquals(listOf("e2", "e3"), r.gatewayDecisions.map { it.edgeId })
    }

    @Test fun `a test on the answer can end the rounds early, and the count ends them at last`() = runTest {
        val g = graph("start" to "a", "a" to "G", way("G", "end", "approved"), way("G", "fix", "trial < 3"), "fix" to "a")
        assertEquals("a fix a", run(g) { id, n -> if (id == "a" && n == 2) "APPROVE" else "$id$n" }.path)
        val r = run(g)
        assertEquals("a fix a fix a", r.path); assertTrue(r.reachedEnd)
    }

    @Test fun `rounds inside rounds are counted afresh each time`() = runTest {
        val g = graph("start" to "a", "a" to "G1", way("G1", "a", "x < 2"), way("G1", "b", "x == 2"), "b" to "G2", way("G2", "a", "y < 3"), way("G2", "end", "y == 3"))
        assertEquals("a a b a a b a a b", run(g).path)
    }

    @Test fun `when the only way on is used up the run says so`() = runTest {
        val r = run(graph("start" to "a", "a" to "b", way("b", "a", "trials < 2")))
        assertEquals("a b a b", r.path); assertEquals("reached its limit of 2 rounds", r.stoppedBecause); assertFalse(r.reachedEnd)
    }

    @Test fun `a comparison of words is no count, and the names yes and no still work`() = runTest {
        val g = graph("start" to "a", "a" to "G", way("G", "end", "evaluation == success", "yes"), way("G", "a", "evaluation == fail", "no"))
        assertEquals("a a", run(g) { _, n -> if (n == 2) "APPROVE" else "no" }.path)
    }

    // ── Agreeing is no sign of being lost ───────────────────────────────────────

    @Test fun `the same answer side by side or in counted rounds doesn't end a run nobody watches`() = runTest {
        suspend fun watched(g: BpmnGraph) = LoopCourse("x", CourseGate.STOP, note = {}).let { c -> GraphRunner({ Generator { _, _ -> "the answer is four" } }, course = { c.after(it, it.nodeId) }).run(g, "x") }
        val debate = graph("start" to "F", "F" to "a", "F" to "b", "F" to "c", "a" to "J", "b" to "J", "c" to "J", "J" to "G", way("G", "F", "round < 4"), way("G", "judge", "round == 4"), "judge" to "end")
        assertTrue(watched(debate).reachedEnd)
        val layers = graph("start" to "a", "a" to "G", way("G", "a", "layer < 5"), way("G", "end", "layer == 5"))
        assertTrue(watched(layers).reachedEnd)
        val judged = graph("start" to "a", "a" to "G", way("G", "end", "approved"), way("G", "a", "trial < 9"))
        assertTrue(watched(judged).stoppedBecause.startsWith(GraphRunner.OFF_COURSE))
    }

    @Test fun `a trial takes every branch and as many rounds as there will be`() = runTest {
        val g = graph("start" to "F", "F" to "a", "F" to "b", "a" to "J", "b" to "J", "J" to "G", way("G", "F", "round < 3"), way("G", "judge", "round == 3"), "judge" to "end")
        val t = LoopTrial.of(g, "x", emptyMap(), LoopToolRegistry.EMPTY, { null }, dev.fonebrew.domain.cost.PricingBook())
        assertEquals(listOf("a", "b", "a", "b", "a", "b", "judge"), t.steps.map { it.name }); assertTrue(t.reachedEnd)
        assertEquals(7, t.worst.steps); assertFalse(t.worst.endsOnlyAtLimit)
    }
}
