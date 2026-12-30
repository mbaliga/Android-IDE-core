// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference.cloud

import dev.fonebrew.domain.tree.CutShort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What each provider says when an answer ends before the model was done. */
class CutOfTest {
    @Test fun anthropic() {
        fun of(reason: String, type: String = "message_delta") = anthropicCutOf(type, """{"type":"message_delta","delta":{"stop_reason":"$reason"}}""", "Anthropic")
        assertEquals(CutShort.LONGEST, of("max_tokens"))
        assertEquals(CutShort.FULL, of("model_context_window_exceeded"))
        assertEquals("Anthropic stopped it under its own rules.", of("refusal"))
        assertNull(of("end_turn")); assertNull(of("pause_turn")); assertNull(of("max_tokens", type = "message_start"))
    }

    @Test fun openAi() {
        fun of(reason: String) = openAiCutOf("""{"choices":[{"delta":{},"finish_reason":$reason}]}""", "Acme")
        assertEquals(CutShort.LONGEST, of("\"length\""))
        assertEquals(CutShort.blocked("Acme"), of("\"content_filter\""))
        assertNull(of("\"stop\"")); assertNull(of("null")); assertNull(openAiCutOf("""{"choices":[],"usage":{}}""", "Acme"))
    }

    @Test fun gemini() {
        fun of(reason: String) = geminiCutOf("""{"candidates":[{"finishReason":"$reason"}]}""", "Google")
        assertEquals(CutShort.LONGEST, of("MAX_TOKENS"))
        assertEquals(CutShort.blocked("Google"), of("SAFETY")); assertEquals(CutShort.blocked("Google"), of("RECITATION"))
        assertNull(of("STOP"))
        assertEquals("a question that was turned away has no answer to end", CutShort.blocked("Google"), geminiCutOf("""{"promptFeedback":{"blockReason":"SAFETY"}}""", "Google"))
    }

    /** Through the real stream: the words first, then why there are no more. */
    @Test fun theStreamEndsWithTheReason() = kotlinx.coroutines.test.runTest {
        val body = "data: {\"choices\":[{\"delta\":{\"content\":\"half\"}}]}\n\ndata: {\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}\n\ndata: [DONE]\n\n"
        FakeProviderServer(FakeProviderServer.Reply(body = body.toByteArray())).use { server ->
            val provider = dev.fonebrew.domain.cloud.CloudProvider("p", "Acme", dev.fonebrew.domain.cloud.ProviderKind.OPENAI_COMPATIBLE, server.baseUrl, "m", 8_192)
            val said = ArrayList<dev.fonebrew.domain.GeneratedToken>()
            OpenAiCompatEngine(provider, "key").generate(listOf(dev.fonebrew.domain.MessageNode("u", null, dev.fonebrew.domain.Role.USER, "hi", createdAt = 0)), dev.fonebrew.domain.SamplingParams(), null, null).collect { said += it }
            assertEquals(listOf("half", ""), said.map { it.text })
            assertEquals(CutShort.LONGEST, said.last().cut)
        }
    }
}
