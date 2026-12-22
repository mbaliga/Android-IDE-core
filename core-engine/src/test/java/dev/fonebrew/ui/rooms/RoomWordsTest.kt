package dev.fonebrew.ui.rooms

import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.domain.thread.ThreadChains
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.TreeFork
import dev.fonebrew.ui.develop.DEVELOP_TAB_TERMINAL
import dev.fonebrew.ui.develop.DEVELOP_TAB_WORKBENCH
import dev.fonebrew.ui.develop.developTabs
import dev.fonebrew.ui.loops.loopDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomWordsTest {

    private val chat = Conversations.Summary("r", "Trip", emptyList(), 0, 4, "leaf")

    @Test fun `a plain chat's second line is only when it was last used`() {
        assertEquals("yesterday", chatDetail(chat, project = null, from = null, fromTitle = null, whenText = "yesterday"))
    }

    @Test fun `project, branches and origin join it when there are any`() {
        val from = ThreadChains.LineagePointer(srcRootId = "s", srcNodeId = "m", lineageKind = TreeFork.LineageKind.SPAWN)
        assertEquals(
            "yesterday  ·  Home  ·  3 branches  ·  Started from Budget",
            chatDetail(chat.copy(branchCount = 3), "Home", from, "Budget", whenText = "yesterday"),
        )
    }

    @Test fun `the terminal is in Develop once, and the workbench only where there is width for it`() {
        assertEquals(1, developTabs(wide = false).count { it.first == DEVELOP_TAB_TERMINAL })
        assertFalse(developTabs(wide = false).any { it.first == DEVELOP_TAB_WORKBENCH })
        assertTrue(developTabs(wide = true).any { it.first == DEVELOP_TAB_WORKBENCH })
    }

    @Test fun `a loop says whether it has run`() {
        val loop = Loop(id = "l", name = "Digest", updatedAt = 1)
        assertEquals("Not run yet  ·  t1", loopDetail(loop) { "t$it" })
        assertEquals("Last run t9", loopDetail(loop.copy(lastRunAt = 9)) { "t$it" })
        assertEquals("Retired  ·  t1", loopDetail(loop.copy(state = LoopState.RETIRED, lastRunAt = 9)) { "t$it" })
    }
}
