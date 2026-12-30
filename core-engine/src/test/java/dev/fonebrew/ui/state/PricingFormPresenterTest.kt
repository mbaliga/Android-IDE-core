package dev.fonebrew.ui.state

import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.TokenPrice
import dev.fonebrew.domain.cost.UsagePricing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PricingFormPresenterTest {

    // ---- rows / origin -----------------------------------------------------------------

    @Test fun `a model with an explicit price is labelled EXPLICIT`() {
        val book = PricingBook().with("cloud:claude-x", UsagePricing.perThousand(300, 1500))
        val rows = PricingFormPresenter.rows(book, listOf("cloud:claude-x" to "Anthropic · claude-x"))
        assertEquals(1, rows.size)
        assertEquals(PriceOrigin.EXPLICIT, rows[0].origin)
        assertEquals(UsagePricing.perThousand(300, 1500), rows[0].pricing)
    }

    @Test fun `an unpriced model with the default fallback is labelled DEFAULT_PLACEHOLDER`() {
        val rows = PricingFormPresenter.rows(PricingBook(), listOf("cloud:gpt" to "OpenAI · gpt"))
        assertEquals(PriceOrigin.DEFAULT_PLACEHOLDER, rows[0].origin)
        assertEquals(UsagePricing.CONSERVATIVE_DEFAULT, rows[0].pricing)
    }

    @Test fun `an unpriced model under a customised fallback is labelled CUSTOM_FALLBACK`() {
        val book = PricingBook().withFallback(UsagePricing.perThousand(50, 80))
        val rows = PricingFormPresenter.rows(book, listOf("cloud:gpt" to "OpenAI · gpt"))
        assertEquals(PriceOrigin.CUSTOM_FALLBACK, rows[0].origin)
        assertEquals(UsagePricing.perThousand(50, 80), rows[0].pricing)
    }

    @Test fun `rows preserve the caller's given order and never re-sort`() {
        val models = listOf("cloud:b" to "B", "cloud:a" to "A")
        val rows = PricingFormPresenter.rows(PricingBook(), models)
        assertEquals(listOf("cloud:b", "cloud:a"), rows.map { it.tokenizerId })
    }

    @Test fun `a bare zero from an older version is asked about and not shown as a price`() {
        val row = PricingFormPresenter.rows(PricingBook().with("cloud:x", UsagePricing.perThousand(0, 0)), listOf("cloud:x" to "X")).single()
        assertTrue(row.asksIfFree)
        assertEquals(PriceOrigin.DEFAULT_PLACEHOLDER, row.origin)
        assertEquals("", PricingFormPresenter.draft(TokenPrice.ZERO, "USD"))
        assertEquals("", PricingFormPresenter.draft(null, "USD"))
    }

    // ---- parseRate ----------------------------------------------------------------------

    private fun rate(text: String, currency: String = "USD") = PricingFormPresenter.parseRate(text, currency)

    @Test fun `a price for a million tokens is kept exactly and shown as it was typed`() {
        for (t in listOf("3", "15", "0.3", "0.0375", "0.075", "1.10", "75", "0.00000001")) {
            val f = rate(t)
            assertTrue(t, f.isValid); assertNull(f.error)
            assertEquals(java.math.BigDecimal(t).stripTrailingZeros().toPlainString(), f.value!!.text("USD"))
        }
        assertEquals(TokenPrice(300_000_000), rate("3").value)          // 300 cents
        assertEquals(TokenPrice(300_000_000), rate("300", "JPY").value) // 300 yen
        assertEquals("83.5", rate("83,5", "INR").value!!.text("INR"))
        assertEquals(rate("42"), rate("42").copy(raw = "42")); assertEquals(rate("42").value, rate("  42  ").value)
    }

    @Test fun `blank is no price, and nothing wrong`() {
        val f = rate(" ")
        assertNull(f.value); assertNull(f.error); assertTrue(!f.isValid)
    }

    @Test fun `zero is turned back, because free is said with its own choice`() {
        for (t in listOf("0", "0.00", "0,0")) { assertNull(rate(t).value); assertEquals("If it costs nothing, choose Free.", rate(t).error) }
    }

    @Test fun `what isn't a price is said to be wrong, never rounded or guessed`() {
        for (t in listOf("abc", "-5", "1.2.3", "1e3", "$3")) { assertNull(rate(t).value); assertEquals("Write a number.", rate(t).error) }
        assertEquals("Leave out the comma: 1500, or 1.5.", rate("1,500", "JPY").error)
        assertEquals("Write it with 8 decimals at most.", rate("0.000000001").error)
        assertEquals("That is too much.", rate("999999999999").error)
    }

    // ---- parsePricing ---------------------------------------------------------------------

    private fun pricing(a: String, b: String, free: Boolean = false) = PricingFormPresenter.parsePricing(a, b, free, "USD")

    @Test fun `both prices make one that a limit can be kept with`() {
        assertEquals(UsagePricing(TokenPrice(300_000_000), TokenPrice(1_500_000_000)), pricing("3", "15"))
        assertTrue(pricing("3", "15")!!.settled)
    }

    @Test fun `with either missing or wrong there is nothing to save`() {
        assertNull(pricing("", "15")); assertNull(pricing("3", "")); assertNull(pricing("3", "abc")); assertNull(pricing("0", "0")); assertNull(pricing("", ""))
    }

    @Test fun `free is only what the person said`() {
        assertEquals(UsagePricing.FREE, pricing("", "", free = true))
        assertTrue(PricingBook().with("cloud:x", pricing("", "", free = true)!!).isExplicit("cloud:x"))
    }
}
