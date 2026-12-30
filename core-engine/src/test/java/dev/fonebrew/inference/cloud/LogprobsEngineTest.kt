package dev.fonebrew.inference.cloud

import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.ProviderKind
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Asking a cloud model how sure it was, over a real stream from a loopback server. */
class LogprobsEngineTest {
    private val scored = FakeProviderServer.Reply(
        body = ("data: {\"choices\":[{\"delta\":{\"content\":\"Hi\"},\"logprobs\":{\"content\":[{\"token\":\"Hi\",\"logprob\":-0.2," +
            "\"top_logprobs\":[{\"token\":\"Hi\",\"logprob\":-0.2},{\"token\":\"Yo\",\"logprob\":-1.9}]}]}}]}\n\ndata: [DONE]\n\n").toByteArray(),
    )
    private val plain = FakeProviderServer.Reply(body = "data: {\"choices\":[{\"delta\":{\"content\":\"Hi\"}}]}\n\ndata: [DONE]\n\n".toByteArray())
    private fun refusal(words: String) = FakeProviderServer.Reply(
        status = 400, headers = listOf("Content-Type" to "application/json"), body = "{\"error\":{\"message\":\"$words\"}}".toByteArray(),
    )

    private fun ask(server: FakeProviderServer, looking: Boolean, kind: ProviderKind = ProviderKind.OPENAI_COMPATIBLE): Result<List<GeneratedToken>> = runBlocking {
        val engine = CloudEngineFactory.create(CloudProvider("p", "Fixture", kind, server.baseUrl, "m", 8192), "TESTKEY", wantsLogprobs = { looking })
        runCatching {
            withTimeout(15_000) { engine.generate(listOf(MessageNode("n", null, Role.USER, "hi", createdAt = 0L)), SamplingParams(), null, null).toList() }
        }
    }

    @Test fun `asked for only while the owner is looking`() {
        FakeProviderServer(scored).use { server ->
            val t = ask(server, looking = true).getOrThrow().single()
            assertTrue(t.estimated && t.entropy!! > 0f)
            assertTrue("top_logprobs" in server.requests.single().body)
        }
        FakeProviderServer(plain).use { server ->
            assertNull(ask(server, looking = false).getOrThrow().single().entropy)
            assertFalse("logprobs" in server.requests.single().body)
        }
    }

    @Test fun `a model that refuses is asked again without it, and not asked it again`() =
        FakeProviderServer(refusal("Logprobs is not enabled for models/m"), then = plain).use { server ->
            assertEquals("Hi", ask(server, looking = true).getOrThrow().joinToString("") { it.text })
            assertEquals(2, server.requests.size)
            assertFalse("logprobs" in server.requests[1].body)
            ask(server, looking = true).getOrThrow()
            assertEquals(3, server.requests.size)
        }

    @Test fun `any other refusal is reported and not retried`() = FakeProviderServer(refusal("no such model")).use { server ->
        assertTrue("no such model" in ask(server, looking = true).exceptionOrNull()!!.message!!)
        assertEquals(1, server.requests.size)
    }

    @Test fun `Anthropic is never asked`() = FakeProviderServer(FakeProviderServer.Reply(body = "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n".toByteArray())).use { server ->
        ask(server, looking = true, kind = ProviderKind.ANTHROPIC)
        assertFalse("logprob" in server.requests.single().body)
    }

    @Test fun `a model that refuses how it was asked is asked plainly, once and from then on`() =
        FakeProviderServer(refusal("Unsupported parameter: 'max_tokens' is not supported with this model."), plain).use { server ->
            assertEquals("Hi", ask(server, looking = false).getOrThrow().joinToString("") { it.text })
            assertEquals(2, server.requests.size)
            assertTrue("max_tokens" in server.requests[0].body && "temperature" in server.requests[0].body)
            assertFalse("max_tokens" in server.requests[1].body || "temperature" in server.requests[1].body || "top_p" in server.requests[1].body)
            ask(server, looking = false).getOrThrow()
            assertEquals(3, server.requests.size)
        }
}
