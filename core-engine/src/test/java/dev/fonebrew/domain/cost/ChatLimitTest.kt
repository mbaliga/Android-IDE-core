package dev.fonebrew.domain.cost

import dev.fonebrew.domain.ledger.LedgerCapture
import dev.fonebrew.domain.ledger.Status
import dev.fonebrew.domain.ledger.Tier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLimitTest {
    private fun entry(chat: String, tier: Tier, tokens: Long, cost: Long) = LedgerCapture.singleTurn(
        1L, chat, "n$tokens$chat$tier", null, "m", "p", tier, tokens, 0, cost, 1, Status.COMPLETE, false,
    )
    private val money: (Long) -> String = { "$" + "%.2f".format(java.util.Locale.ROOT, it / 100.0) }

    @Test fun `only this chat's cloud answers count`() {
        val e = listOf(entry("a", Tier.CLOUD, 100, 5), entry("a", Tier.CLOUD, 50, 2), entry("a", Tier.ON_DEVICE, 900, 0), entry("b", Tier.CLOUD, 7, 7))
        assertEquals(ChatUse(7, 150), ChatLimits.useOf(e, "a"))
        assertEquals(ChatUse(), ChatLimits.useOf(e, null))
    }

    @Test fun `it warns before the limit and stops at it, by whichever figure comes first`() {
        val limit = ChatLimit(costMinor = 100, tokens = 1000)
        assertEquals(ChatLimits.State.CLEAR, ChatLimits.state(ChatUse(79, 100), limit))
        assertEquals(ChatLimits.State.NEAR, ChatLimits.state(ChatUse(80, 100), limit))
        assertEquals(ChatLimits.State.REACHED, ChatLimits.state(ChatUse(1, 1000), limit))
        assertEquals(ChatLimits.State.NONE, ChatLimits.state(ChatUse(1, 1000), ChatLimit()))
        assertEquals("a limit of nothing means no cloud at all", ChatLimits.State.REACHED, ChatLimits.state(ChatUse(), ChatLimit(costMinor = 0)))
    }

    @Test fun `it says what was used in the figures that were set`() {
        assertEquals("$0.42 of $1.00", ChatLimits.used(ChatUse(42, 9000), ChatLimit(costMinor = 100), money))
        assertEquals("9,000 of 10,000 tokens", ChatLimits.used(ChatUse(42, 9000), ChatLimit(tokens = 10_000), money))
        assertNull(ChatLimits.notice(ChatUse(1, 1), ChatLimit(costMinor = 100), money))
        assertTrue(ChatLimits.notice(ChatUse(100, 1), ChatLimit(costMinor = 100), money)!!.contains("allowed"))
    }

    @Test fun `it survives being stored, cleared limits included`() {
        for (l in listOf(ChatLimit(5, 6), ChatLimit(null, 6), ChatLimit())) assertEquals(l, ChatLimit.decode(l.encode()))
        assertNull(ChatLimit.decode("nonsense"))
    }
}
