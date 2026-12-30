package dev.fonebrew.data.organise

import dev.fonebrew.data.OnPhoneWriter
import dev.fonebrew.data.SessionStore
import dev.fonebrew.domain.Role
import dev.fonebrew.ui.chatharness.ChatHarness
import dev.fonebrew.ui.chatharness.seedNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganiserTest {
    private val h = ChatHarness(); private val session = SessionStore(h.context); private val store = OrganiseStore(h.context)
    private var now = 1_000L
    private val organiser = Organiser(
        CoroutineScope(Dispatchers.Unconfined), h.repository, session, store,
        OnPhoneWriter({ emptyList() }, { null }, { null }, flowOf(false)) { _, _ -> }, clock = { now },
    )

    private fun seed() = runBlocking {
        h.seed(
            seedNode("a", null, Role.USER, "Can you plan a weekend in Hampi? A quiet weekend.", 10), seedNode("a2", "a", Role.ASSISTANT, "Yes", 11),
            seedNode("b", null, Role.USER, "Fix the bread recipe. The bread is dry.", 20),
        )
    }

    @Test fun `suggestions change nothing until they are kept, and one tap takes them back`() {
        seed(); session.setConversationTitle("b", "Mum's bread")
        organiser.tidyUp()
        val waiting = store.state.value.waiting
        assertEquals("Plan a weekend in Hampi", waiting.getValue("a").title); assertNull("a person's name stays", waiting.getValue("b").title)
        assertTrue(session.conversationTitles.value.keys == setOf("b"))

        organiser.keep(waiting.values.toList())
        assertEquals("Plan a weekend in Hampi", session.conversationTitles.value["a"]); assertEquals(listOf("weekend"), store.state.value.tags["a"])
        assertEquals("Mum's bread", session.conversationTitles.value["b"]); assertTrue(store.state.value.waiting.isEmpty())

        organiser.undo()
        assertNull(session.conversationTitles.value["a"]); assertNull(store.state.value.tags["a"])
        assertEquals(2, store.state.value.waiting.size)
    }

    @Test fun `a name typed after keeping survives the undo`() {
        seed(); organiser.tidyUp(); organiser.keep(store.state.value.waiting.values.toList())
        session.setConversationTitle("a", "Hampi, just us"); organiser.undo()
        assertEquals("Hampi, just us", session.conversationTitles.value["a"])
    }

    @Test fun `what was turned down isn't suggested again until the chat moves on`() {
        seed(); organiser.tidyUp(); organiser.refuse(store.state.value.waiting.getValue("a"))
        organiser.tidyUp(); assertNull(store.state.value.waiting["a"])
        runBlocking { h.seed(seedNode("a3", "a2", Role.USER, "And the weekend after?", 2_000)) }
        organiser.tidyUp(); assertEquals("Plan a weekend in Hampi", store.state.value.waiting.getValue("a").title)
    }

    @Test fun `a chat nobody read isn't called tidy, so a model can read it later`() {
        runBlocking { h.seed(seedNode("c", null, Role.USER, "ok", 30)) }
        organiser.tidyUp()
        assertTrue(store.state.value.waiting.isEmpty()); assertNull(store.state.value.settled["c"])
    }

    @Test fun `it is all still there after a restart`() {
        seed(); organiser.tidyUp(); store.setOn(false)
        assertEquals(store.state.value, OrganiseStore(h.context).state.value)
    }

    @Test fun `while the phone charges it reads what is left, unless it is off or a chat is using the model`() {
        seed()
        store.setOn(false); runBlocking { organiser.whileItCharges() }; assertTrue(store.state.value.waiting.isEmpty())
        store.setOn(true); runBlocking { organiser.whileItCharges { true } }; assertTrue(store.state.value.waiting.isEmpty())
        runBlocking { organiser.whileItCharges() }; assertEquals(setOf("a", "b"), store.state.value.waiting.keys)
    }
}
