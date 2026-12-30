package dev.fonebrew.inference.cloud

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.cost.UsageReport
import dev.fonebrew.domain.cost.UseMeter
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The monthly limit sits in the engine, so these drive a real request against a loopback server. */
class UseMeterTest {
    private class Meter(val refuse: String? = null) : UseMeter {
        val seen = mutableListOf<UsageReport>()
        override fun check() { refuse?.let { error(it) } }
        override fun used(report: UsageReport) { seen += report }
    }

    private val body = """
        |data: {"choices":[{"delta":{"content":"Hi"}}]}
        |
        |data: {"choices":[],"usage":{"prompt_tokens":7,"completion_tokens":2}}
        |
        |data: [DONE]
        |
        |""".trimMargin().toByteArray()

    private fun ask(server: FakeProviderServer, meter: Meter): Result<String> = runBlocking {
        val provider = CloudProvider("p1", "Fixture", ProviderKind.OPENAI_COMPATIBLE, server.baseUrl, "m", 8192)
        val engine = CloudEngineFactory.create(provider, "TESTKEY", meter = meter)
        runCatching {
            withTimeout(15_000) { engine.generate(listOf(MessageNode("n", null, Role.USER, "hi", createdAt = 0L)), SamplingParams(), null, null).toList().joinToString("") { it.text } }
        }
    }

    @Test fun `what a reply used is counted once`() = FakeProviderServer(FakeProviderServer.Reply(body = body)).use { server ->
        val meter = Meter()
        assertEquals("Hi", ask(server, meter).getOrThrow())
        assertEquals(listOf(UsageReport(7, 2)), meter.seen)
    }

    @Test fun `a reply whose use was never told counts for what came`() {
        val cut = "data: {\"choices\":[{\"delta\":{\"content\":\"${"word ".repeat(80)}\"}}]}\n\ndata: [DONE]\n\n"
        FakeProviderServer(FakeProviderServer.Reply(body = cut.toByteArray())).use { server ->
            val meter = Meter()
            ask(server, meter).getOrThrow()
            assertEquals(listOf(UsageReport(1, 100)), meter.seen)
        }
    }

    @Test fun `at the limit nothing leaves the phone`() = FakeProviderServer(FakeProviderServer.Reply(body = body)).use { server ->
        val result = ask(server, Meter(refuse = "You set Fixture to stop."))
        assertEquals("You set Fixture to stop.", result.exceptionOrNull()?.message)
        assertTrue(server.requests.isEmpty())
    }
}
