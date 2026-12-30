// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.sync

import dev.fonebrew.domain.loop.Loop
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

    @Test fun `two phones that never met keep both, except where one has only what came with the app`() {
        assertEquals(Move.BOTH, LoopSync.move("a", "b", null))
        assertEquals(Move.TAKE, LoopSync.move("a", "b", null, asItCame = true))
        assertEquals("edited since they agreed, so not as it came", Move.SEND, LoopSync.move("a", "b", "x" to "b"))
    }

    @Test fun `a loop that comes in counts as changed now, and one that was here keeps when it was made and last ran`() {
        val new = LoopSync.arrived(null, "weekly", "Weekly", "<x/>", 500)
        assertEquals(Loop("weekly", "Weekly", "<x/>", createdAt = 500, updatedAt = 500), new)
        val mine = Loop("weekly", "Old", "<o/>", createdAt = 1, updatedAt = 2, lastRunAt = 3)
        assertEquals(mine.copy(name = "Weekly", bpmnXml = "<x/>", updatedAt = 500), LoopSync.arrived(mine, "weekly", "Weekly", "<x/>", 500))
    }
}
