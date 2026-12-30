// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.EditHistory
import dev.fonebrew.domain.loop.Loop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Leaving the editor, or Android closing the app, and coming back to the same loop. */
class LoopEditingTest {
    private val density = 2.625f
    private val base = blankDraft(density, "m1").let { it.copy(edges = it.edges + LoopEdge("step-1", "step-1", "refine", "contains(no)"), objective = "Check the week") }
    private fun saved(d: LoopDraft): Loop {
        val nodes = d.nodes.map { if (it.kind == BpmnNodeKind.START_EVENT) it.copy(provenanceExt = it.provenanceExt + (EXT_OBJECTIVE to d.objective)) else it }
        return Loop("weekly", "Weekly", BpmnArchive.write(toBpmnGraph("weekly", "Weekly", nodes, d.edges)))
    }
    private val loop = saved(base)
    private fun back(d: LoopDraft, asSaved: LoopDraft?, loops: List<Loop> = listOf(loop)) =
        Placed.kept(d.keep("weekly", "weekly", "Weekly", asSaved, 1), { id -> loops.firstOrNull { it.id == id } }, density, "m1")!!

    @Test fun `a saved loop opens as it was saved and has nothing unsaved`() {
        val p = Placed.saved(loop, density)!!
        assertFalse(p.changed)
        assertEquals("Check the week", p.now.objective)
        assertEquals(base.edges, p.now.edges)
        assertFalse(back(p.now, p.before).changed)
    }

    @Test fun `unsaved changes come back, and one undo goes to the saved loop`() {
        val p = Placed.saved(loop, density)!!
        val edited = p.now.copy(nodes = p.now.nodes.map { if (it.id == "step-1") it.copy(label = "Look twice", xPx = it.xPx + 33.3f) else it }, objective = "Check the month")
        val b = back(edited, p.before)
        assertEquals("weekly", b.loopId)
        assertEquals(edited, b.now)
        assertTrue(b.changed)
        val h = EditHistory<LoopDraft>().apply { settle(b.before!!); settle(b.now) }
        assertEquals(p.now, h.undo(b.now))
        assertEquals(edited, h.redo(p.now))
    }

    @Test fun `a loop that was never saved comes back under the same name for itself`() {
        val d = blankDraft(density, "m1").copy(objective = "Say it")
        val b = Placed.kept(d.keep("token", null, "New loop", blankDraft(density, "m1"), 1), { null }, density, "m1")!!
        assertNull(b.loopId)
        assertEquals("token", b.token)
        assertEquals(d, b.now)
        assertEquals("", b.before!!.objective)
    }

    @Test fun `an untouched new loop has nothing unsaved, even when the first model is another one now`() {
        val d = blankDraft(density, "m1")
        assertFalse(Placed.kept(d.keep("token", null, "New loop", d, 1), { null }, density, "m2")!!.changed)
    }

    @Test fun `changes to a loop that is gone stay as a loop of their own`() {
        val b = back(base.copy(objective = "New"), base, loops = emptyList())
        assertNull(b.loopId)
        assertTrue(b.changed)
    }

    @Test fun `a step put last stands where the end was, and the end makes room`() {
        val d = blankDraft(density, "m1")
        val n = withLast(d, "n1", density)
        assertEquals(listOf("start" to "step-1", "step-1" to "n1", "n1" to "end"), n.edges.map { it.from to it.to })
        val end = d.nodes.first { it.id == "end" }; val new = n.nodes.first { it.id == "n1" }
        assertEquals(end.xPx, new.xPx, 0.1f); assertTrue(n.nodes.first { it.id == "end" }.xPx - new.xPx >= 148f * density)
        assertEquals("the others stay", d.nodes.take(2), n.nodes.take(2))
        val beside = LoopNode("b", BpmnNodeKind.TASK, "Beside", xPx = 430f * density, yPx = 250f * density)
        assertEquals("what stands beside the end goes along with it", 620f * density, withLast(d.copy(nodes = d.nodes + beside), "n1", density).nodes.first { it.id == "b" }.xPx, 0.1f)
        val twice = withLast(n, "n2", density)
        assertEquals(listOf("start" to "step-1", "step-1" to "n1", "n1" to "n2", "n2" to "end").toSet(), twice.edges.map { it.from to it.to }.toSet())
        assertEquals("a way keeps its name and its test", LoopEdge("step-1", "n1", "approve", "approved"), withLast(d.copy(edges = listOf(LoopEdge("start", "step-1"), LoopEdge("step-1", "end", "approve", "approved"))), "n1", density).edges[1])
        assertEquals("with no end it goes to the right of the rest", listOf(LoopEdge("start", "n1")), withLast(LoopDraft(d.nodes.take(1), emptyList(), ""), "n1", density).edges)
    }
}
