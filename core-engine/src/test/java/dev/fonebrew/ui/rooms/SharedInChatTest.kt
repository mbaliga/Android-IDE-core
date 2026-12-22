package dev.fonebrew.ui.rooms

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.MessageTree
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedInChatTest {
    private fun node(id: String, parent: String?, text: String = "", meta: Map<String, String> = emptyMap()) =
        MessageNode(id = id, parentId = parent, role = Role.USER, content = text, createdAt = 0, metadata = meta)

    @Test fun `every branch of this chat counts, and no other chat`() {
        val doc = DocRef("d1", "Plan")
        val tree = MessageTree(
            listOf(
                node("a", null, "See https://example.org/x. And (https://example.org/y)", mapOf(DocMetadata.DOCS_KEY to DocMetadata.encodeRefs(listOf(doc)))),
                node("b", "a", "again https://example.org/x", mapOf(Conversations.IMAGE_KEY to "/p.png")),
                node("c", "a", "", mapOf(DocMetadata.DOCS_KEY to DocMetadata.encodeRefs(listOf(doc)))),
                node("z", null, "https://elsewhere.org"),
            ),
        )
        val shared = sharedIn(tree, "a")
        assertEquals(listOf("https://example.org/x", "https://example.org/y"), shared.links)
        assertEquals(listOf("/p.png"), shared.pictures)
        assertEquals(listOf(doc), shared.documents)
        assertEquals(emptyList<String>(), sharedIn(tree, "gone").links)
    }
}
