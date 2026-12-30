package dev.fonebrew.domain.council

import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.domain.template.TemplateId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeveralModelsTest {
    private fun spec(id: String, runtime: Runtime, name: String = id) = ModelSpec(
        id = id, displayName = name, family = "f", contextWindow = 8192, tokenizerId = id, templateId = TemplateId.PLAIN, runtime = runtime,
        watched = runtime == Runtime.CLOUD,
    )

    private val qwen = spec("qwen", Runtime.LOCAL_GGUF)
    private val nano = spec("nano", Runtime.AICORE_NANO)
    private val echo = spec("echo", Runtime.ECHO_DEV)
    private val big = spec("big", Runtime.CLOUD, "☁ Big")
    private val other = spec("other", Runtime.CLOUD, "☁ Other")
    private val all = listOf(qwen, echo, nano, big, other)

    @Test fun `a cloud model nobody put there is never asked`() {
        assertEquals(listOf(qwen, nano), SeveralModels.asked(all, qwen, emptySet()))
        assertEquals(listOf(qwen, nano), SeveralModels.asked(all, null, emptySet()))
        assertEquals(listOf(qwen, nano), SeveralModels.asked(all, echo, setOf("gone")))
        assertTrue(SeveralModels.asked(listOf(big, other), null, emptySet()).isEmpty())
    }

    @Test fun `the chat's own cloud model and the ones the person added are`() {
        assertEquals(listOf(qwen, nano, big), SeveralModels.asked(all, big, emptySet()))
        assertEquals(listOf(qwen, nano, other), SeveralModels.asked(all, qwen, setOf("other")))
        assertEquals(listOf(qwen, nano, big, other), SeveralModels.asked(all, big, setOf("big", "other")))
    }

    @Test fun `every cloud model is named before anything is sent`() {
        val one = SeveralModels.cloudNames(listOf(qwen, big))
        val two = SeveralModels.cloudNames(listOf(qwen, big, other, big))
        assertEquals("Several models, on this phone", SeveralModels.header(true, emptyList()))
        assertEquals("Several models, Big in the cloud", SeveralModels.header(true, one))
        assertEquals("Several voices, Big and Other in the cloud", SeveralModels.header(false, two))
        assertEquals("Several models will answer, on this phone", SeveralModels.before(true, emptyList()))
        assertEquals("Several models will answer. What you write goes to Big and Other, in the cloud", SeveralModels.before(true, two))
        assertEquals("Several models will answer. What you write goes to A, B and C, in the cloud", SeveralModels.before(true, listOf("A", "B", "C")))
        assertEquals("The parts it needs go to Big, in the cloud", SeveralModels.ofDocument(one))
        assertNull(SeveralModels.ofDocument(emptyList()))
    }

    @Test fun `the setting for new chats says what it does with the cloud`() {
        assertNull(SeveralModels.forNewChats("SINGLE", listOf("Big")))
        assertNull(SeveralModels.forNewChats("PERSONAS", emptyList()))
        assertTrue(SeveralModels.forNewChats("MODELS", emptyList())!!.contains("only when it is the chat's own"))
        assertTrue(SeveralModels.forNewChats("MODELS", listOf("Big"))!!.endsWith("under Who answers. What you write goes to Big, in the cloud."))
        assertEquals("Each voice answers with the model it has. What you write goes to Big, in the cloud.", SeveralModels.forNewChats("PERSONAS", listOf("Big")))
    }
}
