// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui

import dev.fonebrew.data.Chooser
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.ui.chatharness.CLOUD_SPEC
import dev.fonebrew.ui.chatharness.ChatHarness
import dev.fonebrew.ui.chatharness.LOCAL_SPEC
import dev.fonebrew.ui.chatharness.MainDispatcherRule
import dev.fonebrew.ui.chatharness.observe
import dev.fonebrew.ui.chatharness.ofRole
import dev.fonebrew.ui.chatharness.settle
import dev.fonebrew.ui.chatharness.toks
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A model on this phone picks who answers, and nothing goes to the cloud before the person has said so. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelChoosingTest {
    @get:Rule val main = MainDispatcherRule()

    private val h = ChatHarness(specs = listOf(LOCAL_SPEC, CLOUD_SPEC))
    private val local get() = h.extraEngines.getValue(LOCAL_SPEC.id)

    private fun TestScope.open(says: String): ChatViewModel {
        local.script = toks(says); h.cloud.script = toks("from ", "afar")
        h.chooser.setOn(true)
        h.chooser.let(h.chooser.everyone().single { it.cloud }, true)
        return h.newViewModel().also { observe(it); settle(); it.switchModel(Chooser.MODEL_ID); settle() }
    }

    @Test fun `it asks before the cloud gets a word, and says afterwards who chose`() = runTest(main.dispatcher) {
        val vm = open("2")
        assertTrue(vm.uiState.value.choosing)
        vm.send("prove it"); settle()
        assertEquals(0, h.cloud.generateCalls)
        assertNotNull(vm.cloudSuggestion.value)
        assertTrue(h.nodes().isEmpty())
        vm.acceptCloud(); settle()
        assertNull(vm.cloudSuggestion.value)
        assertEquals(1, h.cloud.generateCalls)
        val answer = h.nodes().ofRole(Role.ASSISTANT).single()
        assertEquals("from afar", answer.content)
        assertEquals(CLOUD_SPEC.id, answer.modelId)
        assertTrue(answer.metadata[Conversations.CHOSEN_KEY].orEmpty().contains("on this phone chose"))
        assertTrue(vm.uiState.value.choosing)
    }

    @Test fun `words that wait for the choice are a draft until they are in the chat`() = runTest(main.dispatcher) {
        val vm = open("2")
        fun kept() = dev.fonebrew.data.PickUpStore(h.context).draft(dev.fonebrew.data.PickUpStore.NEW)
        val box = vm.draftKey.value
        vm.keepDraft(box, "prove it"); vm.send("prove it"); vm.keepDraft(box, "")
        assertEquals("the app may be closed while it is chosen", "prove it", kept()); assertTrue(h.choosing)
        assertEquals("the box itself is empty", "", vm.draft())
        settle()
        assertNotNull(vm.cloudSuggestion.value); assertEquals("prove it", kept()); assertFalse(h.choosing)
        vm.keepDraft(box, "and then"); assertEquals("prove it\n\nand then", kept())
        vm.acceptCloud(); settle()
        assertEquals("only what was typed since stays", "and then", vm.draft())
        vm.send("one more"); settle(); assertNotNull(vm.cloudSuggestion.value)
        vm.newChat(); settle()
        assertNull("the question was about the other chat", vm.cloudSuggestion.value)
    }

    @Test fun `what is thought and not sent again makes no chat too long`() = runTest(main.dispatcher) {
        h.chooser.setAskFirst(false)
        val vm = open("2")
        h.cloud.script = toks("<think>" + "hm ".repeat(20_000) + "</think>", "ok")
        vm.send("prove it"); settle()
        vm.send("and again"); settle()
        assertEquals(null, vm.uiState.value.error)
        assertEquals(2, h.cloud.generateCalls)
    }

    @Test fun `after a photo this phone can still be asked`() = runTest(main.dispatcher) {
        val sees = CLOUD_SPEC.copy(id = "cloud:sees", supportsVision = true)
        val h = ChatHarness(specs = listOf(LOCAL_SPEC, sees))
        val here = h.extraEngines.getValue(LOCAL_SPEC.id).also { it.script = toks("2") }
        val there = h.extraEngines.getValue(sees.id).also { it.script = toks("a cat") }
        h.chooser.setOn(true); h.chooser.let(h.chooser.everyone().single { it.cloud }, true)
        val vm = h.newViewModel().also { observe(it); settle(); it.switchModel(Chooser.MODEL_ID); settle() }
        vm.addPendingAttachmentFromBytes(byteArrayOf(1, 2, 3)); settle()
        vm.send("what is this?"); settle(); vm.acceptCloud(); settle()
        assertEquals(1, there.generateCalls)
        vm.send("make that shorter"); settle()
        assertNotNull(vm.cloudSuggestion.value!!.here)
        vm.stayHere(); settle()
        assertEquals(LOCAL_SPEC.id, h.nodes().ofRole(Role.ASSISTANT).last().modelId)
        // With nothing to ask first, an earlier photo is no reason to leave this phone.
        h.chooser.setAskFirst(false); here.script = toks("1")
        vm.send("and shorter"); settle()
        assertEquals(1, there.generateCalls)
    }

    @Test fun `it can stay here, or go back to the box unsent`() = runTest(main.dispatcher) {
        val vm = open("2")
        vm.send("prove it"); settle()
        vm.dropSuggestion(); settle()
        assertEquals("prove it", vm.givenBack.value)
        assertTrue(h.nodes().isEmpty())
        vm.send("prove it"); settle()
        vm.stayHere(); settle()
        assertEquals(0, h.cloud.generateCalls)
        assertEquals(LOCAL_SPEC.id, h.nodes().ofRole(Role.ASSISTANT).single().modelId)
        assertTrue(h.nodes().ofRole(Role.ASSISTANT).single().metadata[Conversations.CHOSEN_KEY].orEmpty().contains("kept this on the phone"))
    }

    @Test fun `with no need to ask it goes straight on, except for a password`() = runTest(main.dispatcher) {
        h.chooser.setAskFirst(false)
        val vm = open("2")
        vm.send("prove it"); settle()
        assertEquals(1, h.cloud.generateCalls)
        vm.send("my password is hunter2222"); settle()
        assertEquals(1, h.cloud.generateCalls)
        assertEquals(LOCAL_SPEC.id, h.nodes().last().modelId)
    }

    @Test fun `trying again chooses again`() = runTest(main.dispatcher) {
        val vm = open("1")
        vm.send("hello"); settle()
        val first = h.nodes().ofRole(Role.ASSISTANT).single()
        assertEquals(LOCAL_SPEC.id, first.modelId)
        local.script = toks("2")
        vm.tryAgain(first.id); settle()
        assertNotNull(vm.cloudSuggestion.value)
        vm.acceptCloud(); settle()
        assertEquals(listOf(LOCAL_SPEC.id, CLOUD_SPEC.id), h.nodes().ofRole(Role.ASSISTANT).map { it.modelId })
    }

    @Test fun `turned off, or with one model left, the chat's stand-in answers as any model does`() = runTest(main.dispatcher) {
        val vm = open("2")
        h.chooser.let(h.chooser.everyone().single { it.cloud }, false)
        settle()
        assertFalse(vm.uiState.value.choosing)
        vm.send("hello"); settle()
        assertEquals(LOCAL_SPEC.id, h.nodes().ofRole(Role.ASSISTANT).single().modelId)
        assertNull(h.nodes().ofRole(Role.ASSISTANT).single().metadata[Conversations.CHOSEN_KEY])
    }

    @Test fun `with no model left on this phone nothing steps in from the cloud`() = runTest(main.dispatcher) {
        val vm = open("2")
        h.chooser.let(h.chooser.everyone().single { it.modelId == LOCAL_SPEC.id }, false); settle()
        for (off in listOf(false, true)) {
            if (off) { h.chooser.setOn(false); settle() }
            vm.send("hello"); settle()
            assertEquals(0, h.cloud.generateCalls)
            assertTrue(vm.uiState.value.error.orEmpty().contains("no model on this phone"))
        }
        assertTrue(h.nodes().isEmpty())
    }

    @Test fun `letting the phone choose is still picked the next time the app opens`() = runTest(main.dispatcher) {
        open("2")
        val again = h.newViewModel(); observe(again); settle()
        assertTrue(again.uiState.value.choosing)
        assertNull(again.uiState.value.cloudOffer)
    }

    @Test fun `a password said earlier stays here with everything after it`() = runTest(main.dispatcher) {
        h.chooser.setAskFirst(false)
        val vm = open("2")
        vm.send("my password is hunter2222"); settle()
        vm.send("explain that in depth"); settle()
        assertEquals(0, h.cloud.generateCalls)
        assertEquals(LOCAL_SPEC.id, h.nodes().last().modelId)
    }
}
