package dev.fonebrew.ui.rooms

import com.asystemofcells.hyle.cells.HyleMark
import com.asystemofcells.hyle.cells.HyleSnackbarMessage
import com.asystemofcells.hyle.component.HyleCheckState

/**
 * What the Todo list says when a task is checked off, and how a done flag maps to the checkbox.
 * Compose-free so the wording and the state map are JVM-tested; the host that shows it is
 * Hyle's snackbar (word AND glyph AND an Undo, never colour alone).
 */
object TaskDoneNotice {
    const val MESSAGE = "Marked done"
    const val WORD = "DONE"
    const val UNDO = "Undo"

    fun message(onUndo: () -> Unit): HyleSnackbarMessage = HyleSnackbarMessage(
        mark = HyleMark.DONE_TICK,
        word = WORD,
        message = MESSAGE,
        actionLabel = UNDO,
        onAction = onUndo,
    )

    fun checkState(done: Boolean): HyleCheckState =
        if (done) HyleCheckState.CHECKED else HyleCheckState.UNCHECKED
}
