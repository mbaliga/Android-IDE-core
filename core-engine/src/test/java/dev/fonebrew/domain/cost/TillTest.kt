// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cost

import org.junit.Assert.assertEquals
import org.junit.Test

class TillTest {
    @Test fun `many small requests add up to what they really cost`() {
        val price = UsagePricing(1, 3); val one = UsageReport(100, 30) // 0.19 of a cent
        assertEquals(0L, one.toAdviceCost(price).moneyMinor)
        val till = Till()
        assertEquals(19L, (1..100).sumOf { till.take(one, price) })
        assertEquals(0L, Till().take(UsageReport(1_000_000, 1_000_000), UsagePricing.ON_DEVICE))
        assertEquals(9L, Till().take(UsageReport(3_000, 2_000), price))
    }
}
