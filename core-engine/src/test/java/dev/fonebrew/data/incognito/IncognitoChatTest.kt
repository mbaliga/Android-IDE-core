package dev.fonebrew.data.incognito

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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncognitoChatTest {
    private class Engine(val pieces: List<String>, val gate: CompletableDeferred<Unit>? = null, val fail: String? = null) : InferenceEngine {
        override val tokenizerId = "t"; override val supportsLogprobs = false; override val supportsSamplingParams = false; override val isLoaded = true
        var unloaded = 0; val saved = mutableListOf<String?>(); val seen = mutableListOf<List<String>>()
        override suspend fun loadModel(modelPath: String, contextSize: Int) = Unit
        override suspend fun unload() { unloaded++ }
        override suspend fun countTokens(text: String) = text.length
        override fun generate(messages: List<MessageNode>, params: SamplingParams, sessionLoadPath: String?, sessionSavePath: String?): Flow<GeneratedToken> = flow {
            saved += sessionLoadPath; saved += sessionSavePath; seen += messages.map { it.content }
            pieces.forEach { emit(GeneratedToken(it)) }
            gate?.await()
            fail?.let { error(it) }
        }
    }

    private fun spec(id: String, runtime: Runtime) = ModelSpec(id, id, "f", 100, "t", TemplateId.PLAIN, runtime, modelPath = "/m", watched = runtime == Runtime.CLOUD)
    private val counted = mutableListOf<String>(); private val awake = mutableListOf<Boolean>()
    private fun chat(engine: Engine, busy: String? = null) = IncognitoChat(
        CoroutineScope(Dispatchers.Unconfined), { spec(it, if (it == "cloud") Runtime.CLOUD else Runtime.LOCAL_GGUF) }, { engine }, { busy }, { awake += it }, { s, _ -> counted += s.id },
    )

    @Test fun `a question is answered, and nothing gives the engine a file to write`() {
        val e = Engine(listOf("Hel", "lo"))
        val c = chat(e).apply { open("here"); draft(" hi "); send() }
        assertEquals(listOf(IncognitoChat.Turn(true, "hi"), IncognitoChat.Turn(false, "Hello", model = "here")), c.state.value!!.turns)
        assertTrue(e.saved.all { it == null }); assertEquals("", c.state.value!!.draft)
        c.draft("more"); c.send()
        assertEquals(listOf("hi", "Hello", "more"), e.seen.last())
        assertEquals(listOf(true, false, true, false), awake)
    }

    @Test fun `closing drops everything, stops the answer and puts the model away`() {
        val e = Engine(listOf("Half"), gate = CompletableDeferred())
        val c = chat(e).apply { open("here"); draft("secret"); send() }
        assertEquals("Half", c.state.value!!.writing)
        c.close()
        assertNull(c.state.value); assertEquals(1, e.unloaded); assertEquals(false, awake.last())
        c.open("here"); assertTrue(c.state.value!!.turns.isEmpty())
    }

    @Test fun `stopping keeps the half that was written, and says so`() {
        val c = chat(Engine(listOf("Half"), gate = CompletableDeferred())).apply { open("here"); draft("q"); send(); stop() }
        assertEquals(IncognitoChat.Turn(false, "Half", stopped = true, model = "here"), c.state.value!!.turns.last()); assertNull(c.state.value!!.writing)
    }

    @Test fun `a failure is said and can be tried again`() {
        val c = chat(Engine(emptyList(), fail = "There is no room for that here.")).apply { open("cloud"); draft("q"); send() }
        assertEquals("There is no room for that here.", c.state.value!!.problem); assertEquals(1, c.state.value!!.turns.size)
        c.again(); assertEquals(1, c.state.value!!.turns.size)
        assertEquals("cloud use is counted each time, failures included", listOf("cloud", "cloud"), counted)
    }

    @Test fun `a failure only a program would understand is put in plain words`() {
        val c = chat(Engine(emptyList(), fail = "llama_decode returned -3")).apply { open("cloud"); draft("q"); send() }
        assertEquals("It couldn't answer. Try again.", c.state.value!!.problem)
    }

    @Test fun `it waits its turn for the model on this phone`() {
        val c = chat(Engine(listOf("x")), busy = "Another chat is being answered.").apply { open("here"); draft("q"); send() }
        assertEquals("Another chat is being answered.", c.state.value!!.problem); assertNull(c.state.value!!.writing)
    }

    /** Kept out by never being handed over: if this file ever learns the name of a store, that has to be argued for. */
    @Test fun `it knows of no place to write to`() {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "core-engine/src/main").exists() || java.io.File(it, "src/main/java/dev/fonebrew").exists() }
        val main = java.io.File(root, "core-engine/src/main").takeIf { it.exists() } ?: java.io.File(root, "src/main")
        val code = java.io.File(main, "java/dev/fonebrew/data/incognito/IncognitoChat.kt").readText()
        for (word in listOf("Repository", "Store", "SharedPreferences", "java.io", "Dao", "Log.", "rememberSaveable")) assertTrue(word, word !in code)
        assertTrue("rememberSaveable" !in java.io.File(main, "java/dev/fonebrew/ui/chat/IncognitoScreen.kt").readText())
    }
}
