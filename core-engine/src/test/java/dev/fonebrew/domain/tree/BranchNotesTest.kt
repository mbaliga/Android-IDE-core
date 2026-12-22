package dev.fonebrew.domain.tree

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BranchNotesTest {
    private fun n(id: String, parent: String?, role: Role, text: String, at: Long, model: String? = null) = MessageNode(id, parent, role, text, modelId = model, createdAt = at)
    private val tree = MessageTree(
        listOf(
            n("q", null, Role.USER, "Which day?", 1), n("a", "q", Role.ASSISTANT, "Sunday. It is quieter then. Go early.", 2, "m1"),
            n("b", "q", Role.ASSISTANT, "Saturday is fine", 3, "m2"), n("b2", "b", Role.USER, "Why?", 4), n("b3", "b2", Role.ASSISTANT, "**Fewer** buses.", 5, "m2"),
        ),
    )

    @Test fun `every version says when, by what and how long`() {
        val v = SiblingCompares.build(tree, "q", "b").alternatives
        assertEquals(listOf(2L, 3L), v.map { it.writtenAt }); assertEquals(listOf("m1", "m2"), v.map { it.modelId }); assertEquals(listOf(7, 3), v.map { it.words })
        assertEquals("the whole of it, not the start", "Sunday. It is quieter then. Go early.", v[0].text)
        assertFalse(v[0].fromPerson)
    }

    @Test fun `a branch is read from where it parted`() {
        assertEquals(listOf("b", "b2", "b3"), BranchNotes.segment(tree, "b", "b3").map { it.id })
        val ask = BranchNotes.question("Which day?", BranchNotes.segment(tree, "b", "b3"))
        assertTrue("Which day?" in ask && "Fewer" in ask && "Sunday" !in ask)
    }

    @Test fun `with no model it is the branch's own words`() {
        assertEquals(BranchNote("Sunday. It is quieter then.", "a", null), BranchNotes.lastWords(BranchNotes.segment(tree, "a", "a"), "a"))
        assertEquals("Fewer buses.", BranchNotes.lastWords(BranchNotes.segment(tree, "b", "b3"), "b3")!!.text)
        assertNull(BranchNotes.lastWords(listOf(n("x", null, Role.USER, "hi", 1)), "x"))
    }
}
