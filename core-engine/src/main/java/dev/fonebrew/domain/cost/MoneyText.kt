// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cost

import java.math.BigDecimal
import java.util.Currency
import java.util.Locale

/**
 * Money typed by a person, to the smallest unit of their currency and back. How many decimals there are is
 * the currency's own business: two for dollars, none for yen, three for Kuwaiti dinars.
 */
object MoneyText {
    fun digits(currency: String): Int =
        runCatching { Currency.getInstance(currency.trim().uppercase(Locale.ROOT)).defaultFractionDigits.coerceAtLeast(0) }.getOrDefault(2)

    /** Null for anything that isn't an amount in [currency]. It never rounds. */
    fun toMinor(text: String, currency: String): Long? {
        val digits = digits(currency)
        val n = number(text) ?: return null
        if (n.scale() > digits) return null
        return runCatching { n.movePointRight(digits).longValueExact() }.getOrNull()
    }

    fun of(minor: Long?, currency: String): String =
        minor?.let { BigDecimal(it).movePointLeft(digits(currency)).stripTrailingZeros().toPlainString() }.orEmpty()

    /** An amount that was kept with two decimals although [currency] has more or fewer. Never less than the smallest unit. */
    fun fromTwoDecimals(kept: Long, currency: String): Long =
        if (kept <= 0) kept else BigDecimal(kept).movePointRight(digits(currency) - 2).setScale(0, java.math.RoundingMode.DOWN).toBigInteger().toLongCapped().coerceAtLeast(1)

    /** What is wrong with [text] as an amount, or null when it is fine or nothing is written. */
    fun problem(text: String, currency: String): String? = when {
        text.isBlank() || toMinor(text, currency) != null -> null
        groupedByComma(text) -> NO_GROUPS
        number(text) == null -> "Write a number."
        digits(currency) == 0 -> "Write a whole number."
        else -> "Write it with ${digits(currency)} decimals at most."
    }

    /**
     * A plain number with a dot or a comma before its decimals. "1,500" could be fifteen hundred or one and a
     * half, a thousand times apart, so it is turned back rather than guessed at.
     */
    internal fun number(text: String): BigDecimal? {
        val t = text.trim()
        if (groupedByComma(t)) return null
        val dotted = t.replace(',', '.')
        if (!NUMBER.matches(dotted) || dotted.none { it.isDigit() }) return null
        return runCatching { BigDecimal(if (dotted.startsWith(".")) "0$dotted" else dotted) }.getOrNull()?.let { if (it.signum() == 0) BigDecimal.ZERO else it }
    }

    internal fun groupedByComma(text: String): Boolean = GROUPED.matches(text.trim())

    internal const val NO_GROUPS = "Leave out the comma: 1500, or 1.5."
    private val NUMBER = Regex("[0-9]{0,12}(\\.[0-9]*)?")
    private val GROUPED = Regex("[1-9][0-9]{0,2}(,[0-9]{2,3})*,[0-9]{3}(\\.[0-9]*)?")
}
