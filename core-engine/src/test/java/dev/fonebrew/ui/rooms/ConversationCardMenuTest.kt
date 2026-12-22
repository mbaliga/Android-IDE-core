package dev.fonebrew.ui.rooms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationCardMenuTest {

    @Test fun `a plain chat offers star, rename, project, choosing several, its record and archive`() {
        val items = conversationCardMenuItems(bookmarked = false, hasLineageSource = false)
        assertEquals(listOf("toggle_star", "rename", "assign_project", "several", "record", "archive"), items.map { it.id })
        assertEquals("Star", items[0].label)
    }

    @Test fun `a starred chat offers Remove star, not Star`() {
        val items = conversationCardMenuItems(bookmarked = true, hasLineageSource = false)
        assertEquals("Remove star", items.single { it.id == "toggle_star" }.label)
    }

    @Test fun `a forked chat can open the one it came from`() {
        val items = conversationCardMenuItems(bookmarked = false, hasLineageSource = true)
        assertTrue(items.any { it.id == "open_source" })
    }

    @Test fun `an archived chat can be brought back`() {
        val items = conversationCardMenuItems(bookmarked = false, hasLineageSource = false, archived = true)
        assertEquals("Bring back", items.single { it.id == "archive" }.label)
    }

    @Test fun `nothing here deletes, because the message tree only grows`() {
        assertTrue(conversationCardMenuItems(bookmarked = true, hasLineageSource = true).none { it.destructive })
    }

    @Test fun `a chat can become a loop where the loop maker can be reached`() {
        assertEquals("Make a loop from it", conversationCardMenuItems(bookmarked = false, hasLineageSource = false, canMakeLoop = true).single { it.id == "loop" }.label)
    }

    @Test fun `every item is enabled`() {
        assertFalse(conversationCardMenuItems(bookmarked = false, hasLineageSource = true).any { !it.enabled })
    }
}
