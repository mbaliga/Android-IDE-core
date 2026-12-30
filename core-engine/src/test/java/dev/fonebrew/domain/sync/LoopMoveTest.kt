// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.sync

import dev.fonebrew.domain.sync.LoopSync.Move
import org.junit.Assert.assertEquals
import org.junit.Test

class LoopMoveTest {
    @Test fun `only the side that changed since they agreed is written over`() {
        val last = "a" to "a"
        assertEquals(Move.NOTHING, LoopSync.move("a", "a", last))
        assertEquals(Move.SEND, LoopSync.move("b", "a", last))
        assertEquals(Move.TAKE, LoopSync.move("a", "b", last))
        assertEquals(Move.BOTH, LoopSync.move("b", "c", last))
        assertEquals("both changed the same way", Move.NOTHING, LoopSync.move("b", "b", last))
    }

    @Test fun `a loop whose signature was taken off on arrival is not new here`() = assertEquals(Move.NOTHING, LoopSync.move("clean", "signed", "clean" to "signed"))

    @Test fun `when theirs came in beside ours, ours may be sent`() = assertEquals(Move.SEND, LoopSync.move("ours", "theirs", "" to "theirs"))

    @Test fun `with nothing remembered ours is sent, as Git keeps the other`() = assertEquals(Move.SEND, LoopSync.move("a", "b", null))
}
