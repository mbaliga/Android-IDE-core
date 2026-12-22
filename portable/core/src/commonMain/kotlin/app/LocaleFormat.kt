// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.format

import java.time.Instant
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import kotlin.math.abs

/** The same answers as the app's LocaleFormat, without java.text: its signs, its grouping and its words. */
object LocaleFormat {
    private class Signs(val group: String, val point: Char, val percentGap: String)
    private fun signs(l: Locale) = when (l.language) {
        "de", "it", "id", "tr", "nl", "da", "el", "vi", "ro", "hr", "sr", "sl" -> Signs(".", ',', if (l.language in setOf("de", "da", "sl")) "\u00A0" else "")
        "es" -> if (l.country in setOf("MX", "US", "PR", "GT", "HN", "NI", "PA", "PE", "SV", "DO")) Signs(",", '.', "") else Signs(".", ',', "\u00A0")
        "pt" -> if (l.country == "PT") Signs("\u00A0", ',', "") else Signs(".", ',', "")
        "fr" -> Signs("\u202F", ',', "\u202F\u00A0".take(1))
        "ru", "uk", "pl", "cs", "sk", "sv", "nb", "no", "nn", "fi", "hu", "bg", "lt", "lv", "et" -> Signs("\u00A0", ',', "\u00A0")
        else -> Signs(",", '.', "")
    }
    private val INDIAN = setOf("hi", "kok", "bn", "ta", "te", "mr", "gu", "kn", "ml", "pa", "or", "as", "ne", "si")
    private fun indian(l: Locale) = l.country.equals("IN", true) || l.language.lowercase() in INDIAN

    private fun group(d: String, l: Locale): String {
        val sep = signs(l).group
        if (indian(l)) { if (d.length <= 3) return d; val head = d.dropLast(3).reversed().chunked(2).joinToString(sep.reversed()).reversed(); return head + sep + d.takeLast(3) }
        return d.reversed().chunked(3).joinToString(sep.reversed()).reversed()
    }
    /** Half goes to the even neighbour, as java.text rounds. */
    private fun fixed(v: Double, digits: Int): String = java.math.BigDecimal(v.toString()).setScale(digits, java.math.RoundingMode.HALF_EVEN).toPlainString()
    private fun number(plain: String, l: Locale, grouped: Boolean = true): String {
        val neg = plain.startsWith("-"); val p = plain.removePrefix("-"); val whole = p.substringBefore('.'); val frac = p.substringAfter('.', "")
        return (if (neg) "-" else "") + (if (grouped) group(whole, l) else whole) + if (frac.isEmpty()) "" else signs(l).point + frac
    }

    fun tokens(count: Long, locale: Locale): String = count(count, locale)
    fun count(n: Long, locale: Locale): String = number(n.toString(), locale)
    fun count(n: Int, locale: Locale): String = count(n.toLong(), locale)
    fun percent(fraction: Double, locale: Locale, decimals: Int = 0): String = number(fixed(java.math.BigDecimal(fraction.toString()).movePointRight(2).toDouble(), decimals.coerceAtLeast(0)), locale) + signs(locale).percentGap + "%"
    fun decimal(value: Double, locale: Locale, maxFractionDigits: Int = 2): String = fixed(value, maxFractionDigits.coerceAtLeast(0)).let { if ('.' in it) it.trimEnd('0').trimEnd('.') else it }.let { if (it == "-0") "0" else it }.let { number(it, locale) }

    fun currencyMinor(amountMinorUnits: Long, currencyCode: String, locale: Locale): String {
        val c = Currency.getInstance(currencyCode.uppercase()); val n = c.defaultFractionDigits.coerceAtLeast(0)
        val d = abs(amountMinorUnits).toString().padStart(n + 1, '0')
        val body = number(if (n == 0) d else d.dropLast(n) + "." + d.takeLast(n), locale); val sym = c.getSymbol(locale)
        val after = signs(locale).point == ',' && locale.language !in setOf("tr", "nl", "id", "pt")
        val gap = if (after || sym.last().isLetter()) "\u00A0" else ""
        return (if (amountMinorUnits < 0) "-" else "") + if (after) body + gap + sym else sym + gap + body
    }

    fun durationMs(ms: Long, locale: Locale): String {
        val t = abs(ms); fun two(a: Long, x: String, b: Long, y: String) = if (b == 0L) "$a$x" else "$a$x $b$y"
        return when {
            t < 1_000L -> "${t}ms"
            t < 60_000L -> "${decimal(t / 1000.0, locale, 1)}s"
            t < 3_600_000L -> two(t / 60_000L, "m", t % 60_000L / 1000L, "s")
            else -> two(t / 3_600_000L, "h", t % 3_600_000L / 60_000L, "m")
        }
    }

    fun bytes(bytes: Long, locale: Locale): String {
        val t = abs(bytes); if (t < 1000L) return "${count(t, locale)} B"
        val u = listOf("kB", "MB", "GB", "TB", "PB"); var v = t.toDouble(); var i = -1
        while (v >= 1000.0 && i < u.size - 1) { v /= 1000.0; i++ }
        return "${decimal(v, locale, 1)} ${u[i]}"
    }

    /** Written by the phone itself, in its own order of day, month and year. */
    var dateTime: (Long, String) -> String = { ms, zone -> Instant.ofEpochMilli(ms).atZone(ZoneId.of(zone)).let { "%04d-%02d-%02d %02d:%02d".format(it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute) } }
    fun dateTimeAbsolute(epochMillis: Long, zone: ZoneId, locale: Locale): String = dateTime(epochMillis, zone.id)

    fun relativeOrAbsolute(epochMillis: Long, nowMillis: Long, zone: ZoneId, locale: Locale, thresholdMs: Long = 7L * 24 * 3600 * 1000): String {
        val d = epochMillis - nowMillis; val m = abs(d)
        if (m >= thresholdMs) return dateTimeAbsolute(epochMillis, zone, locale)
        fun say(n: Long, u: String) = "${count(n, locale)} $u${if (n == 1L) "" else "s"}".let { if (d > 0) "in $it" else "$it ago" }
        return when {
            m < 30_000L -> "just now"
            m < 60_000L -> say(m / 1000L, "second")
            m < 3_600_000L -> say(m / 60_000L, "minute")
            m < 86_400_000L -> say(m / 3_600_000L, "hour")
            else -> say(m / 86_400_000L, "day")
        }
    }
}
