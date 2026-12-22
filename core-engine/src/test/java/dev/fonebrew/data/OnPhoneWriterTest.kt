package dev.fonebrew.data

import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.domain.template.TemplateId
import dev.fonebrew.inference.InferenceEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnPhoneWriterTest {
    private class Engine(val text: String, override var isLoaded: Boolean = true, val gate: CompletableDeferred<Unit>? = null) : InferenceEngine {
        override val tokenizerId = "t"; override val supportsLogprobs = false; override val supportsSamplingParams = false
        var asked = 0
        override suspend fun loadModel(modelPath: String, contextSize: Int) { isLoaded = true }
        override suspend fun unload() = Unit
        override suspend fun countTokens(text: String) = 0
        override fun generate(messages: List<MessageNode>, params: SamplingParams, sessionLoadPath: String?, sessionSavePath: String?): Flow<GeneratedToken> = flow {
            asked++; emit(GeneratedToken(text)); gate?.await()
        }
    }
    private fun spec(id: String, runtime: Runtime) = ModelSpec(id, "\u2601 $id".takeIf { runtime == Runtime.CLOUD } ?: id, "f", 100, "t", TemplateId.PLAIN, runtime, modelPath = "/m", watched = runtime == Runtime.CLOUD)
    private val here = spec("here", Runtime.LOCAL_GGUF); private val cloud = spec("cloud", Runtime.CLOUD); private val echo = spec("echo", Runtime.ECHO_DEV)
    private val busy = MutableStateFlow(false); private val counted = mutableListOf<String>()
    private fun writer(e: Engine, models: List<ModelSpec> = listOf(echo, cloud, here)) = OnPhoneWriter({ models }, { "cloud" }, { e }, busy) { s, _ -> counted += s.id }

    @Test fun `it writes with a model on this phone, whatever the chat is using`() = runBlocking {
        val w = writer(Engine("<think>hm</think>A name")).write("q", 10)!!
        assertEquals("A name", w.text); assertEquals("here", w.by); assertEquals(emptyList<String>(), counted)
    }

    @Test fun `with nothing on this phone it says so and never goes to the cloud by itself`() = runBlocking {
        val e = Engine("x")
        assertNull(writer(e, listOf(echo, cloud)).write("q", 10)); assertEquals(0, e.asked)
        assertEquals("cloud", writer(e, listOf(cloud)).write("q", 10, spec = cloud)!!.by); assertEquals(listOf("cloud"), counted)
    }

    @Test fun `quiet work never loads a model`() = runBlocking {
        val e = Engine("x", isLoaded = false)
        assertNull(writer(e).write("q", 10, load = false)); assertEquals("x", writer(e).write("q", 10)!!.text)
    }

    @Test fun `a chat that starts takes the model back`() = runBlocking {
        val w = CoroutineScope(Dispatchers.Unconfined).async { writer(Engine("half", gate = CompletableDeferred())).write("q", 10) }
        busy.value = true
        assertNull(w.await())
    }
}
