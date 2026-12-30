// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CopiedLoopsTest {
    private val came = LoopCatalog.reference()
    private val debate = came.first { it.id == "loop_debate" }
    private val changed = debate.copy(bpmnXml = debate.bpmnXml!!.replace("Debater A", "Debater Ann"), updatedAt = 9)

    /** As LoopStore keeps them: by id, the new one in place of the old. */
    private fun List<Loop>.with(more: List<Loop>) = filter { l -> more.none { it.id == l.id } } + more

    @Test fun `a changed one takes the place of the one that came with the app`() {
        assertEquals(listOf(changed), CopiedLoops.toBring(came - debate + changed, came))
    }

    @Test fun `one that was changed here too comes in beside it, once`() {
        val mine = debate.copy(bpmnXml = debate.bpmnXml!!.replace("Debater A", "Debater Al"))
        val here = came.with(listOf(mine))
        val brought = CopiedLoops.toBring(listOf(changed), here).single()
        assertTrue(brought.id != debate.id); assertEquals("Multi-Agent Debate, from the copy", brought.name); assertEquals(changed.bpmnXml, brought.bpmnXml)
        assertEquals("bringing it back again adds nothing", emptyList<Loop>(), CopiedLoops.toBring(listOf(changed), here + brought))
        val another = changed.copy(bpmnXml = changed.bpmnXml + " ")
        assertEquals("Multi-Agent Debate, from the copy 2", CopiedLoops.toBring(listOf(another), here + brought).single().name)
    }

    @Test fun `what is the same, or untouched in the copy, stays out`() {
        assertEquals(emptyList<Loop>(), CopiedLoops.toBring(came, came))
        assertEquals("mine is changed, theirs is not", emptyList<Loop>(), CopiedLoops.toBring(came, came.with(listOf(changed))))
        assertEquals("only when it last ran differs", emptyList<Loop>(), CopiedLoops.toBring(listOf(changed.copy(updatedAt = 1, lastRunAt = 5)), listOf(changed)))
    }

    @Test fun `a person's own loops come in when they are missing and beside when they differ`() {
        val own = Loop("x", "Weekly", "<a/>")
        assertEquals(listOf(own), CopiedLoops.toBring(listOf(own), came))
        assertEquals("Weekly, from the copy", CopiedLoops.toBring(listOf(own), came + own.copy(bpmnXml = "<b/>")).single().name)
        assertEquals("one with no drawing yet", emptyList<Loop>(), CopiedLoops.toBring(listOf(own.copy(bpmnXml = "")), listOf(own.copy(bpmnXml = null))))
    }
}
