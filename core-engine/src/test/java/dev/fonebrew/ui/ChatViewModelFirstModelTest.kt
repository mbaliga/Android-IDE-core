package dev.fonebrew.ui

import dev.fonebrew.ui.chatharness.CLOUD_SPEC
import dev.fonebrew.ui.chatharness.ChatHarness
import dev.fonebrew.ui.chatharness.ECHO_A
import dev.fonebrew.ui.chatharness.ECHO_B
import dev.fonebrew.ui.chatharness.MainDispatcherRule
import dev.fonebrew.ui.chatharness.observe
import dev.fonebrew.ui.chatharness.settle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The first chat: a stand-in never passes for a model, and a real one takes over when it lands. */
class ChatViewModelFirstModelTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun `with only the test build's stand-in, the chat offers a model and sending waits`() = runTest(main.dispatcher) {
        val vm = ChatHarness(specs = listOf(ECHO_A, ECHO_B)).newViewModel(); observe(vm); settle()

        val s = vm.uiState.value
        assertTrue(s.standInActive)
        assertTrue(s.offersModel)
        assertTrue(s.sendWaitsForModel)
    }

    @Test fun `picking the stand-in by name lets it answer`() = runTest(main.dispatcher) {
        val vm = ChatHarness(specs = listOf(ECHO_A, ECHO_B)).newViewModel(); observe(vm); settle()

        vm.switchModel(ECHO_B.id); settle()

        assertFalse(vm.uiState.value.sendWaitsForModel)
    }

    @Test fun `with only a cloud model there is, it is offered and not taken`() = runTest(main.dispatcher) {
        val h = ChatHarness(specs = listOf(ECHO_A, CLOUD_SPEC))
        val vm = h.newViewModel(); observe(vm); settle()
        assertEquals(CLOUD_SPEC.id, vm.uiState.value.cloudOffer?.modelId)
        assertFalse(vm.uiState.value.activeModelId == CLOUD_SPEC.id)

        vm.switchModel(vm.uiState.value.cloudOffer!!.modelId); settle()
        assertEquals(CLOUD_SPEC.id, vm.uiState.value.activeModelId)
        assertNull(vm.uiState.value.cloudOffer)
    }

    @Test fun `a downloaded model replaces the stand-in by itself`() = runTest(main.dispatcher) {
        val h = ChatHarness(specs = listOf(ECHO_A, ECHO_B))
        val vm = h.newViewModel(); observe(vm); settle()

        h.installLocalModel("qwen3-4b.gguf"); settle()

        val s = vm.uiState.value
        assertFalse(s.standInActive)
        assertFalse(s.offersModel)
        assertTrue(s.activeModelId.orEmpty().contains("qwen3-4b"))
    }
}
