// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cost

import java.math.BigDecimal
import java.math.BigInteger

/**
 * What a million tokens cost, the way providers list it, kept as a whole number of millionths of the
 * currency's smallest unit. $0.0375 is 3.75 cents, so 3,750,000. No price a person can type is rounded.
 */
@JvmInline
value class TokenPrice(val millionths: Long) : Comparable<TokenPrice> {
    val isZero: Boolean get() = millionths == 0L
    override fun compareTo(other: TokenPrice): Int = millionths.compareTo(other.millionths)

    /** As a person would type it in [currency]: "3", "0.0375". */
    fun text(currency: String): String =
        BigDecimal(millionths).movePointLeft(PLACES + MoneyText.digits(currency)).stripTrailingZeros().toPlainString()

    companion object {
        /** Decimal places kept below the smallest unit. */
        const val PLACES = 6
        val ZERO = TokenPrice(0)

        /** Until December 2026 prices were whole smallest units for a thousand tokens. */
        fun perThousand(minor: Long): TokenPrice =
            TokenPrice(minor.coerceIn(0, Long.MAX_VALUE / PER_THOUSAND) * PER_THOUSAND)

        private const val PER_THOUSAND = 1_000L * 1_000_000L
    }
}

/**
 * What one model costs, for tokens sent to it and for tokens it answers with. **Not** a baked-in price
 * table: provider prices change and are the person's to type (`docs/design/cost.md`).
 *
 * Nothing at all counts as a price only when the person said the model is free ([saidFree]); a bare zero
 * would let a spending limit look kept while it counts nothing.
 */
data class UsagePricing(val input: TokenPrice, val output: TokenPrice, val saidFree: Boolean = false) {
    /** Whether money can be counted with it. */
    val settled: Boolean get() = saidFree || !(input.isZero && output.isZero)

    /** The exact cost of [usage], in millionths of a millionth of the smallest unit. */
    internal fun parts(usage: UsageReport): BigInteger =
        BigInteger.valueOf(usage.inputTokens) * BigInteger.valueOf(input.millionths) +
            BigInteger.valueOf(usage.outputTokens) * BigInteger.valueOf(output.millionths)

    /** The cost of [usage] in millionths of the smallest unit. */
    fun millionthsFor(usage: UsageReport): Long = (parts(usage) / MILLION).toLongCapped()

    companion object {
        internal val MILLION: BigInteger = BigInteger.valueOf(1_000_000)
        /** How many [parts] make one smallest unit. */
        internal val UNIT: BigInteger = MILLION * MILLION

        fun perThousand(inputMinor: Long, outputMinor: Long) = UsagePricing(TokenPrice.perThousand(inputMinor), TokenPrice.perThousand(outputMinor))

        /** A rough stand-in until the person sets real prices: about $10 and $30 for a million tokens. */
        val CONSERVATIVE_DEFAULT = perThousand(1, 3)
        val FREE = UsagePricing(TokenPrice.ZERO, TokenPrice.ZERO, saidFree = true)
        /** On this phone no money changes hands. */
        val ON_DEVICE = FREE
    }
}

internal fun BigInteger.toLongCapped(): Long = if (bitLength() > 62) Long.MAX_VALUE else toLong()
