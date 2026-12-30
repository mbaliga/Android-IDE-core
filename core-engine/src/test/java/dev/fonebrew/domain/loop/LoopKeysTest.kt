// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.council.Generator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A key that a loop comes across, and the steps in the cloud after it. */
class LoopKeysTest {
    private val printed = "HOME=/data\nDB_PASSWORD=hunter2horse9\nPATH=/bin"
    private fun tool(says: String, effect: ToolSideEffect = ToolSideEffect.EXECUTE) = object : LoopTool {
        override val id = "t"; override val label = "T"; override val sideEffect = effect; override val args = emptyList<ToolArg>(); override val maxResultChars = 16_000
        override fun validate(args: Map<String, String>): String? = null
        override fun hosts(args: Map<String, String>) = emptyList<String>()
        override fun summarize(args: Map<String, String>) = "t"
        override suspend fun invoke(args: Map<String, String>): ToolOutcome = ToolOutcome.Ok(says)
    }

    /** `T` is the tool, a step that starts with `c` is in the cloud on the model after it, and any other is on this phone. */
    private fun graph(vararg steps: String): BpmnGraph {
        val nodes = listOf(BpmnNode("start", BpmnNodeKind.START_EVENT)) + steps.map { if (it == "T") BpmnNode("T", BpmnNodeKind.SERVICE_TASK, "Print it", ext = mapOf("tool" to "t")) else BpmnNode(it, BpmnNodeKind.TASK, it) } + BpmnNode("end", BpmnNodeKind.END_EVENT)
        return BpmnGraph("g", nodes = nodes, edges = nodes.zipWithNext().mapIndexed { i, (a, b) -> BpmnEdge("e$i", a.id, b.id) })
    }
    private val given = LinkedHashMap<String, String>()
    private val asked = ArrayList<KeyLeaves>()
    private suspend fun run(g: BpmnGraph, says: String = printed, effect: ToolSideEffect = ToolSideEffect.EXECUTE, answer: (String) -> String = { "ok from $it" }, yes: ((KeyLeaves) -> Boolean)?): GraphRunResult {
        given.clear(); asked.clear()
        return GraphRunner(
            { n -> Generator { _, user -> given[n.id] = user; answer(n.id) } }, tools = LoopToolRegistry(listOf(tool(says, effect))),
            away = { n -> if (n.id.startsWith("c")) if (n.id.endsWith("x")) "Other" else "Big" else null },
            mayLeave = yes?.let { y -> { k -> asked += k; y(k) } },
        ).run(g, "x", confirmation = RunConfirmation(setOf("t"), emptySet()))
    }

    @Test fun `a model on this phone reads it without a question`() = runTest {
        assertTrue(run(graph("T", "here"), yes = null).reachedEnd); assertTrue("hunter2horse9" in given.getValue("here"))
    }

    @Test fun `the cloud gets it after a yes, asked once for each model there`() = runTest {
        assertTrue(run(graph("T", "c1", "c2", "c3x")) { true }.reachedEnd)
        assertEquals(listOf(KeyLeaves("Print it", printed, "Big"), KeyLeaves("Print it", printed, "Other")), asked)
        assertTrue(listOf("c1", "c2", "c3x").all { "hunter2horse9" in given.getValue(it) })
    }

    @Test fun `a no keeps it out of every later step in the cloud, and the run and its record go on`() = runTest {
        val r = run(graph("T", "c1", "here", "c2", "c3x")) { false }
        assertTrue(r.reachedEnd); assertEquals(1, asked.size)
        for (id in listOf("c1", "c2", "c3x")) { assertFalse(id, "hunter2horse9" in given.getValue(id)); assertTrue("stays on the phone" in given.getValue(id)) }
        assertTrue("this phone still has it", "hunter2horse9" in given.getValue("here")); assertEquals(printed, r.steps.first().output)
    }

    @Test fun `an answer that carries it on is kept back with it`() = runTest {
        for (quote in listOf("I read this:\nDB_PASSWORD=hunter2horse9", "It is hunter2horse9, I think.")) {
            val r = run(graph("c1", "T", "here", "c2"), answer = { if (it == "here") quote else "ok" }) { false }
            assertTrue(r.reachedEnd); assertEquals(1, asked.size); assertFalse(quote, "hunter2horse9" in given.getValue("c2")); assertEquals(2, given.getValue("c2").split("stays on the phone").size - 1)
        }
        run(graph("T", "here", "c2"), answer = { "It sets three things." }) { false }
        assertTrue("one that says nothing of it goes on", "It sets three things." in given.getValue("c2"))
    }

    @Test fun `with nobody to ask it stops before the cloud reads it`() = runTest {
        val r = run(graph("T", "c1"), yes = null)
        assertEquals("kept on this phone: Print it", r.stoppedBecause); assertFalse(r.reachedEnd); assertEquals(1, r.steps.size); assertTrue(given.isEmpty())
    }

    @Test fun `what holds no key is never asked about, and what a search finds is read as people write it`() = runTest {
        assertTrue(run(graph("T", "c1"), says = "3 files changed", yes = null).reachedEnd)
        val found = "1. [conversation] Wifi at home - the password is hunter2horse9, tell Ana"
        assertFalse(run(graph("T", "c1"), says = found, effect = ToolSideEffect.READ_LOCAL, yes = null).reachedEnd)
    }
}
