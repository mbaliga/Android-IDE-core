package dev.fonebrew.domain.cost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PricingBookTest {

    @Test fun `explicit price wins`() {
        val book = PricingBook().with("cloud:claude-x", UsagePricing.perThousand(300, 1500))
        assertEquals(UsagePricing.perThousand(300, 1500), book.priceFor("cloud:claude-x"))
        assertTrue(book.isExplicit("cloud:claude-x"))
    }

    @Test fun `unpriced cloud model falls back to the labelled default`() {
        val book = PricingBook()
        assertEquals(UsagePricing.CONSERVATIVE_DEFAULT, book.priceFor("cloud:unknown"))
        assertFalse(book.isExplicit("cloud:unknown"))
    }

    @Test fun `on-device models cost no money unless priced`() {
        val book = PricingBook()
        assertEquals(UsagePricing.ON_DEVICE, book.priceFor("local:qwen-2.5"))
        // ...but the user can still set one (e.g. to value their own time/energy)
        val priced = book.with("local:qwen-2.5", UsagePricing.FREE)
        assertTrue(priced.isExplicit("local:qwen-2.5"))
    }

    @Test fun `with and without are immutable transforms`() {
        val a = PricingBook().with("m", UsagePricing.perThousand(1, 2))
        val b = a.without("m")
        assertTrue(a.isExplicit("m"))
        assertFalse(b.isExplicit("m"))
    }

    @Test fun `custom fallback is honoured`() {
        val book = PricingBook().withFallback(UsagePricing.perThousand(50, 80))
        assertEquals(UsagePricing.perThousand(50, 80), book.priceFor("cloud:whatever"))
    }

    @Test fun `codec round-trips the book`() {
        val book = PricingBook(
            byModel = mapOf(
                "cloud:claude" to UsagePricing.perThousand(300, 1500),
                "cloud:gpt" to UsagePricing.perThousand(250, 1000),
            ),
            fallback = UsagePricing.perThousand(5, 9),
        )
        val restored = PricingCodec.decode(PricingCodec.encode(book))
        assertEquals(book, restored)
    }

    @Test fun `decoding garbage yields an empty book, not a crash`() {
        assertEquals(PricingBook(), PricingCodec.decode("not json"))
    }

    @Test fun `prices of an older version become the same price for a million tokens`() {
        val old = """{"fallback":{"in":1,"out":3},"models":{"cloud:a":{"in":2,"out":7},"cloud:zero":{"in":0,"out":0}}}"""
        val book = PricingCodec.decode(old)
        assertEquals(UsagePricing.CONSERVATIVE_DEFAULT, book.fallback)
        // 2 and 7 cents for a thousand are $20 and $70 for a million.
        assertEquals("20", book.priceFor("cloud:a").input.text("USD")); assertEquals("70", book.priceFor("cloud:a").output.text("USD"))
        val usage = UsageReport(12_345, 678)
        assertEquals((12_345L * 2 + 678 * 7) / 1000, usage.toAdviceCost(book.priceFor("cloud:a")).moneyMinor)
        // Written again it is in today's form, and reading that changes nothing.
        val again = PricingCodec.encode(book)
        assertEquals(book, PricingCodec.decode(again)); assertEquals(again, PricingCodec.encode(PricingCodec.decode(again)))
    }

    @Test fun `a bare zero is not a price until the person says it is free`() {
        val book = PricingBook().with("cloud:x", UsagePricing.perThousand(0, 0))
        assertFalse(book.isExplicit("cloud:x")); assertTrue(book.asksIfFree("cloud:x"))
        assertEquals(book.fallback, book.priceFor("cloud:x"))
        val free = book.with("cloud:x", UsagePricing.FREE)
        assertTrue(free.isExplicit("cloud:x")); assertFalse(free.asksIfFree("cloud:x"))
        assertEquals(UsagePricing.FREE, PricingCodec.decode(PricingCodec.encode(free)).priceFor("cloud:x"))
        assertFalse(PricingBook().asksIfFree("cloud:never")) // blank is no price, and nothing to ask
    }
}
