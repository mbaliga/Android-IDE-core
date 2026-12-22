package dev.fonebrew.data.search

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.tree.MessageTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

class AskEverythingTest {
    private fun node(id: String, parent: String?, role: Role, text: String, at: Long) =
        MessageNode(id = id, parentId = parent, role = role, content = text, createdAt = at)

    private val tree = MessageTree(
        listOf(
            node("q", null, Role.USER, "When is the caterer coming?", 0),
            node("a1", "q", Role.ASSISTANT, "<think>hm</think>Friday at noon.", 1),
            node("a2", "q", Role.ASSISTANT, "On Monday.", 2),
            node("note", "a1", Role.USER, "The hall costs 9,000.", 3),
            node("other", null, Role.USER, "Something else", 4),
        ),
    )

    @Test fun `each reply is read with its question, on every branch`() {
        val chat = AskEverything.chat(tree, "q", "Launch day", ZoneOffset.UTC)!!
        assertEquals(listOf("a1", "a2", "note"), chat.messageIds)
        val sections = chat.search.document.sections
        assertEquals("When is the caterer coming?\n\nFriday at noon.", sections[0].text)
        assertEquals("The hall costs 9,000.", sections[2].text)
        assertEquals("1 Jan 1970", sections[0].label)
        val best = DocSearch.bestAcross(listOf(chat.search), "caterer Friday", 2000, 8).first()
        assertEquals("a1", chat.messageIds[best.section])
    }

    @Test fun `a chat that is gone is left out`() {
        assertNull(AskEverything.chat(tree, "missing", "", ZoneOffset.UTC))
    }
}
