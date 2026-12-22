package dev.fonebrew.domain.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkbenchTest {
    private val phone = DisplayFingerprint(0, ScreenClass.PHONE, DensityBucket.XXHDPI)
    private val desk = DisplayFingerprint(2, ScreenClass.DESKTOP, DensityBucket.XXHDPI)
    private val store = InMemoryLayoutStore()
    private val portrait = SizeDp(412f, 840f)
    private val dock = SizeDp(1280f, 720f)

    private fun bench(fp: DisplayFingerprint = phone, size: SizeDp = portrait) = Workbench(store, fp, size)

    @Test
    fun everyDefaultLayoutOnlyUsesPanesThatHaveContentAndFitsItsClass() {
        for (c in ScreenClass.entries) {
            val l = WorkbenchPanes.default(c)
            assertTrue(l.panes().all { it.kind in WorkbenchPanes.ALLOWED })
        }
        assertTrue(bench().fits)
        assertTrue(bench(desk, dock).fits)
    }

    @Test
    fun layoutIsPersistedAndRestoredPerDisplay() {
        val a = bench()
        assertTrue(a.execute(WorkbenchCommands.GROW).changed)
        val savedAfterEdit = a.layout
        val b = bench()
        assertEquals(LayoutSource.STORED, b.restoredFrom)
        assertEquals(savedAfterEdit, b.layout)
        assertEquals(LayoutSource.PRESET, bench(desk, dock).restoredFrom)
    }

    @Test
    fun attachingAndDetachingADisplayKeepsEachLayoutAndNeverLosesTheOther() {
        val w = bench()
        w.execute(WorkbenchCommands.GROW)
        val phoneLayout = w.layout
        w.onDisplayChanged(desk, dock)
        assertEquals(LayoutSource.PRESET, w.restoredFrom)
        w.execute(CommandIds.MAXIMISE)
        val deskLayout = w.layout
        w.onDisplayChanged(phone, portrait)
        assertEquals(phoneLayout, w.layout)
        w.onDisplayChanged(desk, dock)
        assertEquals(deskLayout, w.layout)
    }

    @Test
    fun aCorruptOrForeignStoredLayoutFallsBackToTheDefaultAndSaysWhy() {
        store.write(phone.storageKey, "not json")
        assertEquals(LayoutSource.PRESET, bench().restoredFrom.also { })
        assertNotNull(bench().fallbackReason)
        val withGit = LayoutCodec().encode(PaneLayoutPresets.desktopCoding.layout)
        store.write(phone.storageKey, withGit)
        val w = bench()
        assertEquals(LayoutSource.PRESET, w.restoredFrom)
        assertTrue(w.layout.panes().all { it.kind in WorkbenchPanes.ALLOWED })
    }

    @Test
    fun keyboardCommandsFocusSplitMaximiseCloseAndUndoWithAMessageEachTime() {
        val w = bench(desk, dock)
        assertEquals(PaneId(PaneKind.EDITOR), w.layout.focused)
        assertTrue(w.execute(CommandIds.FOCUS_RIGHT).changed)
        assertTrue(w.layout.focused.kind != PaneKind.EDITOR)
        assertFalse(w.execute(CommandIds.FOCUS_RIGHT).message.isBlank())
        w.execute(WorkbenchCommands.FOCUS_NEXT)
        assertTrue(w.execute(CommandIds.MAXIMISE).changed)
        assertEquals(w.layout.focused, w.layout.maximised)
        assertTrue(w.execute(CommandIds.MAXIMISE).changed)
        assertNull(w.layout.maximised)
        // Opening a second editor is allowed (multi); a second terminal never is.
        w.execute(WorkbenchCommands.FOCUS_PREVIOUS)
        w.focus(PaneId(PaneKind.EDITOR))
        assertTrue(w.execute(CommandIds.SPLIT_RIGHT).changed)
        assertTrue(PaneId(PaneKind.EDITOR, 2) in w.layout.panes())
        assertTrue(w.execute(WorkbenchCommands.UNDO).changed)
        assertTrue(PaneId(PaneKind.EDITOR, 2) !in w.layout.panes())
        assertTrue(w.execute(WorkbenchCommands.REDO).changed)
    }

    @Test
    fun terminalToggleAndClosingTheLastPaneAreHandledHonestly() {
        val w = bench()
        assertTrue(w.execute(CommandIds.TOGGLE_TERMINAL).changed)
        assertTrue(PaneId(PaneKind.TERMINAL) !in w.layout.panes())
        val last = w.execute(WorkbenchCommands.CLOSE_PANE)
        assertFalse(last.changed)
        assertTrue(last.message.contains("last"))
        assertTrue(w.execute(CommandIds.TOGGLE_TERMINAL).changed)
        assertTrue(PaneId(PaneKind.TERMINAL) in w.layout.panes())
    }

    @Test
    fun aWindowTooSmallForTheLayoutShowsOnlyTheFocusedPaneNeverAnUndersizedOne() {
        val w = bench(phone, SizeDp(412f, 240f))
        assertFalse(w.fits)
        val shown = w.arranged().rects.keys
        assertEquals(setOf(w.layout.focused), shown)
        w.onContainerChanged(SizeDp(412f, 840f))
        assertEquals(w.layout.panes().toSet(), w.arranged().rects.keys)
    }

    @Test
    fun resetRestoresTheDefaultAndForgetsTheStoredLayout() {
        val w = bench()
        w.execute(WorkbenchCommands.GROW)
        assertTrue(w.execute(WorkbenchCommands.RESET).changed)
        assertEquals(WorkbenchPanes.default(ScreenClass.PHONE).root, w.layout.root)
        assertEquals(WorkbenchPanes.default(ScreenClass.PHONE).root, bench().layout.root)
    }

    @Test
    fun unknownCommandsAreRefusedWithAMessage() {
        val r = bench().execute("nope")
        assertFalse(r.changed)
        assertFalse(r.message.isBlank())
    }

    @Test
    fun everyAdvertisedCommandIsHandled() {
        for (spec in WorkbenchCommands.ALL) {
            val w = bench(desk, dock)
            val r = w.execute(spec.id)
            assertFalse("${spec.id} gave no message", r.message.isBlank())
            assertFalse("${spec.id} is unknown", r.message.startsWith("That command is not available"))
        }
    }
}
