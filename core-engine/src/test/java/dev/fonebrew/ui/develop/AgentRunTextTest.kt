package dev.fonebrew.ui.develop

import com.asystemofcells.hyle.cells.HyleBannerTone
import com.asystemofcells.hyle.cells.HyleMeterMode
import com.asystemofcells.hyle.cells.HyleStatuses
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.SessionOutcome
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.agent.TurnUsage
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.ui.components.RunStatusSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentRunTextTest {
    private fun outcome(stop: StopReason, detail: String = "d", totals: RunTotals = RunTotals()) =
        SessionOutcome(stop, detail, emptyList(), ChangeSet(emptyList()), null, emptyList(), totals)

    @Test fun stepCapBoundsComeFromTheEngineClamp() {
        assertEquals(1, StepCapBounds.min)
        assertEquals(AgentBudgets.HARD_MAX_STEPS, StepCapBounds.max)
        assertEquals(AgentBudgets.DEFAULT_STEPS, StepCapBounds.default)
        assertEquals(StepCapBounds.max, StepCapBounds.clamp(999))
        assertEquals(StepCapBounds.min, StepCapBounds.clamp(-4))
        assertEquals(7, StepCapBounds.clamp(7))
    }

    @Test fun finishedRunIsDoneAndNamesTheCount() {
        val n = AgentNotice.proposed(outcome(StopReason.FINISHED, "all read"), 2)
        assertEquals(HyleStatuses.DONE, n.status)
        assertEquals("Agent finished: all read - 2 change(s) proposed", n.text)
        assertFalse(n.failed)
    }

    @Test fun capStopIsStoppedNotDone() {
        assertEquals(RunStatusSpecs.STOPPED, AgentNotice.proposed(outcome(StopReason.STEP_LIMIT), 1).status)
    }

    @Test fun noLogStillSaysDone() {
        assertEquals("done - 0 change(s) proposed", AgentNotice.proposed(null, 0).text)
    }

    @Test fun failureBecomesAnErrorBannerWithGlyphAndWord() {
        val b = AgentBanners.forNotice(AgentNotice.failed("timeout"))
        assertNotNull(b)
        assertEquals(HyleBannerTone.ERROR, b!!.tone)
        assertEquals(HyleStatuses.FAILED, b.status)
        assertEquals("timeout", b.body)
        assertEquals("The run failed.", AgentNotice.failed(null).text)
        assertNull(AgentBanners.forNotice(AgentNotice.running("step 2…")))
    }

    @Test fun cloudChoiceBannerIsWarningAndNeedsYou() {
        assertEquals(HyleBannerTone.WARNING, AgentBanners.cloudChoice("x").tone)
        assertEquals(HyleStatuses.NEEDS_YOU, AgentBanners.needsYou("x").status)
    }

    @Test fun meterIsStripedWhenNoUsageWasReported() {
        val unknown = RunTotals().plus(null)
        assertEquals(HyleMeterMode.UNKNOWN, AgentMeter.plan(unknown, 300_000).mode)
        val known = RunTotals().plus(TurnUsage(1000, 500, estimated = true, costMinor = 0))
        val p = AgentMeter.plan(known, 300_000)
        assertEquals(HyleMeterMode.KNOWN, p.mode)
        assertEquals(1500, p.done)
        assertEquals("1500 of 300000 tokens (estimated)", p.twin)
    }

    @Test fun onDeviceRunNeverShowsMoney() {
        var asked = false
        val line = AgentMeter.costLine(RunTotals(), cloud = false) { asked = true; "$0.00" }
        assertFalse(asked)
        assertFalse(line.contains("0.00"))
        assertTrue(line.contains("on-device"))
    }

    @Test fun cloudCostKeepsThePresentersWording() {
        val t = RunTotals().plus(TurnUsage(10, 10, estimated = false, costMinor = 250))
        assertEquals("cost: ≈ 2.50 (estimated from your price book)", AgentMeter.costLine(t, true) { "%.2f".format(it / 100.0) })
    }
}
