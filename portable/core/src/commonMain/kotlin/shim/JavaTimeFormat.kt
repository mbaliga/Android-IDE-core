// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.time.format

import java.time.*
import java.util.Locale

class DateTimeParseException(m: String, val parsedString: String, val errorIndex: Int) : DateTimeException(m)

/** Patterns made of y M d E H h m s a and quoted text, with English names: all the shared code writes. */
class DateTimeFormatter private constructor(private val pattern: String, private val zone: ZoneId? = null) {
    fun withZone(z: ZoneId) = DateTimeFormatter(pattern, z)
    fun withLocale(l: Locale) = this
    fun format(d: LocalDate) = run(d, null)
    fun format(t: LocalTime) = run(null, t)
    fun format(z: ZonedDateTime) = run(z.toLocalDate(), z.toLocalTime())
    fun format(i: Instant) = if (pattern == "ISO") i.toString() else format(i.atZone(zone ?: throw DateTimeException("no zone")))
    private fun run(d: LocalDate?, t: LocalTime?): String {
        val out = StringBuilder(); var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c == '\'') {
                if (i + 1 < pattern.length && pattern[i + 1] == '\'') { out.append('\''); i += 2; continue }
                val end = pattern.indexOf('\'', i + 1); out.append(pattern, i + 1, end); i = end + 1; continue
            }
            var j = i; while (j < pattern.length && pattern[j] == c) j++
            val n = j - i
            when (c) {
                'y', 'u' -> out.append(if (n == 2) pad(d!!.year % 100, 2) else pad(d!!.year, n))
                'M', 'L' -> out.append(if (n >= 4) MONTHS[d!!.monthValue - 1] else if (n == 3) MONTHS[d!!.monthValue - 1].take(3) else pad(d!!.monthValue, n))
                'd' -> out.append(pad(d!!.dayOfMonth, n))
                'E' -> DAYS[d!!.dayOfWeek.ordinal].let { out.append(if (n >= 4) it else it.take(3)) }
                'H' -> out.append(pad(t!!.hour, n))
                'h' -> out.append(pad((t!!.hour + 11) % 12 + 1, n))
                'm' -> out.append(pad(t!!.minute, n))
                's' -> out.append(pad(t!!.second, n))
                'S' -> out.append(t!!.nano.toString().padStart(9, '0').take(n))
                'a' -> out.append(if (t!!.hour < 12) "AM" else "PM")
                else -> { if (c.isLetter()) throw IllegalArgumentException("pattern letter $c"); repeat(n) { out.append(c) } }
            }
            i = j
        }
        return out.toString()
    }
    private fun pad(v: Int, n: Int) = v.toString().padStart(n, '0')
    companion object {
        private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        fun ofPattern(p: String) = DateTimeFormatter(p)
        fun ofPattern(p: String, l: Locale) = DateTimeFormatter(p)
        val ISO_INSTANT = DateTimeFormatter("ISO")
        val ISO_LOCAL_DATE = DateTimeFormatter("yyyy-MM-dd")
    }
}
