package dev.fonebrew.ui.confirm

import com.asystemofcells.hyle.cells.HYLE_DANGER_GLYPH
import com.asystemofcells.hyle.cells.HyleButtonTone
import com.asystemofcells.hyle.cells.HyleConfirmGateKind
import com.asystemofcells.hyle.cells.HyleConfirmRole
import com.asystemofcells.hyle.cells.HyleMark
import com.asystemofcells.hyle.cells.confirmSpecProblems
import com.asystemofcells.hyle.cells.planHyleConfirm
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.ui.loops.StagePresenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmSpecsTest {

    private fun impact(edges: List<String> = emptyList(), orphans: List<String> = emptyList()) =
        StagePresenter.DeleteImpactPreview("n1", "Review", edges, orphans.map { "id-$it" }, orphans)

    private fun loop(name: String = "Nightly", state: LoopState = LoopState.UNUSED, lastRunAt: Long? = null) =
        Loop(id = "l1", name = name, state = state, lastRunAt = lastRunAt)

    private fun assertSafeFirstRiskyLast(spec: com.asystemofcells.hyle.cells.HyleConfirmSpec) {
        assertEquals(emptyList<String>(), confirmSpecProblems(spec))
        val plan = planHyleConfirm(spec, gateSatisfied = true, docked = false)
        assertEquals(HyleConfirmRole.SAFE, plan.buttons.first().role)
        assertEquals(HyleConfirmRole.RISKY, plan.buttons.last().role)
        assertEquals(HyleConfirmRole.SAFE, plan.dismissMapsTo)
        assertTrue(plan.buttons.first().initialFocus)
    }

    @Test fun nodeDeleteKeepsTextAndIsPlainConfirm() {
        val s = ConfirmSpecs.nodeDelete("Summarise")
        assertSafeFirstRiskyLast(s)
        assertEquals("Delete “Summarise”?", s.title)
        assertEquals("Removes the node and any edges connected to it. This can't be undone.", s.body)
        assertEquals(null, s.gate)
        assertEquals("Cancel", s.safe.label)
        assertEquals("Delete", s.risky.label)
        val risky = planHyleConfirm(s, true, false).buttons.last()
        assertEquals(HYLE_DANGER_GLYPH, risky.glyph)
        assertTrue(risky.enabled)
    }

    @Test fun stageDeleteListsImpactAsFacts() {
        val s = ConfirmSpecs.stageDelete(impact(listOf("A → B"), listOf("C")))
        assertSafeFirstRiskyLast(s)
        assertEquals(
            listOf("Connections removed:", "• A → B", "No longer reachable from Start:", "• C"),
            s.facts,
        )
        assertEquals("This can't be undone.", s.body)
    }

    @Test fun stageDeleteWithNoConnectionsSaysSo() {
        val s = ConfirmSpecs.stageDelete(impact())
        assertEquals(listOf("This stage has no connections yet."), s.facts)
        assertSafeFirstRiskyLast(s)
    }

    @Test fun neverRunDraftIsPlainConfirm() {
        val l = loop()
        assertFalse(ConfirmSpecs.loopDeleteNeedsTyping(l))
        val s = ConfirmSpecs.loopDelete(l)
        assertEquals(null, s.gate)
        assertSafeFirstRiskyLast(s)
    }

    @Test fun loopWithHistoryNeedsTypedName() {
        for (l in listOf(loop(state = LoopState.RUNNING), loop(state = LoopState.RETIRED), loop(lastRunAt = 5L))) {
            assertTrue(ConfirmSpecs.loopDeleteNeedsTyping(l))
            val s = ConfirmSpecs.loopDelete(l)
            assertEquals(HyleConfirmGateKind.TYPED, s.gate?.kind)
            assertEquals("Nightly", s.gate?.expected)
            val locked = planHyleConfirm(s, gateSatisfied = false, docked = false).buttons.last()
            assertFalse(locked.enabled)
            assertTrue(locked.disabledReason != null)
            assertTrue(planHyleConfirm(s, gateSatisfied = true, docked = false).buttons.last().enabled)
            assertSafeFirstRiskyLast(s)
        }
    }

    @Test fun typedPhraseIsTrimmedAndBlankNameFallsBackToPlain() {
        assertEquals("Nightly", ConfirmSpecs.loopDelete(loop("  Nightly ", LoopState.RETIRED)).gate?.expected)
        val blank = loop("  ", LoopState.RETIRED)
        assertFalse(ConfirmSpecs.loopDeleteNeedsTyping(blank))
        val s = ConfirmSpecs.loopDelete(blank)
        assertEquals(null, s.gate)
        assertEquals("Delete “Untitled loop”?", s.title)
    }

    @Test fun freeTierConsentIsWatchedAndKeepsText() {
        val once = ConfirmSpecs.freeTierConsent("https://x.test/list", enableAuto = false)
        val auto = ConfirmSpecs.freeTierConsent("https://x.test/list", enableAuto = true)
        assertSafeFirstRiskyLast(once)
        assertEquals(HyleButtonTone.WATCHED_OUTLINE, once.riskyTone)
        assertEquals(HyleMark.RING, planHyleConfirm(once, true, false).buttons.last().glyph)
        assertTrue(once.body.endsWith("this is the only time it reaches out for this list."))
        assertTrue(auto.body.endsWith("until you turn it off."))
        assertTrue(auto.body.contains("https://x.test/list"))
        assertEquals("Allow", auto.risky.label)
    }

    @Test fun runMeterPrecedenceMatchesTheOldBar() {
        assertTrue(ConfirmSpecs.runMeter(1000L, 5, 250L, 2) is ConfirmSpecs.RunMeter.TokenFraction)
        assertEquals(
            ConfirmSpecs.RunMeter.Steps(2, 5, "2 of 5 steps"),
            ConfirmSpecs.runMeter(null, 5, 0L, 2),
        )
        assertEquals(ConfirmSpecs.RunMeter.None, ConfirmSpecs.runMeter(null, null, 0L, 2))
        assertEquals(ConfirmSpecs.RunMeter.None, ConfirmSpecs.runMeter(0L, 0, 0L, 2))
    }

    @Test fun runMeterClampsOverrun() {
        assertEquals(ConfirmSpecs.RunMeter.Steps(5, 5, "5 of 5 steps"), ConfirmSpecs.runMeter(null, 5, 0L, 9))
    }

    @Test fun noticesCarryGlyphAndWord() {
        for (n in listOf(ConfirmSpecs.verdictMarked("Good"), ConfirmSpecs.addedToProjects(), ConfirmSpecs.nothingToRead())) {
            assertTrue(n.word.isNotBlank())
            assertTrue(n.message.isNotBlank())
        }
        assertEquals("Undo", ConfirmSpecs.verdictMarked("Good").actionLabel)
        assertEquals(null, ConfirmSpecs.nothingToRead().actionLabel)
    }
}
