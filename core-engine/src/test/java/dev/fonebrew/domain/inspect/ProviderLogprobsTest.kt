package dev.fonebrew.domain.inspect

import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.model.Runtime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln

/** The two documented response shapes, as the providers' own references describe them. */
class ProviderLogprobsTest {
    private val openAi = """{"choices":[{"index":0,"delta":{"content":"Hello there"},"logprobs":{"content":[
        {"token":"Hello","logprob":-0.105,"bytes":[72],"top_logprobs":[{"token":"Hello","logprob":-0.105,"bytes":null},{"token":"Hi","logprob":-2.302,"bytes":null}]},
        {"token":" there","logprob":-0.693,"bytes":null,"top_logprobs":[{"token":" there","logprob":-0.693,"bytes":null},{"token":"!","logprob":-0.693,"bytes":null}]}
        ],"refusal":null},"finish_reason":null}]}"""
    private val gemini = """{"candidates":[{"content":{"parts":[{"text":"Yes."}],"role":"model"},"avgLogprobs":-0.2,"logprobsResult":{
        "topCandidates":[{"candidates":[{"token":"Yes","tokenId":1,"logProbability":-0.2},{"token":"No","tokenId":2,"logProbability":-1.8}]},{"candidates":[{"token":".","tokenId":3,"logProbability":-0.01}]}],
        "chosenCandidates":[{"token":"Yes","tokenId":1,"logProbability":-0.2},{"token":".","tokenId":3,"logProbability":-0.01}]}}]}"""

    @Test fun `an OpenAI event becomes one scored token for each piece`() {
        val t = ProviderLogprobs.fromOpenAi(openAi, "Hello there")
        assertEquals(listOf("Hello", " there"), t.map { it.text })
        assertEquals(-0.105f, t[0].logprob!!, 1e-6f)
        assertTrue(t.all { it.estimated })
        assertTrue("an even choice between two is less sure", t[1].entropy!! > t[0].entropy!!)
        assertEquals(ln(2.0).toFloat(), t[1].entropy!!, 0.01f)
    }

    @Test fun `a Gemini event does the same`() {
        val t = ProviderLogprobs.fromGemini(gemini, "Yes.")
        assertEquals(listOf("Yes", "."), t.map { it.text })
        assertTrue(t[0].entropy!! > t[1].entropy!!)
    }

    @Test fun `pieces that don't add up stay as the text that arrived`() {
        val t = ProviderLogprobs.fromOpenAi(openAi, "Hello é").single()
        assertEquals("Hello é", t.text)
        assertTrue(t.estimated && t.entropy != null)
    }

    @Test fun `an event that says nothing gives plain text and no figures`() {
        for (data in listOf("""{"choices":[{"delta":{"content":"Hi"},"logprobs":null}]}""", """{"choices":[{"delta":{"content":"Hi"}}]}""")) {
            val t = ProviderLogprobs.fromOpenAi(data, "Hi").single()
            assertNull(t.logprob); assertNull(t.entropy); assertFalse(t.estimated)
        }
    }

    @Test fun `very unlikely is written as -9999 and doesn't break the estimate`() {
        val e = ProviderLogprobs.entropyFromTop(listOf(-0.0001, -9999.0))!!
        assertTrue(e >= 0f && e < 0.01f)
        assertNull(ProviderLogprobs.entropyFromTop(emptyList()))
    }

    @Test fun `the question is asked in each provider's own words`() {
        val o = ProviderLogprobs.askOpenAi(JSONObject())
        assertTrue(o.getBoolean("logprobs")); assertEquals(5, o.getInt("top_logprobs"))
        val g = ProviderLogprobs.askGemini(JSONObject())
        assertTrue(g.getBoolean("responseLogprobs")); assertEquals(5, g.getInt("logprobs"))
    }

    @Test fun `only a refusal of the question itself is worth asking again`() {
        assertTrue(ProviderLogprobs.refusesLogprobs(400, "Logprobs is not enabled for models/gemini-2.5-flash."))
        assertTrue(ProviderLogprobs.refusesLogprobs(422, "unknown field top_logprobs"))
        assertFalse(ProviderLogprobs.refusesLogprobs(400, "bad model"))
        assertFalse(ProviderLogprobs.refusesLogprobs(429, "logprobs"))
        assertFalse(ProviderLogprobs.refusesLogprobs(null, null))
    }

    @Test fun `the view says where its figures come from or why there are none`() {
        assertNull(ConfidenceWords.note(Availability.FULL, Runtime.LOCAL_GGUF, null, "Qwen"))
        assertTrue(ConfidenceWords.note(Availability.TOPK_ONLY, Runtime.CLOUD, ProviderKind.GEMINI, "Gem")!!.startsWith("Estimated"))
        assertTrue("Anthropic" in ConfidenceWords.note(Availability.UNAVAILABLE, Runtime.CLOUD, ProviderKind.ANTHROPIC, "C")!!)
        assertTrue("Gemini Nano" in ConfidenceWords.note(Availability.UNAVAILABLE, Runtime.AICORE_NANO, null, null)!!)
    }
}
