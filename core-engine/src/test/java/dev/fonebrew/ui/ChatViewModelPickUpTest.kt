package dev.fonebrew.ui

import dev.fonebrew.data.PickUpStore
import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.cost.ChatLimit
import dev.fonebrew.domain.ledger.LedgerCapture
import dev.fonebrew.domain.ledger.Status
import dev.fonebrew.domain.ledger.Tier
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.ui.chatharness.CLOUD_SPEC
import dev.fonebrew.ui.chatharness.ChatHarness
import dev.fonebrew.ui.chatharness.ECHO_A
import dev.fonebrew.ui.chatharness.MainDispatcherRule
import dev.fonebrew.ui.chatharness.observe
import dev.fonebrew.ui.chatharness.ofRole
import dev.fonebrew.ui.chatharness.pathContents
import dev.fonebrew.ui.chatharness.settle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Android closes the app whenever it likes; a second view-model over the same stores is what comes back. */
class ChatViewModelPickUpTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun `an answer cut off with the app is kept, marked, and can go on`() = runTest(main.dispatcher) {
        val h = ChatHarness(); val vm = h.newViewModel(); observe(vm); vm.switchModel(ECHO_A.id)
        h.echoA.script = listOf(GeneratedToken("Two "), GeneratedToken("days")); h.echoA.pauseAfter = 1
        vm.send("How long?"); settle()
        val asked = h.nodes().single()
        // What the store holds when the process goes: the last few words put aside.
        PickUpStore(h.context).unfinished = PickUpStore.Unfinished("half", asked.id, ECHO_A.id, "Two days is", 5L)

        val back = h.newViewModel(); observe(back); settle()
        assertEquals(listOf("How long?", "Two days is"), back.uiState.value.pathContents)
        val half = h.nodes().ofRole(Role.ASSISTANT).single()
        assertEquals("true", half.metadata["stopped"]); assertEquals("true", half.metadata[Conversations.INTERRUPTED_KEY])
        assertNull(PickUpStore(h.context).unfinished)
        h.echoA.pauseAfter = null; h.echoA.script = listOf(GeneratedToken("enough."))
        back.switchModel(ECHO_A.id); back.goOn(); settle()
        assertEquals("enough.", back.uiState.value.pathContents.last())
        assertEquals("the half stays as it was", "Two days is", h.nodes().first { it.id == "half" }.content)
    }

    @Test fun `a question nobody got to is offered again, and a finished answer leaves nothing behind`() = runTest(main.dispatcher) {
        val h = ChatHarness(); val vm = h.newViewModel(); observe(vm); vm.switchModel(ECHO_A.id)
        h.echoA.script = listOf(GeneratedToken("Hi")); h.echoA.pauseAfter = 0
        vm.send("Hello"); settle()
        val u = PickUpStore(h.context).unfinished!!
        assertEquals("", u.text)
        val back = h.newViewModel(); observe(back); settle()
        assertEquals(u.parentId, back.unanswered.value)
        h.echoA.pauseAfter = null; back.switchModel(ECHO_A.id); back.answerNow(); settle()
        assertNull(back.unanswered.value); assertEquals("Hi", back.uiState.value.pathContents.last())
        assertNull(PickUpStore(h.context).unfinished)
    }

    @Test fun `an answer a full phone can't keep waits, and comes back without being asked for twice`() = runTest(main.dispatcher) {
        val h = ChatHarness(); val vm = h.newViewModel(); observe(vm); vm.switchModel(ECHO_A.id)
        h.echoA.script = listOf(GeneratedToken("Forty "), GeneratedToken("two"))
        h.nodeDao.fullForAnswers = true
        vm.send("How many?"); settle()
        assertTrue(vm.uiState.value.error!!.contains("no room to keep it"))
        assertEquals("Forty two", PickUpStore(h.context).unfinished!!.text)

        // Still full: nothing is asked again, and nothing is lost.
        vm.regenerate(); settle()
        assertEquals(1, h.echoA.generateCalls)
        assertEquals("Forty two", PickUpStore(h.context).unfinished!!.text)

        h.nodeDao.fullForAnswers = false
        vm.regenerate(); settle()
        assertEquals(1, h.echoA.generateCalls)
        assertEquals(listOf("How many?", "Forty two"), vm.uiState.value.pathContents)
        assertNull(PickUpStore(h.context).unfinished)
    }

    @Test fun `half-typed words stay with their own chat`() = runTest(main.dispatcher) {
        val h = ChatHarness(); val vm = h.newViewModel(); observe(vm); settle()
        assertEquals(PickUpStore.NEW, vm.draftKey.value)
        vm.keepDraft(vm.draftKey.value, "a new idea")
        assertEquals("a new idea", h.newViewModel().also { observe(it); settle() }.draft())

        h.echoA.script = listOf(GeneratedToken("ok")); vm.switchModel(ECHO_A.id)
        vm.send("a new idea"); vm.keepDraft(PickUpStore.NEW, "and then"); settle()
        val root = h.nodes().first().id
        assertEquals(root, vm.draftKey.value); assertEquals("typed while the first answer came", "and then", vm.draft())
        vm.newChat(); settle()
        assertEquals("", vm.draft())
    }

    @Test fun `a chat at its limit sends nothing to the cloud and says so, and this phone still answers`() = runTest(main.dispatcher) {
        val h = ChatHarness(); val vm = h.newViewModel(); observe(vm); vm.switchModel(ECHO_A.id)
        h.echoA.script = listOf(GeneratedToken("ok")); vm.send("one"); settle()
        val root = h.nodes().first().id
        dev.fonebrew.data.LedgerStore(h.ledgerDao).append(
            LedgerCapture.singleTurn(1, root, "x", null, "m", "p", Tier.CLOUD, 900, 100, 7, 1, Status.COMPLETE, false),
        )
        vm.setChatLimit(ChatLimit(tokens = 1000), everyChat = false); settle()
        vm.switchModel(CLOUD_SPEC.id); vm.send("two"); settle()
        assertEquals(0, h.cloud.generateCalls)
        assertEquals("nothing half-sent is left in the chat", 2, h.nodes().size)
        assertTrue(vm.uiState.value.error!!.contains("allowed"))
        vm.switchModel(ECHO_A.id); vm.send("two"); settle()
        assertEquals(4, h.nodes().size)
    }

    @Test fun `an answer that broke off counts against the chat's limit too`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        val vm = h.newViewModel().also { observe(it); settle(); it.switchModel(CLOUD_SPEC.id); settle() }
        h.cloud.script = listOf(GeneratedToken("half an answer")); h.cloud.failAfterScript = IllegalStateException("the line dropped")
        vm.send("tell me everything"); settle()
        val row = dev.fonebrew.data.LedgerStore(h.ledgerDao).entries().first().single()
        assertEquals(Status.ERROR, row.status)
        assertTrue(row.estimated && row.outputTokens > 0)
        vm.setChatLimit(ChatLimit(tokens = 1), everyChat = false); settle()
        h.cloud.failAfterScript = null
        vm.send("again"); settle()
        assertEquals(1, h.cloud.generateCalls)
    }

    @Test fun `the box belongs to the open chat before anything shared is put in it`() = runTest(main.dispatcher) {
        val h = ChatHarness(); val vm = h.newViewModel(); observe(vm); vm.switchModel(ECHO_A.id)
        h.echoA.script = listOf(GeneratedToken("Hi")); vm.send("Hello"); settle()
        val root = h.nodes().first().id
        val back = h.newViewModel(); observe(back)
        assertEquals("not yet", false, back.settled.value)
        settle()
        assertTrue(back.settled.value); assertEquals(root, back.draftKey.value)
        val fresh = ChatHarness().newViewModel(); settle()
        assertTrue("also with no chat open", fresh.settled.value)
    }
}
