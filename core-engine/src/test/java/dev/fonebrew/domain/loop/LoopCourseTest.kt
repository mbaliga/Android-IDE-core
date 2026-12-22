// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.council.Generator
import dev.fonebrew.domain.drift.CourseGate
import dev.fonebrew.domain.drift.DriftSign
import dev.fonebrew.domain.drift.LoopWatcher
import dev.fonebrew.domain.drift.OnTaskJudge
import dev.fonebrew.domain.drift.Opinion
import dev.fonebrew.domain.drift.SignKind
import dev.fonebrew.domain.record.CheckResult
import dev.fonebrew.domain.record.RunEvent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopCourseTest {
    /** Write, check, and back to writing until the check says APPROVE. */
    private val refine = BpmnGraph(
        "g",
        nodes = listOf(
            BpmnNode("start", BpmnNodeKind.START_EVENT), BpmnNode("write", BpmnNodeKind.TASK, "Write"),
            BpmnNode("check", BpmnNodeKind.TASK, "Check"), BpmnNode("ok", BpmnNodeKind.EXCLUSIVE_GATEWAY), BpmnNode("end", BpmnNodeKind.END_EVENT),
        ),
        edges = listOf(
            BpmnEdge("a", "start", "write"), BpmnEdge("b", "write", "check"), BpmnEdge("c", "check", "ok"),
            BpmnEdge("yes", "ok", "end", condition = "approved"), BpmnEdge("no", "ok", "write", condition = "!approved"),
        ),
    )

    private val events = ArrayList<RunEvent>()
    private val asked = ArrayList<DriftSign>()

    private suspend fun run(judge: OnTaskJudge? = null, goOn: (Int) -> Boolean = { false }, says: (String, Int) -> String): GraphRunResult {
        val turns = HashMap<String, Int>()
        val course = LoopCourse("write it", CourseGate { asked += it; goOn(asked.size) }, { events += it }, { judge })
        return GraphRunner(
            generatorFor = { n -> Generator { _, _ -> says(n.id, turns.merge(n.id, 1, Int::plus)!!) } },
            course = { step -> course.after(step, refine.node(step.nodeId)!!.name) },
        ).run(refine, "write it")
    }

    private fun words(seed: Int) = (0 until 40).joinToString(" ") { "w${seed * 1000 + it}" }

    @Test fun `a loop that gets somewhere is left alone`() = runTest {
        val r = run { id, n -> if (id == "write") "draft ${words(n)}" else if (n < 4) "REFINE ${words(100 + n)}" else "APPROVE" }
        assertTrue(r.reachedEnd)
        assertTrue(asked.isEmpty() && events.isEmpty())
    }

    @Test fun `the same answer three times stops a run nobody is watching`() = runTest {
        val r = run { id, n -> if (id == "write") "The answer is  ${words(1)}." else "REFINE ${words(100 + n)}" }
        assertEquals(SignKind.REPEATING, asked.single().kind)
        assertEquals("off course: Write gave the same answer 3 times", r.stoppedBecause)
        assertEquals(5, r.steps.size)
        val check = events.single() as RunEvent.Check
        assertEquals(CheckResult.STOPPED, check.result)
        assertEquals(5, check.step)
    }

    @Test fun `a yes lets it go on and it is asked again only after as many more`() = runTest {
        val r = run(goOn = { it < 2 }) { id, n -> if (id == "write") words(1) else "REFINE ${words(100 + n)}" }
        assertEquals(listOf(5, 11), asked.map { it.step })
        assertEquals(11, r.steps.size)
        assertEquals(listOf(CheckResult.WARNING, CheckResult.STOPPED), events.map { (it as RunEvent.Check).result })
    }

    @Test fun `two answers taking turns is going back and forth`() = runTest {
        run { id, n -> if (id == "write") words(n % 2) else "REFINE ${words(100 + n)}" }
        assertEquals(SignKind.BACK_AND_FORTH, asked.single().kind)
    }

    @Test fun `many steps with nothing new is going nowhere`() {
        val w = LoopWatcher()
        assertNull(w.see(1, "a", "A", "one two three four"))
        val signs = (2..8).map { w.see(it, "n$it", "N$it", "One, two: three. Four!") }
        assertEquals(SignKind.GOING_NOWHERE, signs.filterNotNull().single().kind)
        assertEquals(7, signs.filterNotNull().single().step)
    }

    @Test fun `a model on this phone can call it off the task and is named`() = runTest {
        run(judge = { _, lately -> assertEquals(5, lately.size); Opinion(false, "Small one") }) { id, n -> if (id == "write") words(n) else "REFINE ${words(100 + n)}" }
        assertEquals(SignKind.OFF_TASK, asked.single().kind)
        assertEquals("Small one", (events.first() as RunEvent.Check).by)
    }

    @Test fun `a step nobody has allowed waits for a yes, once`() = runTest {
        var calls = 0
        val tool = SearchWorkspaceTool { _, _ -> calls++; emptyList() }
        val g = refine.copy(nodes = refine.nodes.map { if (it.id == "write") BpmnNode("write", BpmnNodeKind.SERVICE_TASK, "Look", ext = ToolNodes.toExt("search_workspace", mapOf("query" to "x"))) else it })
        suspend fun go(yes: Boolean): Pair<GraphRunResult, Int> {
            var asks = 0; var n = 0
            val r = GraphRunner({ Generator { _, _ -> if (++n < 2) "REFINE" else "APPROVE" } }, tools = LoopToolRegistry(listOf(tool)), mayUse = { asks++; assertEquals("Look", it.nodeName); yes }).run(g, "x")
            return r to asks
        }
        val (yes, once) = go(true)
        assertTrue(yes.reachedEnd); assertEquals(1, once); assertEquals(2, calls)
        val (no, _) = go(false)
        assertEquals("you said no to: Look", no.stoppedBecause); assertEquals(2, calls)
    }

    @Test fun `a cloud step needs a limit or No limit said in words`() {
        assertNull(LoopSpending.refusal(emptyList(), null, false))
        assertTrue(LoopSpending.refusal(listOf("Big one"), null, false)!!.startsWith("This loop uses Big one in the cloud."))
        assertNull(LoopSpending.refusal(listOf("Big one"), 0, false))
        assertNull(LoopSpending.refusal(listOf("Big one"), null, true))
        assertEquals(listOf("write", "check"), LoopSpending.modelSteps(refine).map { it.id })
    }
}
