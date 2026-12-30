// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cost

import java.math.BigInteger

/**
 * Prices many small requests without losing the parts of a cent. One short question can cost a tenth of a
 * cent, which is nothing in whole cents, so a limit would never be reached however many were asked. The till
 * keeps what is left over and puts it on the next one: the sum is right to within one cent.
 *
 * [left] is what an earlier till for the same thing had over, and [keep] is told what this one has, so a
 * chat of a few short questions a day adds up too ([dev.fonebrew.data.PricingStore.till]).
 */
class Till(left: Long = 0, private val keep: (Long) -> Unit = {}) {
    private var left: BigInteger = BigInteger.valueOf(left).max(BigInteger.ZERO).mod(UsagePricing.UNIT)

    @Synchronized
    fun take(usage: UsageReport, pricing: UsagePricing): Long {
        val (whole, over) = (left + pricing.parts(usage)).divideAndRemainder(UsagePricing.UNIT)
        if (over != left) { left = over; keep(over.toLong()) }
        return whole.toLongCapped()
    }

    /** True when something is owed that isn't a whole unit yet. */
    val hasOver: Boolean @Synchronized get() = left.signum() > 0
}
