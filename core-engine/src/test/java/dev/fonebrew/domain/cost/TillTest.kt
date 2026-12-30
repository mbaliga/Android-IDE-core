// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TillTest {
    /** $3 and $15 for a million tokens. */
    private val real = UsagePricing(TokenPrice(300_000_000), TokenPrice(1_500_000_000))

    @Test fun `many small requests add up to what they really cost`() {
        val price = UsagePricing.perThousand(1, 3); val one = UsageReport(100, 30) // 0.19 of a cent
        assertEquals(0L, one.toAdviceCost(price).moneyMinor)
        val till = Till()
        assertEquals(19L, (1..100).sumOf { till.take(one, price) })
        assertEquals(0L, Till().take(UsageReport(1_000_000, 1_000_000), UsagePricing.ON_DEVICE))
        assertEquals(9L, Till().take(UsageReport(3_000, 2_000), price))
    }

    @Test fun `a real price is counted exactly`() {
        assertEquals(300L + 1_500L, Till().take(UsageReport(1_000_000, 1_000_000), real))
        val till = Till() // 0.03 + 0.03 of a cent, 1000 times
        assertEquals(60L, (1..1_000).sumOf { till.take(UsageReport(100, 20), real) })
        assertFalse(till.hasOver)
        assertEquals(60_000L, real.millionthsFor(UsageReport(100, 20)))
    }

    @Test fun `what is over is kept for the next till of the same chat`() {
        var kept = 0L
        val total = (1..1_000).sumOf { Till(kept) { kept = it }.take(UsageReport(100, 20), real) } // the app is closed after each
        assertEquals(60L, total)
        assertTrue(Till().apply { take(UsageReport(1, 0), real) }.hasOver)
    }

    @Test fun `the largest numbers don't wrap round to nothing`() {
        val dear = UsagePricing(TokenPrice(Long.MAX_VALUE), TokenPrice(Long.MAX_VALUE))
        assertTrue(Till().take(UsageReport(Long.MAX_VALUE, Long.MAX_VALUE), dear) > 0)
        assertEquals(TokenPrice(Long.MAX_VALUE / 1_000_000_000 * 1_000_000_000), TokenPrice.perThousand(Long.MAX_VALUE))
    }
}
