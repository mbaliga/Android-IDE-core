package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphEditTest {

    private fun built(): BpmnGraph {
        var g = BpmnGraph(id = "g", name = "built")
        g = GraphEdit.addNode(g, "start", BpmnNodeKind.START_EVENT)
        g = GraphEdit.addNode(g, "a", BpmnNodeKind.TASK, "Expert A")
        g = GraphEdit.addNode(g, "end", BpmnNodeKind.END_EVENT)
        g = GraphEdit.connect(g, "e1", "start", "a")
        g = GraphEdit.connect(g, "e2", "a", "end")
        return g
    }

    @Test fun `add, connect, and validate produce a runnable graph`() {
        val g = built()
        assertTrue(GraphEdit.isRunnable(g))
        assertEquals(3, g.nodes.size)
        assertEquals(2, g.edges.size)
    }

    @Test fun `removing a node drops its edges`() {
        val g = GraphEdit.removeNode(built(), "a")
        assertTrue(g.edges.isEmpty())
        assertFalse(GraphEdit.isRunnable(g)) // end no longer reachable
    }

    @Test fun `validation flags missing start, dangling tasks, and unreachable end`() {
        val noStart = BpmnGraph("g", nodes = listOf(), edges = listOf())
        assertTrue(GraphEdit.validate(noStart).any { it.contains("start event") })

        var g = BpmnGraph("g")
        g = GraphEdit.addNode(g, "start", BpmnNodeKind.START_EVENT)
        g = GraphEdit.addNode(g, "a", BpmnNodeKind.TASK, "lonely")
        g = GraphEdit.addNode(g, "end", BpmnNodeKind.END_EVENT)
        // 'a' has no edges; end unreachable
        val problems = GraphEdit.validate(g)
        assertTrue(problems.any { it.contains("no incoming") })
        assertTrue(problems.any { it.contains("no outgoing") })
        assertTrue(problems.any { it.contains("reachable") })
    }

    @Test fun `duplicate ids are rejected`() {
        val g = built()
        var threw = false
        try { GraphEdit.addNode(g, "a", BpmnNodeKind.TASK) } catch (e: IllegalArgumentException) { threw = true }
        assertTrue(threw)
    }

    @Test fun `a built graph survives BPMN round-trip`() {
        val g = built()
        val restored = BpmnArchive.read(BpmnArchive.write(g))
        assertEquals(g.nodes.map { it.id }.toSet(), restored.nodes.map { it.id }.toSet())
        assertEquals(g.edges.size, restored.edges.size)
        assertTrue(GraphEdit.isRunnable(restored))
    }

    @Test fun `the Bricks palette covers the core kinds`() {
        assertEquals("Expert", Bricks.labelFor(BpmnNodeKind.TASK))
        assertEquals("Start", Bricks.labelFor(BpmnNodeKind.START_EVENT))
        assertTrue(Bricks.palette.any { it.kind == BpmnNodeKind.END_EVENT })
    }

    // ── A step put last ─────────────────────────────────────────────────────────

    private fun drawn(vararg ways: Triple<String, String, String?>): BpmnGraph {
        val ids = ways.flatMap { listOf(it.first, it.second) }.distinct()
        fun kind(id: String) = when { id == "start" -> BpmnNodeKind.START_EVENT; id.startsWith("end") -> BpmnNodeKind.END_EVENT; id[0] == 'G' -> BpmnNodeKind.EXCLUSIVE_GATEWAY; id[0] == 'F' -> BpmnNodeKind.PARALLEL_GATEWAY; else -> BpmnNodeKind.TASK }
        return BpmnGraph("g", nodes = ids.map { BpmnNode(it, kind(it), it) }, edges = ways.mapIndexed { i, w -> BpmnEdge("e$i", w.first, w.second, condition = w.third) })
    }
    private fun BpmnGraph.last() = GraphEdit.addLast(this, BpmnNode("new", BpmnNodeKind.TASK, "New step"))
    private fun BpmnGraph.ways() = edges.map { "${it.sourceId}>${it.targetId}" + (it.condition?.let { c -> " $c" } ?: "") }.toSet()
    private suspend fun BpmnGraph.path(answer: (String, Int) -> String = { id, n -> "$id$n" }): String {
        val times = HashMap<String, Int>()
        val r = GraphRunner({ node -> dev.fonebrew.domain.council.Generator { _, _ -> answer(node.id, times.merge(node.id, 1, Int::plus)!!) } }).run(this, "x", hardCap = 9)
        return r.steps.joinToString(" ") { it.nodeId } + if (r.reachedEnd) " end" else ""
    }

    @Test fun `a step put last comes before the end, and a run gets to it`() = runTest {
        val g = drawn(Triple("start", "a", null), Triple("a", "end", null)).last()
        assertEquals(setOf("start>a", "a>new", "new>end"), g.ways()); assertEquals("a new end", g.path())
        assertTrue(GraphEdit.isRunnable(g)); assertEquals("again", "a new more end", GraphEdit.addLast(g, BpmnNode("more", BpmnNodeKind.TASK)).path())
        assertEquals("nothing but a start and an end", setOf("start>new", "new>end"), drawn(Triple("start", "end", null)).last().ways())
    }

    @Test fun `every way into the end goes through it with its own test`() = runTest {
        val g = drawn(Triple("start", "G", null), Triple("G", "end", "approved"), Triple("G", "b", "!approved"), Triple("b", "end", null)).last()
        assertEquals(setOf("start>G", "G>new approved", "G>b !approved", "b>new", "new>end"), g.ways()); assertEquals("b new end", g.path())
        assertEquals("both sides of a fork, and it runs once", "a b new end", drawn(Triple("start", "F", null), Triple("F", "a", null), Triple("F", "b", null), Triple("a", "end", null), Triple("b", "end", null)).last().path())
    }

    @Test fun `a way that leads back stays`() = runTest {
        val g = drawn(Triple("start", "a", null), Triple("a", "G", null), Triple("G", "a", "!approved"), Triple("G", "end", "approved")).last()
        assertEquals(setOf("start>a", "a>G", "G>a !approved", "G>new approved", "new>end"), g.ways())
        assertEquals("a a new end", g.path { id, n -> if (id == "a" && n == 2) "APPROVE" else "no" })
        val rounds = drawn(Triple("start", "a", null), Triple("a", "G", null), Triple("G", "a", "round < 3"), Triple("G", "end", "round == 3")).last()
        assertEquals("a a a new end", rounds.path())
    }

    @Test fun `with no end it follows where the steps run out, or comes before the way back`() = runTest {
        assertEquals("a new", drawn(Triple("start", "a", null)).last().path())
        assertEquals("every place where they run out", setOf("start>G", "G>a approved", "G>b", "a>new", "b>new"), drawn(Triple("start", "G", null), Triple("G", "a", "approved"), Triple("G", "b", null)).last().ways())
        assertEquals("a b new a b new a b new", drawn(Triple("start", "a", null), Triple("a", "b", null), Triple("b", "a", null)).last().path())
        assertEquals(listOf("new"), GraphEdit.addLast(BpmnGraph("g"), BpmnNode("new", BpmnNodeKind.TASK)).nodes.map { it.id })
        val alone = BpmnGraph("g", nodes = listOf(BpmnNode("start", BpmnNodeKind.START_EVENT), BpmnNode("end", BpmnNodeKind.END_EVENT)))
        assertEquals("an end that nothing leads to", setOf("start>new", "new>end"), alone.last().ways())
    }

    @Test fun `with several ends it comes before the last, and the others stay`() {
        val g = drawn(Triple("start", "G", null), Triple("G", "end1", "approved"), Triple("G", "b", null), Triple("b", "end2", null)).last()
        assertEquals(setOf("start>G", "G>end1 approved", "G>b", "b>new", "new>end2"), g.ways())
    }

    @Test fun `ways that no run takes are found, and a fork has none`() = runTest {
        val g = drawn(Triple("start", "a", null), Triple("a", "b", null), Triple("a", "c", null), Triple("b", "end", null), Triple("c", "end", null))
        val n = GraphEdit.neverTaken(g).single()
        assertEquals("a", n.from.id); assertEquals("b", n.taken.targetId); assertEquals(listOf("c"), n.never.map { it.targetId }); assertEquals("a b end", g.path())
        assertTrue(GraphEdit.neverTaken(drawn(Triple("start", "a", null), Triple("a", "b", "approved"), Triple("a", "c", null))).isEmpty())
        assertTrue(GraphEdit.neverTaken(drawn(Triple("start", "F", null), Triple("F", "b", null), Triple("F", "c", null))).isEmpty())
        val named = drawn(Triple("start", "G", null), Triple("G", "b", null), Triple("G", "c", null)).let { d -> d.copy(edges = d.edges.map { if (it.targetId == "b") it.copy(name = "approve") else it }) }
        assertTrue("a name says when", GraphEdit.neverTaken(named).isEmpty())
    }
}
