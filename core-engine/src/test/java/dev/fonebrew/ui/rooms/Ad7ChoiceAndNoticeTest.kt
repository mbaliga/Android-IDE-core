package dev.fonebrew.ui.rooms

import com.asystemofcells.hyle.cells.HyleMark
import com.asystemofcells.hyle.cells.HyleProvenanceSource
import com.asystemofcells.hyle.cells.HyleProvenanceText
import com.asystemofcells.hyle.cells.snackbarAnnouncement
import com.asystemofcells.hyle.cells.snackbarDurationMs
import com.asystemofcells.hyle.component.HyleCheckState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ad7ChoiceAndNoticeTest {
    @Test fun onDeviceIsFirstAndNotWatched() {
        val first = ProviderScopeChoice.cards.first()
        assertEquals("On-device", first.title)
        assertEquals(HyleProvenanceSource.ON_DEVICE, first.source)
        assertFalse(first.watched)
    }

    @Test fun cloudIsWatchedAndSaysCloudInWords() {
        val cloud = ProviderScopeChoice.cards.last()
        assertEquals(HyleProvenanceSource.CLOUD, cloud.source)
        assertTrue(cloud.watched)
        assertTrue(cloud.title.contains("watched"))
        val label = HyleProvenanceText.label(cloud.source, null, cloud.watched, compact = false)
        assertTrue(label.contains("CLOUD"))
        assertTrue(label.contains("WATCHED"))
    }

    @Test fun markedDoneNoticeHasGlyphWordAndUndo() {
        var undone = 0
        val m = TaskDoneNotice.message { undone++ }
        assertEquals("Marked done", m.message)
        assertEquals("DONE", m.word)
        assertEquals(HyleMark.DONE_TICK, m.mark)
        assertTrue(m.hasAction)
        assertEquals("Marked done. Undo", snackbarAnnouncement(m))
        assertEquals(8000L, snackbarDurationMs(m.hasAction))
        m.onAction!!.invoke()
        assertEquals(1, undone)
    }

    @Test fun doneFlagMapsToCheckState() {
        assertEquals(HyleCheckState.CHECKED, TaskDoneNotice.checkState(true))
        assertEquals(HyleCheckState.UNCHECKED, TaskDoneNotice.checkState(false))
    }
}
