package dev.fonebrew.ui

import dev.fonebrew.data.docs.DocumentLookup
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.docs.DocKind
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.docs.DocSection
import dev.fonebrew.domain.docs.ReadDocument
import dev.fonebrew.ui.chatharness.ChatHarness
import dev.fonebrew.ui.chatharness.ECHO_A
import dev.fonebrew.ui.chatharness.ECHO_B
import dev.fonebrew.ui.chatharness.MainDispatcherRule
import dev.fonebrew.ui.chatharness.observe
import dev.fonebrew.ui.chatharness.settle
import dev.fonebrew.ui.chatharness.toks
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A chat that answers from a document: what the model sees, what the record keeps. */
class ChatViewModelDocumentsTest {
    @get:Rule val main = MainDispatcherRule()

    private val plan = ReadDocument("Plan", DocKind.PDF, listOf(DocSection("Page 1", "Scaffolds are inspected every seven days.")))
    private val ref = DocRef("plan", "Plan")

    private fun harness() = ChatHarness(specs = listOf(ECHO_A, ECHO_B)).apply {
        documents = DocumentLookup { id -> if (id == "plan") DocSearch(id, plan) else null }
        echoA.script = toks("Every week.")
    }

    @Test fun `the model reads the passage and the message stays as written`() = runTest(main.dispatcher) {
        val h = harness(); val vm = h.newViewModel(); observe(vm); settle()
        vm.addDocument(ref); settle()
        vm.send("How often?"); settle()

        val prompt = h.echoA.prompts.last().last().content
        assertTrue(prompt.contains("[Page 1]\nScaffolds are inspected every seven days."))
        assertTrue(prompt.endsWith("How often?"))
        val steps = vm.uiState.value.steps.map { it.node }
        assertEquals("How often?", steps.first { it.role == Role.USER }.content)
        assertEquals(listOf("Page 1"), DocMetadata.decodePlaces(steps.last().metadata[DocMetadata.PLACES_KEY]).map { it.label })
    }

    @Test fun `the document stays with the chat until it is taken off, and a new chat starts without it`() = runTest(main.dispatcher) {
        val h = harness(); val vm = h.newViewModel(); observe(vm); settle()
        vm.addDocument(ref); settle()
        vm.send("One"); settle()
        assertEquals(listOf(ref), vm.uiState.value.documents)

        vm.removeDocument("plan"); settle()
        vm.send("Two"); settle()
        assertFalse(h.echoA.prompts.last().last().content.contains("Page 1"))
        assertTrue(vm.uiState.value.documents.isEmpty())

        vm.addDocument(ref); settle()
        vm.newChat(); settle()
        assertTrue(vm.uiState.value.documents.isEmpty())
    }

    @Test fun `a spoken message asks for a short answer without changing what was said`() = runTest(main.dispatcher) {
        val h = harness(); val vm = h.newViewModel(); observe(vm); settle()
        vm.switchModel(ECHO_A.id); settle()
        assertTrue(vm.sendSpoken("What is next?")); settle()
        assertTrue(h.echoA.prompts.last().last().content.startsWith("What is next?\n\n(Said out loud"))
        assertEquals("What is next?", vm.uiState.value.steps.first().node.content)
        vm.send("And typed?"); settle()
        assertEquals("And typed?", h.echoA.prompts.last().last().content)
        assertFalse(vm.sendSpoken("  "))
    }

    @Test fun `a document that is gone is named, not skipped in silence`() = runTest(main.dispatcher) {
        val h = harness(); val vm = h.newViewModel(); observe(vm); settle()
        vm.askAbout(DocRef("gone", "Old notes")); settle()
        vm.send("What did it say?"); settle()

        val reply = vm.uiState.value.steps.last().node
        assertEquals(listOf("Old notes"), DocMetadata.decodeRefs(reply.metadata[DocMetadata.MISSING_KEY]).map { it.title })
        assertEquals("What did it say?", h.echoA.prompts.last().last().content)
    }

    @Test fun `a document picked and not sent waits in its own chat, as the words do`() = runTest(main.dispatcher) {
        val h = harness(); val vm = h.newViewModel(); observe(vm); settle()
        vm.send("Hello"); settle()
        val first = h.nodes().first().id
        vm.addDocument(ref); settle()
        vm.newChat(); settle()
        assertTrue(vm.uiState.value.documents.isEmpty())
        vm.openConversation(first); settle()
        assertEquals(listOf(ref), vm.uiState.value.documents)
        assertEquals("also when the app was closed in between", listOf(ref), h.newViewModel().also { observe(it); settle() }.uiState.value.documents)
    }

    @Test fun `a question put differently has its documents again`() = runTest(main.dispatcher) {
        val h = harness(); val vm = h.newViewModel(); observe(vm); settle()
        vm.addDocument(ref); settle()
        vm.send("How often?"); settle()
        val question = h.nodes().first()

        vm.askDifferently(question.id); settle()

        assertEquals("How often?", vm.givenBack.value)
        assertEquals(listOf(ref), vm.uiState.value.documents)
    }
}
