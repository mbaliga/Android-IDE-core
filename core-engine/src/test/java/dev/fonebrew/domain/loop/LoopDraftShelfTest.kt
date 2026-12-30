// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopDraftShelfTest {
    private fun draft(key: String, changed: Boolean = true, saved: Boolean = true, name: String = key) =
        KeptDraft(key, key.takeIf { saved }, name, "do $key", "<x/>", changed, 5)

    @Test fun `opening another loop puts one with changes aside and brings it back later`() {
        val s = LoopDraftShelf().keep(draft("a")).keep(draft("b", changed = false))
        assertEquals("b", s.open?.key)
        assertEquals(listOf("a"), s.unsaved.map { it.key })
        assertEquals("do a", s.of("a")?.objective)
        val back = s.keep(s.of("a")!!)
        assertEquals("a", back.open?.key)
        assertTrue("b had no changes to keep", back.aside.isEmpty())
    }

    @Test fun `changing the open loop again replaces what was kept and puts nothing aside`() {
        val s = LoopDraftShelf().keep(draft("a", name = "one")).keep(draft("a", name = "two"))
        assertEquals("two", s.open?.name)
        assertTrue(s.aside.isEmpty())
    }

    @Test fun `saving or deleting a loop lets its draft go, wherever it is`() {
        val s = LoopDraftShelf().keep(draft("a")).keep(draft("b"))
        assertNull(s.letGo("b").open)
        assertEquals(listOf("a"), s.letGo("b").unsaved.map { it.key })
        assertEquals(listOf("b"), s.letGo("a").unsaved.map { it.key })
    }

    @Test fun `what is put aside has a bound and drops the oldest`() {
        val s = (0..LoopDraftShelf.MOST_ASIDE + 5).fold(LoopDraftShelf()) { shelf, i -> shelf.keep(draft("l$i")) }
        assertEquals(LoopDraftShelf.MOST_ASIDE, s.aside.size)
        assertNull(s.of("l0"))
    }

    @Test fun `it survives being written down, and nonsense reads as nothing`() {
        val s = LoopDraftShelf().keep(draft("a", saved = false)).keep(draft("b", changed = false))
        assertEquals(s, LoopDraftShelf.decode(s.encode()))
        val from = LoopDraftShelf().keep(draft("a").copy(base = printOf("<loop/>")))
        assertEquals(printOf("<loop/>"), LoopDraftShelf.decode(from.encode()).open?.base)
        assertEquals(LoopDraftShelf(), LoopDraftShelf.decode(null))
        assertEquals(LoopDraftShelf(), LoopDraftShelf.decode("not it"))
    }

    // What an earlier version left among the saved loops.
    private fun graph(prompt: String, ext: Map<String, String>) = BpmnGraph(
        "g", "g",
        listOf(BpmnNode("start", BpmnNodeKind.START_EVENT, "Start", ext = ext), BpmnNode("t", BpmnNodeKind.TASK, "T", ext = mapOf("systemPrompt" to prompt)), BpmnNode("end", BpmnNodeKind.END_EVENT, "End")),
        listOf(BpmnEdge("e1", "start", "t"), BpmnEdge("e2", "t", "end")),
    )
    private val saved = Loop("real", "Weekly", BpmnArchive.write(graph("Look.", mapOf("objective" to "check it"))))
    private fun slot(prompt: String, id: String? = "real") = Loop(
        LoopDraftShelf.OLD_SLOT, "Weekly",
        BpmnArchive.write(graph(prompt, mapOf("objective" to "check it", "__autosaveObjective" to "check it") + if (id == null) emptyMap() else mapOf("__autosaveOriginalLoopId" to id))),
        updatedAt = 9,
    )

    @Test fun `an earlier version's draft comes over as a change to its own loop`() {
        val d = LoopDraftShelf.fromOldSlot(slot("Look twice.")) { saved.takeIf { l -> l.id == it } }!!
        assertEquals("real", d.loopId)
        assertEquals("check it", d.objective)
        assertTrue(d.changed)
        assertFalse("__autosave" in d.bpmnXml)
    }

    @Test fun `one that only repeats the saved loop has no changes, and one whose loop is gone is a loop of its own`() {
        assertFalse(LoopDraftShelf.fromOldSlot(slot("Look.")) { saved }!!.changed)
        val alone = LoopDraftShelf.fromOldSlot(slot("Look.")) { null }!!
        assertNull(alone.loopId)
        assertTrue(alone.changed)
        assertNull(LoopDraftShelf.fromOldSlot(Loop("x", "x", "broken")) { null })
    }
}
