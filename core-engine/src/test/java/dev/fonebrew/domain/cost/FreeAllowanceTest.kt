package dev.fonebrew.domain.cost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeAllowanceTest {
    private fun tier(id: String, requests: Int? = null, tokens: Long? = null, kind: FreeTierKind = FreeTierKind.ONGOING_FREE, card: Boolean = false) =
        FreeTierProvider(id, id, null, kind, "", requestsPerDay = requests, tokensPerDay = tokens, requiresCard = card, sourceUrl = "")
    private val groq = FreeCandidate("g", "Groq", "llama", tier("groq", 1000, 100_000), requestsToday = 10, tokensToday = 50_000)
    private val cerebras = FreeCandidate("c", "Cerebras", "oss", tier("cerebras", tokens = 1_000_000))

    @Test fun `the first in the person's order with room is asked, and the next is known`() {
        val p = FreeAllowance.pick(listOf(groq, cerebras))
        assertEquals("Groq", p.use?.name); assertEquals("Cerebras", p.next?.name)
        assertEquals("the figure closest to running out", "Groq, free: 50,000 of 100,000 tokens left today", p.line)
    }

    @Test fun `one that is used up is passed over, and the answer says so`() {
        val p = FreeAllowance.pick(listOf(groq.copy(requestsToday = 1000), cerebras))
        assertEquals("Cerebras", p.use?.name)
        assertTrue(p.why!!, p.why!!.contains("Passed over: Groq, all 1,000 of today's requests are used"))
        assertEquals("Cerebras oss", p.toChoice().chosen)
    }

    @Test fun `it never lands on anything that could charge`() {
        val paid = listOf(
            groq.copy(tier = null), groq.copy(tier = tier("x", 10, kind = FreeTierKind.TRIAL_CREDIT)), groq.copy(tier = tier("x", 10, card = true)),
            FreeCandidate("o", "OpenRouter", "big/model", tier("openrouter", 50)),
        )
        val p = FreeAllowance.pick(paid)
        assertNull(p.use); assertNull(p.line); assertEquals(4, p.passed.size)
        assertEquals(FreeAllowance.NOBODY, p.toChoice().reason?.text)
        assertNull(FreeAllowance.notFree(paid.last().copy(model = "big/model:free")))
    }

    @Test fun `it fits the question`() {
        assertEquals("Cerebras", FreeAllowance.pick(listOf(groq, cerebras), FreeNeeds(tokens = 60_000)).use?.name)
        assertNull(FreeAllowance.pick(listOf(groq), FreeNeeds(pictures = true)).use)
        assertNull(FreeAllowance.pick(listOf(groq.copy(contextWindow = 100)), FreeNeeds(tokens = 200)).use)
        assertNull(FreeAllowance.pick(listOf(groq.copy(turnedAway = true), cerebras.copy(hasKey = false))).use)
    }

    @Test fun `a refusal for want of allowance is told from a fault`() {
        assertTrue(FreeAllowance.turnedAway("Cloud request failed: 429 {\"error\":\"slow down\"}"))
        assertTrue(FreeAllowance.turnedAway("Cloud stream error: RESOURCE_EXHAUSTED: quota"))
        assertFalse(FreeAllowance.turnedAway("Cloud request failed: 500 oops 14290"))
        // As a person reads them now.
        assertTrue(FreeAllowance.turnedAway(dev.fonebrew.domain.net.Trouble.answered("Groq", 429, "slow down")))
        assertTrue(FreeAllowance.turnedAway("Gemini stopped before the end (RESOURCE_EXHAUSTED). It said: Try again later."))
        assertFalse(FreeAllowance.turnedAway(dev.fonebrew.domain.net.Trouble.answered("Groq", 503)))
        assertFalse(FreeAllowance.turnedAway(null))
    }
}
