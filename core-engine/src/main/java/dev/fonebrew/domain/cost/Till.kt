// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cost

/**
 * Prices many small requests without losing the parts of a cent. One short question can cost a tenth of a
 * cent, which is nothing in whole cents, so a limit would never be reached however many were asked. The till
 * keeps what is left over and puts it on the next one: the sum is right to within one cent.
 */
class Till {
    private var left = 0L

    @Synchronized
    fun take(usage: UsageReport, pricing: UsagePricing): Long {
        left += usage.inputTokens * pricing.centsPer1kInput + usage.outputTokens * pricing.centsPer1kOutput
        return (left / 1000).also { left %= 1000 }
    }
}
