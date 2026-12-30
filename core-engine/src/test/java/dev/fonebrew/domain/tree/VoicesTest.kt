// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.tree

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicesTest {
    private var at = 0L
    private fun n(id: String, parent: String?, role: Role, said: String = id, who: String? = null) =
        MessageNode(id, parent, role, said, createdAt = at++, metadata = who?.let { mapOf(Voices.KEY to parent!!, "agent" to it) }.orEmpty())

    @Test fun `the next question is asked with what every voice said before it`() {
        val tree = MessageTree(listOf(
            n("q1", null, Role.USER), n("a", "q1", Role.ASSISTANT, "<think>hm</think>Tea.", "Ada"), n("b", "q1", Role.ASSISTANT, "Coffee.", "Bo"), n("c", "q1", Role.ASSISTANT, " ", "Cy"),
            n("q2", "q1", Role.USER), n("a2", "q2", Role.ASSISTANT), n("q3", "a2", Role.USER),
        ))
        val path = tree.pathToRoot("q3")
        assertTrue(Voices.mayBeIn(path))
        val read = Voices.into(path, tree::childrenOf)
        assertEquals(listOf("q1", "voices-q1", "q2", "a2", "q3"), read.map { it.id })
        assertEquals("Ada: Tea.\n\nBo: Coffee.", read[1].content); assertEquals(Role.ASSISTANT, read[1].role)
        assertFalse("one that was gone on with is on the way itself", Voices.mayBeIn(tree.pathToRoot("a2").drop(1)))
    }

    @Test fun `a chat that ends with several voices opens with all of them`() {
        val tree = MessageTree(listOf(n("q", null, Role.USER), n("a", "q", Role.ASSISTANT, who = "Ada"), n("b", "q", Role.ASSISTANT, who = "Bo")))
        assertEquals("q", Voices.leafFor(tree, "b"))
        val one = MessageTree(listOf(n("q", null, Role.USER), n("a", "q", Role.ASSISTANT, who = "Ada")))
        assertEquals("one answer is a chat like any other", "a", Voices.leafFor(one, "a"))
        assertEquals("gone on with, so the end is the end", "z", Voices.leafFor(MessageTree(listOf(n("q", null, Role.USER), n("z", "q", Role.ASSISTANT))), "z"))
    }

    @Test fun `what a model thought isn't given to it again`() {
        assertEquals("Tea.", n("a", "q", Role.ASSISTANT, "<think>hm</think>Tea.").forModel().trim())
        assertEquals("(No words.)", n("a", "q", Role.ASSISTANT, "<think>never got further").forModel())
        assertEquals("<think>is a tag", n("q", null, Role.USER, "<think>is a tag").forModel())
    }
}
