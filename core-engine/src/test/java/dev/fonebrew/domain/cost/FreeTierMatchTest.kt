package dev.fonebrew.domain.cost

import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.ProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FreeTierMatchTest {

    private val catalog = FreeTierCatalog(
        "2026-06-21",
        listOf(
            tier("groq", "gemini" to false), tier("google_gemini"), tier("anthropic"), tier("deepseek"), tier("openrouter"), tier("mistral"),
        ),
    )

    private fun tier(id: String, x: Pair<String, Boolean>? = null) =
        FreeTierProvider(id, id, null, FreeTierKind.ONGOING_FREE, "", sourceUrl = "")

    private fun provider(name: String, base: String, kind: ProviderKind = ProviderKind.OPENAI_COMPATIBLE) =
        CloudProvider(id = "p", displayName = name, kind = kind, baseUrl = base, model = "m", contextWindow = 8192)

    @Test fun `matches by host keyword`() {
        assertEquals("groq", FreeTierMatch.match(provider("My Groq", "https://api.groq.com/openai/v1"), catalog)?.id)
        assertEquals("deepseek", FreeTierMatch.match(provider("DS", "https://api.deepseek.com"), catalog)?.id)
    }

    @Test fun `the server alone decides, not the name, the model or the way it is asked`() {
        assertEquals("google_gemini", FreeTierMatch.match(provider("g", "https://generativelanguage.googleapis.com", ProviderKind.GEMINI), catalog)?.id)
        assertEquals("anthropic", FreeTierMatch.match(provider("c", "", ProviderKind.ANTHROPIC), catalog)?.id)
        assertNull("somebody else's server that speaks as Google does", FreeTierMatch.match(provider("g", "https://paid.example", ProviderKind.GEMINI), catalog))
        assertEquals("openrouter", FreeTierMatch.match(provider("r", "https://openrouter.ai/api/v1").copy(model = "deepseek/deepseek-r1:free"), catalog)?.id)
        for (sold in listOf(provider("Groq, resold", "https://paid.example/v1"), provider("x", "https://paid.example/v1").copy(model = "mistral-large"), provider("x", "https://notgroq.com/v1"), provider("x", "https://groq.com.paid.example/v1")))
            assertNull(sold.baseUrl, FreeTierMatch.match(sold, catalog))
    }

    @Test fun `unknown openai-compatible host has no match`() {
        assertNull(FreeTierMatch.match(provider("local", "https://my.box/v1"), catalog))
    }
}
