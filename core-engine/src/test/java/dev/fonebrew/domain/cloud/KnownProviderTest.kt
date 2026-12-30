package dev.fonebrew.domain.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownProviderTest {
    private fun saved(kind: ProviderKind, url: String) = CloudProvider("1", "x", kind, url, "m", 8192)

    @Test fun `a saved provider is recognised by its address, and anything else is someone's own`() {
        assertEquals(KnownProvider.GROQ, KnownProvider.of(saved(ProviderKind.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1/")))
        assertEquals(KnownProvider.ANTHROPIC, KnownProvider.of(saved(ProviderKind.ANTHROPIC, "https://api.anthropic.com")))
        assertEquals(KnownProvider.OTHER, KnownProvider.of(saved(ProviderKind.OPENAI_COMPATIBLE, "http://192.168.1.4:11434/v1")))
    }

    @Test fun `every named address is encrypted`() {
        assertTrue(KnownProvider.entries.filter { it != KnownProvider.OTHER }.all { it.baseUrl.startsWith("https://") && !it.baseUrl.endsWith("/") })
    }

    @Test fun `the key goes in a header and never in the address`() {
        for (k in ProviderKind.entries) {
            assertFalse(ModelList.url(k, k.defaultBaseUrl).contains("SECRET"))
            assertTrue(ModelList.headers(k, "SECRET").values.any { it.contains("SECRET") })
        }
    }

    @Test fun `lists are read in each provider's own shape`() {
        val open = ModelList.read(ProviderKind.OPENAI_COMPATIBLE, """{"data":[{"id":"b","context_length":128000},{"id":"a","name":"Alpha"},{"id":""},{"id":"b"}]}""")
        assertEquals(listOf("a", "b"), open.map { it.id })
        assertEquals("Alpha", open[0].name); assertNull(open[0].contextWindow); assertEquals(128000, open[1].contextWindow)
        val google = ModelList.read(
            ProviderKind.GEMINI,
            """{"models":[{"name":"models/chatty","displayName":"Chatty","inputTokenLimit":1000,"supportedGenerationMethods":["generateContent"]},
               {"name":"models/embed","supportedGenerationMethods":["embedContent"]}]}""",
        )
        assertEquals(listOf(OfferedModel("chatty", "Chatty", 1000)), google)
    }

    @Test fun `a provider that didn't say how much it reads isn't taken for a small one`() {
        assertEquals(200_000, KnownProvider.withWindow(saved(ProviderKind.ANTHROPIC, "https://api.anthropic.com")).contextWindow)
        assertEquals("a number somebody chose stays", 32_000, KnownProvider.withWindow(saved(ProviderKind.ANTHROPIC, "https://api.anthropic.com").copy(contextWindow = 32_000)).contextWindow)
        assertEquals(8192, KnownProvider.withWindow(saved(ProviderKind.OPENAI_COMPATIBLE, "http://192.168.1.4:11434/v1")).contextWindow)
        assertEquals(1000, ModelList.read(ProviderKind.ANTHROPIC, """{"data":[{"id":"a","display_name":"A","max_input_tokens":1000}]}""").single().contextWindow)
    }

    @Test fun `only OpenAI's own address is asked its own way`() {
        assertEquals(AskingStyle.OPENAI, AskingStyle.of("https://api.openai.com/v1"))
        assertEquals(AskingStyle.USUAL, AskingStyle.of("https://api.openai.com.example.org/v1"))
    }

    @Test fun `something that is not a list says so`() {
        assertThrows(IllegalStateException::class.java) { ModelList.read(ProviderKind.ANTHROPIC, """{"error":{}}""") }
    }
}
