package dev.fonebrew.widget

import dev.fonebrew.data.watch.WristSnapshots
import dev.fonebrew.watchbridge.LoopRunSnapshot
import dev.fonebrew.watchbridge.Spend
import dev.fonebrew.watchbridge.StateGlyphKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopRunsTest {

    private fun snap(key: String, name: String = "Nightly triage", step: String? = "Draft", spend: Spend? = null, id: String = key) =
        LoopRunSnapshot(runId = id, loopName = name, stateGlyphKey = key, stepName = step, spend = spend)

    @Test
    fun everyKnownStopReason_mapsToItsOwnState_andAnUnknownKeyKeepsItsWord() {
        val rows = LoopRuns.build(
            listOf(
                snap(StateGlyphKeys.RUNNING), snap(StateGlyphKeys.COMPLETE), snap(StateGlyphKeys.STOPPED),
                snap(StateGlyphKeys.FAILED), snap(WristSnapshots.ENDED_GLYPH_KEY),
            ),
        )
        assertEquals(
            listOf(LoopRunState.RUNNING, LoopRunState.COMPLETE, LoopRunState.STOPPED, LoopRunState.FAILED, LoopRunState.OTHER),
            rows.map { it.state },
        )
        assertEquals(WristSnapshots.ENDED_GLYPH_KEY, rows.last().stateKey)
    }

    @Test
    fun anUnsavedLoop_hasNoName_soTheWidgetSaysSoInItsOwnWords() {
        assertNull(LoopRuns.build(listOf(snap(StateGlyphKeys.COMPLETE, name = WristSnapshots.UNSAVED_LOOP_NAME)), privacy = WidgetPrivacy.ALL_SHOWN).single().loopName)
        assertEquals("Nightly triage", LoopRuns.build(listOf(snap(StateGlyphKeys.COMPLETE)), privacy = WidgetPrivacy.ALL_SHOWN).single().loopName)
    }

    @Test
    fun rowsAreCapped_andStepNamesAreOneLine() {
        val many = (1..9).map { snap(StateGlyphKeys.COMPLETE, id = "r$it", step = "Step\n$it") }
        val rows = LoopRuns.build(many, privacy = WidgetPrivacy.ALL_SHOWN)
        assertEquals(LoopRuns.MAX_ROWS, rows.size)
        assertEquals("Step 1", rows.first().step)
        assertNull(LoopRuns.build(listOf(snap(StateGlyphKeys.RUNNING, step = null)), privacy = WidgetPrivacy.ALL_SHOWN).single().step)
    }

    @Test
    fun spend_isTheLedgersMinorUnitsAsADecimal_withEstimatesFlagged() {
        assertEquals(SpendText("USD 0.42", estimated = false), LoopRuns.spend(Spend(42, "USD", estimated = false)))
        assertEquals(SpendText("INR 12.40", estimated = true), LoopRuns.spend(Spend(1240, "INR", estimated = true)))
        assertEquals("a zero-decimal currency", SpendText("JPY 300", estimated = false), LoopRuns.spend(Spend(300, "JPY", estimated = false)))
        assertEquals("a real zero stays a zero", "USD 0.00", LoopRuns.spend(Spend(0, "USD", estimated = false)).amount)
        val unknown = LoopRuns.spend(Spend(77, "ZZZ", estimated = false))
        assertTrue(unknown.minorUnits)
        assertEquals("77 ZZZ", unknown.amount)
    }

    @Test
    fun aRunWithNoLedgerRows_hasNoSpend_notAZero() {
        assertNull(LoopRuns.build(listOf(snap(StateGlyphKeys.RUNNING, spend = null))).single().spend)
    }
}

class QuickStartAndSizesTest {

    @Test
    fun padsPerSize_matchTheLayouts_oneThreeFourSix() {
        assertEquals(listOf(PadAction.NEW_CHAT), QuickStart.pads(WidgetSize.SMALL))
        assertEquals(3, QuickStart.pads(WidgetSize.WIDE).size)
        assertEquals(4, QuickStart.pads(WidgetSize.MEDIUM).size)
        assertEquals(PadAction.entries.toList(), QuickStart.pads(WidgetSize.LARGE))
        for (size in WidgetSize.entries) {
            val pads = QuickStart.pads(size)
            assertEquals("New chat is always the first (primary) pad", PadAction.NEW_CHAT, pads.first())
            assertEquals("no pad twice", pads.size, pads.toSet().size)
        }
    }

    @Test
    fun everyWidget_hasAtLeastThreeLayouts_fromTwoByOneUp_inGrowingSizes() {
        assertTrue("at least five widgets", WidgetKind.entries.size >= 5)
        for (kind in WidgetKind.entries) {
            val sizes = kind.sizes
            assertTrue("$kind has >= 3 layouts", sizes.size >= 3)
            assertEquals("$kind: one layout per size class", sizes.size, sizes.map { it.size }.toSet().size)
            assertEquals("$kind: distinct breakpoints", sizes.size, sizes.map { it.widthDp to it.heightDp }.toSet().size)
            val smallest = sizes.minBy { it.widthDp * it.heightDp }
            assertTrue("$kind: the smallest layout fits 2x1 (110x40 dp)", smallest.widthDp <= 110f && smallest.heightDp <= 40f)
            val areas = sizes.map { it.widthDp * it.heightDp }
            assertEquals("$kind: listed small to large", areas.sorted(), areas)
        }
    }

    @Test
    fun padBreakpoints_giveEveryPadA48dpTarget_andRoomForItsLabel() {
        // Chrome around the pads: 4 dp widget padding each side, 4 dp gap on each side of every pad.
        val padding = 8f
        val gap = 8f
        // Rows x columns of each pads layout (widget_pads_wide / _medium / _large.xml).
        val grid = mapOf(WidgetSize.WIDE to (1 to 3), WidgetSize.MEDIUM to (2 to 2), WidgetSize.LARGE to (2 to 3))
        for (br in WidgetSizes.PADS.filter { it.size != WidgetSize.SMALL }) {
            val (rows, cols) = grid.getValue(br.size)
            assertEquals("${br.size}: one pad per cell", rows * cols, QuickStart.pads(br.size).size)
            val padHeight = (br.heightDp - padding) / rows - gap
            val padWidth = (br.widthDp - padding) / cols - gap
            assertTrue("${br.size}: pads are >= 48 dp tall at the breakpoint (got $padHeight)", padHeight >= 48f)
            // "New chat" at 12-14 sp is about 53-62 dp wide, plus 1 dp padding each side.
            assertTrue("${br.size}: pads are wide enough for a label (got $padWidth)", padWidth >= 64f)
        }
    }

    /** What Android picks from the size map: of the fits that go in, the nearest in size. */
    private fun at(kind: WidgetKind, w: Float, h: Float, scale: Float = 1f): WidgetFit =
        WidgetFits.of(kind, scale).filter { it.widthDp <= w && it.heightDp <= h }
            .minBy { (w - it.widthDp) * (w - it.widthDp) + (h - it.heightDp) * (h - it.heightDp) }

    @Test
    fun aNarrowOrLargeTextWidget_putsTheTimeUnderItsName() {
        for (kind in WidgetKind.entries - WidgetKind.QUICK_START) {
            assertEquals("$kind 2x2", WidgetSize.LARGE to true, at(kind, 130f, 220f).let { it.size to it.narrow })
            assertEquals("$kind 4x2", WidgetSize.LARGE to false, at(kind, 276f, 220f).let { it.size to it.narrow })
            assertEquals("$kind 4x2 at 1.5x", WidgetSize.MEDIUM to true, at(kind, 276f, 220f, 1.5f).let { it.size to it.narrow })
            assertEquals("$kind 4x3 at 1.5x", WidgetSize.LARGE to true, at(kind, 276f, 338f, 1.5f).let { it.size to it.narrow })
        }
    }

    @Test
    fun aSmallWidget_dropsTheTimeBeforeItCutsALine_andWrapsWhereItCan() {
        for (kind in WidgetKind.entries - WidgetKind.QUICK_START) {
            assertEquals("$kind 2x1", 4, at(kind, 130f, 102f).lines)
            assertEquals("$kind 2x1 at 1.5x", 3, at(kind, 130f, 102f, 1.5f).lines)
            assertEquals("$kind 4x1 keeps one line", 2, at(kind, 276f, 102f).lines)
            assertEquals("$kind landscape row", 2, at(kind, 269f, 51f).lines)
            assertEquals("$kind landscape row at 1.5x", 1, at(kind, 269f, 51f, 1.5f).lines)
            assertTrue("$kind: Android allows 16 sizes", WidgetFits.of(kind, 1.5f).size <= 16)
        }
    }

    @Test
    fun aListTwoCellsWide_putsTheStateUnderTheName_andShowsOnlyRowsThatFit() {
        for (kind in listOf(WidgetKind.NEXT_UP, WidgetKind.LOOP_RUNS)) {
            assertEquals("$kind 2x2", true to 3, at(kind, 130f, 220f).let { it.tight to it.rows })
            assertEquals("$kind 2x2 at 1.5x", true to 2, at(kind, 130f, 220f, 1.5f).let { it.tight to it.rows })
            for (scale in listOf(1f, 1.15f, 1.3f, 1.5f, 2f)) {
                assertTrue("$kind: Android allows 16 sizes", WidgetFits.of(kind, scale).size <= 16)
                // Three cells wide and up, a tall widget never falls back to the layout for two.
                for (w in listOf(240f, 276f, 340f)) for (h in 230..700 step 10) {
                    assertFalse("$kind $w x $h at $scale", at(kind, w, h.toFloat(), scale).tight)
                }
            }
        }
    }

    @Test
    fun theOnePad_fillsAStripTooLowForABorder() {
        assertTrue(at(WidgetKind.QUICK_START, 130f, 51f).fills)
        assertFalse(at(WidgetKind.QUICK_START, 130f, 102f).fills)
    }

    @Test
    fun templates_areFromTheStrategysSet() {
        val allowed = setOf("stat", "card", "list", "next", "progress", "choice", "pads", "media", "image")
        assertTrue(WidgetKind.entries.all { it.template in allowed })
    }

    @Test
    fun oneLine_flattensAndCaps() {
        assertEquals("a b c", oneLine("  a\n\tb   c ", 10))
        assertEquals("abcd…", oneLine("abcdefghij", 5))
        assertEquals("", oneLine("\n\n", 5))
    }
}

class WidgetRoutesTest {

    @Test
    fun everyDestination_roundTripsThroughItsExtra() {
        for (d in WidgetDestination.entries) assertEquals(WidgetRoute(d), WidgetRoutes.parse(d.name, null))
    }

    @Test
    fun unknownOrMissingDestinations_areIgnored() {
        assertNull(WidgetRoutes.parse(null, null))
        assertNull(WidgetRoutes.parse("", null))
        assertNull(WidgetRoutes.parse("DELETE_EVERYTHING", null))
        assertNull(WidgetRoutes.parse("tasks", null))
    }

    @Test
    fun aTaskId_isKeptOnlyForTasks_andOnlyWhenWellFormed() {
        val uuid = "3f2b6c1e-0d4a-4b8e-9a51-2c7d9e0f1a23"
        assertEquals(WidgetRoute(WidgetDestination.TASKS, uuid), WidgetRoutes.parse("TASKS", uuid))
        assertEquals(WidgetRoute(WidgetDestination.TASKS), WidgetRoutes.parse("TASKS", "../../etc"))
        assertEquals(WidgetRoute(WidgetDestination.TASKS), WidgetRoutes.parse("TASKS", "x".repeat(65)))
        assertEquals(WidgetRoute(WidgetDestination.LOOPS), WidgetRoutes.parse("LOOPS", uuid))
    }

    @Test
    fun requestCodes_areUniquePerWidgetAndSlot() {
        val slots = listOf(WidgetRoutes.SLOT_MAIN, WidgetRoutes.SLOT_SMALL, WidgetRoutes.SLOT_ACTION) + PadAction.entries.map(WidgetRoutes::padSlot)
        assertEquals("slots don't collide", slots.size, slots.toSet().size)
        assertTrue(slots.all { it in 0 until WidgetRoutes.SLOTS_PER_WIDGET })
        val codes = (1..50).flatMap { id -> slots.map { WidgetRoutes.requestCode(id, it) } }
        assertEquals(codes.size, codes.toSet().size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aSlotOutOfRange_isRejected() {
        WidgetRoutes.requestCode(1, WidgetRoutes.SLOTS_PER_WIDGET)
    }

    @Test
    fun theInbox_handsARouteOverOnce() {
        val inbox = WidgetRouteInbox()
        assertNull(inbox.consume())
        inbox.offer(WidgetRoute(WidgetDestination.MODELS))
        assertEquals(WidgetRoute(WidgetDestination.MODELS), inbox.pending.value)
        assertEquals(WidgetRoute(WidgetDestination.MODELS), inbox.consume())
        assertNull(inbox.pending.value)
        assertFalse(inbox.consume() != null)
    }
}
