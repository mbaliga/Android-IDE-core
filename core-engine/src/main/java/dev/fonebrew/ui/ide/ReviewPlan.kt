package dev.fonebrew.ui.ide

import com.asystemofcells.hyle.cells.HyleBannerTone
import com.asystemofcells.hyle.cells.HyleMark
import com.asystemofcells.hyle.cells.HyleStatusSpec
import com.asystemofcells.hyle.cells.HyleStatuses
import dev.fonebrew.domain.diff.ChangeOp

/** Compose-free decisions of the review sheet (JVM-tested). */
object ReviewPlan {
    /** The glyph of a file's change. Review shows the working change, so it is never "staged". */
    fun markFor(op: ChangeOp): HyleMark = when (op) {
        ChangeOp.CREATE -> HyleMark.ADDED_PLUS
        ChangeOp.MODIFY -> HyleMark.MODIFIED_TILDE
        ChangeOp.DELETE -> HyleMark.DELETED_MINUS
    }

    /** The word that goes with that glyph (the mark itself carries none). */
    fun wordFor(op: ChangeOp): String = when (op) {
        ChangeOp.CREATE -> HyleStatuses.ADDED.word
        ChangeOp.MODIFY -> HyleStatuses.MODIFIED.word
        ChangeOp.DELETE -> HyleStatuses.DELETED.word
    }.lowercase()

    /** What the commit button says while it cannot be pressed, or null when it is not blocked by a missing choice. */
    fun commitDisabledReason(anyApproved: Boolean, busy: Boolean, hasFiles: Boolean): String? = when {
        busy || !hasFiles -> null
        !anyApproved -> "Approve a hunk first"
        else -> null
    }

    /** The banner shown while every hunk is switched off; null otherwise. */
    data class Notice(val tone: HyleBannerTone, val status: HyleStatusSpec, val body: String)

    fun allSkippedNotice(anyApproved: Boolean, hasFiles: Boolean): Notice? =
        if (hasFiles && !anyApproved) Notice(HyleBannerTone.NEUTRAL, HyleStatuses.NEEDS_YOU, "Every hunk is skipped, so nothing will be applied. Switch one to APPLIED to continue.")
        else null
}
