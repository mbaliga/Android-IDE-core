package dev.fonebrew.ui.ide

import com.asystemofcells.hyle.cells.HyleMark
import com.asystemofcells.hyle.cells.fileChangeMarkSupported
import dev.fonebrew.domain.diff.ChangeOp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPlanTest {
    @Test fun everyChangeOpHasASupportedMarkAndAWord() {
        ChangeOp.entries.forEach { assertTrue(fileChangeMarkSupported(ReviewPlan.markFor(it))) }
        assertEquals(HyleMark.ADDED_PLUS, ReviewPlan.markFor(ChangeOp.CREATE))
        assertEquals(HyleMark.MODIFIED_TILDE, ReviewPlan.markFor(ChangeOp.MODIFY))
        assertEquals(HyleMark.DELETED_MINUS, ReviewPlan.markFor(ChangeOp.DELETE))
        assertEquals("modified", ReviewPlan.wordFor(ChangeOp.MODIFY))
        assertEquals("added", ReviewPlan.wordFor(ChangeOp.CREATE))
        assertEquals("deleted", ReviewPlan.wordFor(ChangeOp.DELETE))
    }

    @Test fun commitSaysWhatBlocksItOnlyWhenTheUserCanFixIt() {
        assertEquals("Approve a hunk first", ReviewPlan.commitDisabledReason(anyApproved = false, busy = false, hasFiles = true))
        assertNull(ReviewPlan.commitDisabledReason(anyApproved = true, busy = false, hasFiles = true))
        assertNull(ReviewPlan.commitDisabledReason(anyApproved = false, busy = true, hasFiles = true))
        assertNull(ReviewPlan.commitDisabledReason(anyApproved = false, busy = false, hasFiles = false))
    }

    @Test fun allSkippedBannerAppearsOnlyThen() {
        assertNotNull(ReviewPlan.allSkippedNotice(anyApproved = false, hasFiles = true))
        assertNull(ReviewPlan.allSkippedNotice(anyApproved = true, hasFiles = true))
        assertNull(ReviewPlan.allSkippedNotice(anyApproved = false, hasFiles = false))
    }
}
