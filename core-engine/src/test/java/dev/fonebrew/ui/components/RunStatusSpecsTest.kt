package dev.fonebrew.ui.components

import com.asystemofcells.hyle.cells.HyleStatuses
import com.asystemofcells.hyle.cells.checkStatusTable
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.loop.AgentRow
import dev.fonebrew.domain.loop.AgentStatus
import dev.fonebrew.domain.loop.RunPhase
import dev.fonebrew.domain.loop.RunView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RunStatusSpecsTest {
    private fun row(status: AgentStatus) = AgentRow("run", null, null, "run", null, status, 0L)

    @Test fun tableIsConsistent_uniqueGlyphAndWord() {
        assertEquals(emptyList<String>(), checkStatusTable(RunStatusSpecs.all))
    }

    @Test fun agentStatesMapToTheSharedVocabulary() {
        assertEquals(HyleStatuses.RUNNING, RunStatusSpecs.forAgent(AgentStatus.RUNNING))
        assertEquals(HyleStatuses.DONE, RunStatusSpecs.forAgent(AgentStatus.DONE))
        assertEquals(HyleStatuses.FAILED, RunStatusSpecs.forAgent(AgentStatus.FAILED))
        // A cancelled step cannot be resumed, so it is STOPPED, not PAUSED.
        assertEquals("STOPPED", RunStatusSpecs.forAgent(AgentStatus.CANCELLED).word)
    }

    @Test fun everyStopReasonHasAGlyphAndWord() {
        StopReason.entries.forEach { r ->
            val s = RunStatusSpecs.forStop(r)
            assert(s.word.isNotBlank())
        }
        assertEquals(HyleStatuses.DONE, RunStatusSpecs.forStop(StopReason.FINISHED))
        assertEquals(HyleStatuses.FAILED, RunStatusSpecs.forStop(StopReason.ENGINE_ERROR))
        assertEquals(RunStatusSpecs.STOPPED, RunStatusSpecs.forStop(StopReason.STEP_LIMIT))
        assertEquals(RunStatusSpecs.STOPPED, RunStatusSpecs.forStop(StopReason.CANCELLED))
    }

    @Test fun runStateFollowsThePhaseThenTheRunRow() {
        assertNull(RunStatusSpecs.forRun(RunView()))
        assertEquals(HyleStatuses.RUNNING, RunStatusSpecs.forRun(RunView(phase = RunPhase.RUNNING)))
        assertEquals(HyleStatuses.DONE, RunStatusSpecs.forRun(RunView(phase = RunPhase.FINISHED)))
        assertEquals(HyleStatuses.FAILED, RunStatusSpecs.forRun(RunView(phase = RunPhase.FINISHED, agents = mapOf("run" to row(AgentStatus.FAILED)))))
        assertEquals(RunStatusSpecs.STOPPED, RunStatusSpecs.forRun(RunView(phase = RunPhase.FINISHED, agents = mapOf("run" to row(AgentStatus.CANCELLED)))))
    }

    @Test fun headerLosesItsLeadingPhaseWord() {
        assertEquals("Writer · step 2 of ≤12 · 3.1s", RunStatusSpecs.headerDetail("running · Writer · step 2 of ≤12 · 3.1s"))
        assertEquals("4 step(s) · 9s", RunStatusSpecs.headerDetail("finished · 4 step(s) · 9s"))
        assertEquals("", RunStatusSpecs.headerDetail("running"))
    }
}
