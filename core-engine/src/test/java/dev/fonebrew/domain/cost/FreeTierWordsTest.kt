package dev.fonebrew.domain.cost

import org.junit.Assert.assertEquals
import org.junit.Test

class FreeTierWordsTest {
    private fun tier(summary: String = "", perDay: Int? = null, tokensDay: Long? = null, tokensMonth: Long? = null, trial: String? = null, card: Boolean = false) =
        FreeTierProvider("x", "X", null, FreeTierKind.ONGOING_FREE, summary, perDay, tokensDay, tokensMonth, trial, card, "")

    @Test fun `the published numbers come first`() {
        assertEquals("1,000 requests a day, 100,000 tokens a day, no card", FreeTierWords.line(tier(perDay = 1000, tokensDay = 100_000)))
        assertEquals("~\$1 credit, needs a card", FreeTierWords.line(tier(trial = "~\$1 credit", card = true)))
    }

    @Test fun `without numbers it says the first thing the provider does`() {
        assertEquals("10,000 Neurons a day at no charge, on both plans, no card", FreeTierWords.line(tier("10,000 Neurons a day at no charge, on both plans \u2014 usage above that is billed. More.")))
        assertEquals("Free during preview, no card", FreeTierWords.line(tier("Free during preview (checked twice). Limited.")))
    }

    @Test fun `use is set against the limit it counts towards`() {
        assertEquals("12 of 1,000 requests today", FreeTierWords.used(12, 5000, 9000, tier(perDay = 1000)))
        assertEquals("5,000 of 100,000 tokens today", FreeTierWords.used(12, 5000, 9000, tier(tokensDay = 100_000)))
        assertEquals("9,000 of 1,000,000 tokens this month", FreeTierWords.used(12, 5000, 9000, tier(tokensMonth = 1_000_000)))
        assertEquals("1 request today, 9,000 tokens this month", FreeTierWords.used(1, 5000, 9000, null))
    }
}
