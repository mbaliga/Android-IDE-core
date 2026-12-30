// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.council

import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.TokenPrice
import dev.fonebrew.domain.cost.UsagePricing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerCostTest {
    private val money: (Long) -> String = { "$" + "%d.%02d".format(it / 100, it % 100) }
    private val here = Asked("Qwen3 4B", onDevice = true, tokenizerId = "local")
    private fun cloud(name: String, reads: Int = 0) = Asked(name, onDevice = false, tokenizerId = "cloud:$name", reads = reads)
    private val prices = PricingBook().with("cloud:Big", UsagePricing.perThousand(1, 3)).with("cloud:Free", UsagePricing.FREE)

    @Test fun `on this phone it costs nothing, and says so`() {
        assertEquals("Nothing. They all answer on this phone.", AnswerCost.of(listOf(here, here), 5_000, prices).line(money))
        assertEquals("Nothing. It answers on this phone.", AnswerCost.of(listOf(here), 0, prices).line(money))
        assertEquals("costs nothing", AnswerCost.of(listOf(here, here), 0, prices).short(money))
    }

    @Test fun `every voice pays for the whole chat again`() {
        // Each reads 900 + 100 tokens at 1 and writes 1,000 at 3: 4 a voice.
        val three = AnswerCost.of(listOf(cloud("Big"), cloud("Big"), cloud("Big"), here), 900, prices)
        assertEquals(12_000_000L, three.millionths)
        assertEquals("About $0.12 for each message.", three.line(money))
        assertEquals("about $0.12 a message", three.short(money))
    }

    @Test fun `what a voice reads besides the chat is counted`() {
        assertEquals(6_000_000L, AnswerCost.of(listOf(cloud("Big", reads = 2_000)), 900, prices).millionths)
    }

    @Test fun `a model without a price is never shown as free`() {
        val none = AnswerCost.of(listOf(cloud("New"), here), 900, prices)
        assertEquals("Not known. New has no price yet. Prices are in Settings, Models.", none.line(money))
        assertEquals("cost not known", none.short(money))
        val some = AnswerCost.of(listOf(cloud("Big"), cloud("New"), cloud("Other")), 900, prices)
        assertEquals("At least $0.04 for each message. New and Other have no price yet. Prices are in Settings, Models.", some.line(money))
        assertEquals("cost not known", some.short(money))
        assertFalse(AnswerCost.of(listOf(Asked("X", false, null)), 0, prices).unpriced.isEmpty())
    }

    @Test fun `a price of nothing set by hand is believed, and a very small one is not rounded to nothing`() {
        assertEquals("Nothing, by the prices you set.", AnswerCost.of(listOf(cloud("Free")), 900, prices).line(money))
        val cheap = PricingBook().with("cloud:Big", UsagePricing.perThousand(1, 0))
        assertEquals("Less than $0.01 for each message.", AnswerCost.of(listOf(cloud("Big")), 100, cheap).line(money))
        assertTrue("$0.00" !in AnswerCost.of(listOf(cloud("Big"), cloud("New")), 100, cheap).line(money))
    }

    @Test fun `the fallback price is a stand in, so it is not used as if it were known`() {
        assertEquals(0L, AnswerCost.of(listOf(cloud("New")), 100_000, prices).millionths)
    }

    @Test fun `a real price below a cent for a thousand tokens is counted`() {
        val real = PricingBook().with("cloud:Big", UsagePricing(TokenPrice(300_000_000), TokenPrice(1_500_000_000))) // $3 and $15
        assertEquals(1_800_000L, AnswerCost.of(listOf(cloud("Big")), 900, real).millionths) // 0.3 and 1.5 cents
        assertEquals("About $0.02 for each message.", AnswerCost.of(listOf(cloud("Big")), 900, real).line(money))
    }
}
