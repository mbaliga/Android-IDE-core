package dev.fonebrew.ui.components

import com.asystemofcells.hyle.cells.HyleMeterMode
import dev.fonebrew.domain.scope.ContextAssembly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetMeterPlanTest {
    private fun meter(used: Int, total: Int, over: Boolean = false) =
        ContextAssembly.BudgetMeter(usedTokens = used, availableTokens = total, corpusTokens = used, reservedTokens = 0, totalTokens = total, overBudget = over)

    @Test fun knownWindowIsSegmentedWithAPercentTwin() {
        val p = BudgetMeterPlans.of(meter(2048, 8192))
        assertEquals(HyleMeterMode.KNOWN, p.mode)
        assertEquals("25% of budget · 2048 of 8192 tokens", p.twin)
        assertNull(p.overBudgetLine)
    }

    @Test fun unknownWindowIsStripedNotAnEmptyBar() {
        assertEquals(HyleMeterMode.UNKNOWN, BudgetMeterPlans.of(meter(0, 0)).mode)
    }

    @Test fun overBudgetIsGlyphLedAndSpoken() {
        val m = meter(9000, 8192, over = true)
        assertTrue(BudgetMeterPlans.of(m).overBudgetLine!!.startsWith("⚠"))
        assertTrue(BudgetMeterPlans.spoken("Context budget", m).endsWith("over budget on pinned context"))
    }
}
