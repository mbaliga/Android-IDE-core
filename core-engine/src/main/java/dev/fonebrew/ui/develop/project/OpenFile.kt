// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop.project

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.fonebrew.domain.project.DocumentSession
import dev.fonebrew.domain.project.Draft

/** The file in the editor. [ProjectController] holds it, so it and its undo history outlast the screen that shows it. */
class OpenFile(val spot: FileSpot, val opened: DocumentSession.Companion.Opened) {
    private val session: DocumentSession? = (opened as? DocumentSession.Companion.Opened.Ok)?.session

    /** Words left from another time, waiting for a yes or a no. Nothing is written over them until then. */
    var recovered: Draft? by mutableStateOf((opened as? DocumentSession.Companion.Opened.Ok)?.recovered)

    /** Where the cursor and the page were. */
    var cursorStart = 0
    var cursorEnd = 0
    var scroll = 0
    /** The marked words of [spot] have been shown, so coming back doesn't jump to them again. */
    var spotSeen = false

    /** Set by [resume], so the editor can say so once. */
    var wordsPutBack = false

    /** The unsaved words are only in memory, because the phone had no room for them. */
    var notKept: Boolean by mutableStateOf(false)
        private set

    val unsaved: Boolean get() = recovered != null || session?.isDirty == true

    /** Copies unsaved words out of memory, in case the app is closed. */
    fun keep(nowMs: Long) { if (recovered == null && session != null) notKept = !session.persistDraft(nowMs) }

    /**
     * Puts kept words back without asking, when they belong to the very text on disk: someone coming back to a
     * file they never closed expects it as they left it. Undo takes them out. Otherwise the editor asks.
     */
    fun resume() {
        val d = recovered ?: return
        if (session == null || d.baseRevision != session.revision) return
        session.adoptDraft(d)
        recovered = null
        wordsPutBack = true
    }
}
