package dev.fonebrew.ui.loops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoopDisabledReasonsTest {
    @Test fun installNamesTheFirstUnmetStep() {
        assertEquals("Download a model first", LoopDisabledReasons.installReason(false, true, true, true))
        assertEquals("Approve every request first", LoopDisabledReasons.installReason(true, true, false, false))
        assertEquals("Choose every model first", LoopDisabledReasons.installReason(true, false, true, false))
        assertEquals("Acknowledge the simulator note first", LoopDisabledReasons.installReason(true, true, true, false))
        assertNull(LoopDisabledReasons.installReason(true, true, true, true))
    }

    @Test fun toolSaveReasons() {
        assertEquals("Unsupported tool", LoopDisabledReasons.toolSaveReason(true, true))
        assertEquals("Fix the arguments first", LoopDisabledReasons.toolSaveReason(false, true))
        assertNull(LoopDisabledReasons.toolSaveReason(false, false))
    }
}
