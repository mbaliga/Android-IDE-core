// SPDX-License-Identifier: GPL-3.0-or-later
// java.time as far as the shared code goes: ISO instants, days, a zone's offset, and a handful of patterns.
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.time

import dev.fonebrew.portable.Host
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.IsoFields

open class DateTimeException(m: String, c: Throwable? = null) : RuntimeException(m, c)

private fun two(n: Int) = n.toString().padStart(2, '0')
private const val DAY = 86_400L

class Instant private constructor(val epochSecond: Long, val nano: Int) : Comparable<Instant> {
    fun toEpochMilli(): Long = epochSecond * 1000 + nano / 1_000_000
    fun plusMillis(ms: Long): Instant = plus(ms.floorDiv(1000L), ms.mod(1000L) * 1_000_000L)
    fun minusMillis(ms: Long): Instant = plusMillis(-ms)
    fun plusSeconds(s: Long): Instant = plus(s, 0)
    fun minusSeconds(s: Long): Instant = plus(-s, 0)
    fun plus(d: Duration): Instant = plus(d.seconds, d.nano.toLong())
    fun minus(d: Duration): Instant = plus(d.negated())
    private fun plus(s: Long, n: Long): Instant = ofEpochSecond(epochSecond + s, nano + n)
    fun isBefore(o: Instant) = this < o
    fun isAfter(o: Instant) = this > o
    fun atZone(z: ZoneId): ZonedDateTime = ZonedDateTime.at(epochSecond, nano, z)
    fun atOffset(z: ZoneOffset): ZonedDateTime = atZone(z)
    override fun compareTo(other: Instant): Int = compareValuesBy(this, other, { it.epochSecond }, { it.nano })
    override fun equals(other: Any?) = other is Instant && other.epochSecond == epochSecond && other.nano == nano
    override fun hashCode() = epochSecond.hashCode() * 31 + nano
    override fun toString(): String {
        val day = LocalDate.ofEpochDay(epochSecond.floorDiv(DAY)); val s = epochSecond.mod(DAY).toInt()
        val frac = when { nano == 0 -> ""; nano % 1_000_000 == 0 -> "." + (nano / 1_000_000).toString().padStart(3, '0')
            nano % 1000 == 0 -> "." + (nano / 1000).toString().padStart(6, '0'); else -> "." + nano.toString().padStart(9, '0') }
        return "${day}T${two(s / 3600)}:${two(s / 60 % 60)}:${two(s % 60)}${frac}Z"
    }
    companion object {
        val EPOCH = Instant(0, 0)
        val MIN = Instant(-31557014167219200L, 0)
        val MAX = Instant(31556889864403199L, 999_999_999)
        fun now(): Instant = ofEpochMilli(Host.nowMillis())
        fun ofEpochMilli(ms: Long) = Instant(ms.floorDiv(1000L), (ms.mod(1000L) * 1_000_000).toInt())
        fun ofEpochSecond(s: Long): Instant = Instant(s, 0)
        fun ofEpochSecond(s: Long, n: Long): Instant = Instant(s + n.floorDiv(1_000_000_000L), n.mod(1_000_000_000L).toInt())
        private val SHAPE = Regex("""([+-]?\d{4,9})-(\d\d)-(\d\d)[Tt](\d\d):(\d\d)(?::(\d\d)(?:[.](\d{1,9}))?)?([Zz]|[+-]\d\d(?::?\d\d(?::?\d\d)?)?)""")
        fun parse(t: CharSequence): Instant {
            val m = SHAPE.matchEntire(t) ?: throw DateTimeParseException("Text '$t' could not be parsed", t.toString(), 0)
            val g = m.groupValues
            try {
                val h = g[4].toInt(); val mi = g[5].toInt(); val s = g[6].ifEmpty { "0" }.toInt()
                if (h > 23 || mi > 59 || s > 59) throw DateTimeException("time out of range")
                val off = if (g[8].equals("Z", true)) 0 else ZoneOffset.of(g[8]).totalSeconds
                val sec = LocalDate.of(g[1].toInt(), g[2].toInt(), g[3].toInt()).toEpochDay() * DAY + h * 3600 + mi * 60 + s - off
                return Instant(sec, g[7].padEnd(9, '0').ifEmpty { "0" }.toInt())
            } catch (e: DateTimeException) { throw DateTimeParseException("Text '$t' could not be parsed: ${e.message}", t.toString(), 0) }
        }
    }
}

class Duration private constructor(val seconds: Long, val nano: Int) : Comparable<Duration> {
    fun toMillis(): Long = seconds * 1000 + nano / 1_000_000
    fun toNanos(): Long = seconds * 1_000_000_000 + nano
    fun toSeconds(): Long = seconds
    fun toMinutes(): Long = seconds.floorDiv(60L).let { if (seconds < 0) seconds / 60 else it }
    fun toHours(): Long = seconds / 3600
    fun toDays(): Long = seconds / DAY
    fun negated(): Duration = ofNanosOf(-seconds, -nano.toLong())
    fun plus(o: Duration): Duration = ofNanosOf(seconds + o.seconds, nano.toLong() + o.nano)
    val isNegative get() = seconds < 0
    val isZero get() = seconds == 0L && nano == 0
    override fun compareTo(other: Duration) = compareValuesBy(this, other, { it.seconds }, { it.nano })
    override fun equals(other: Any?) = other is Duration && other.seconds == seconds && other.nano == nano
    override fun hashCode() = seconds.hashCode() * 31 + nano
    override fun toString(): String {
        if (isZero) return "PT0S"
        val h = seconds / 3600; val m = seconds % 3600 / 60; val s = seconds % 60
        return buildString {
            append("PT"); if (h != 0L) append("${h}H"); if (m != 0L) append("${m}M")
            if (s != 0L || nano != 0) { append(s); if (nano != 0) append("." + nano.toString().padStart(9, '0').trimEnd('0')); append('S') }
        }
    }
    companion object {
        val ZERO = Duration(0, 0)
        private fun ofNanosOf(s: Long, n: Long) = Duration(s + n.floorDiv(1_000_000_000L), n.mod(1_000_000_000L).toInt())
        fun ofMillis(ms: Long) = Duration(ms.floorDiv(1000L), (ms.mod(1000L) * 1_000_000).toInt())
        fun ofNanos(n: Long) = ofNanosOf(0, n)
        fun ofSeconds(s: Long) = Duration(s, 0)
        fun ofMinutes(m: Long) = Duration(m * 60, 0)
        fun ofHours(h: Long) = Duration(h * 3600, 0)
        fun ofDays(d: Long) = Duration(d * DAY, 0)
        fun between(a: Instant, b: Instant) = ofNanosOf(b.epochSecond - a.epochSecond, (b.nano - a.nano).toLong())
    }
}

enum class DayOfWeek {
    MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY;
    val value get() = ordinal + 1
}

open class ZoneId internal constructor(val id: String) {
    internal open fun offsetAt(epochSec: Long): Int = Host.zoneOffset(id, epochSec) ?: 0
    override fun toString() = id
    override fun equals(other: Any?) = other is ZoneId && other.id == id
    override fun hashCode() = id.hashCode()
    companion object {
        fun systemDefault(): ZoneId = of(Host.zoneId())
        fun of(id: String): ZoneId {
            if (id == "Z") return ZoneOffset.UTC
            if (id == "UTC" || id == "GMT") return object : ZoneId(id) { override fun offsetAt(epochSec: Long) = 0 }
            if (id.startsWith("+") || id.startsWith("-")) return ZoneOffset.of(id)
            Host.zoneOffset(id, 0) ?: throw DateTimeException("Unknown time-zone ID: $id")
            return ZoneId(id)
        }
    }
}

class ZoneOffset private constructor(val totalSeconds: Int) : ZoneId(name(totalSeconds)) {
    override fun offsetAt(epochSec: Long) = totalSeconds
    companion object {
        val UTC = ZoneOffset(0)
        private fun name(s: Int): String { if (s == 0) return "Z"; val a = kotlin.math.abs(s); return (if (s < 0) "-" else "+") + two(a / 3600) + ":" + two(a / 60 % 60) }
        fun ofHours(h: Int) = ZoneOffset(h * 3600)
        fun ofTotalSeconds(s: Int) = ZoneOffset(s)
        fun of(t: String): ZoneOffset {
            if (t == "Z") return UTC
            val d = t.drop(1).filter { it.isDigit() }.padEnd(6, '0')
            val s = d.substring(0, 2).toInt() * 3600 + d.substring(2, 4).toInt() * 60 + d.substring(4, 6).toInt()
            if (s > 18 * 3600) throw DateTimeException("Zone offset not in valid range")
            return ZoneOffset(if (t[0] == '-') -s else s)
        }
    }
}

class LocalDate private constructor(val year: Int, val monthValue: Int, val dayOfMonth: Int) : Comparable<LocalDate> {
    fun toEpochDay(): Long {
        val y = (if (monthValue <= 2) year - 1 else year).toLong(); val era = y.floorDiv(400L); val yoe = y - era * 400
        val doy = (153 * (monthValue + (if (monthValue > 2) -3 else 9)) + 2) / 5 + dayOfMonth - 1
        return era * 146097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719468
    }
    val dayOfWeek: DayOfWeek get() = DayOfWeek.entries[(toEpochDay() + 3).mod(7L).toInt()]
    val dayOfYear: Int get() = (toEpochDay() - of(year, 1, 1).toEpochDay()).toInt() + 1
    val isLeapYear get() = leap(year)
    fun lengthOfMonth() = length(year, monthValue)
    fun plusDays(d: Long) = ofEpochDay(toEpochDay() + d)
    fun minusDays(d: Long) = plusDays(-d)
    fun plusWeeks(w: Long) = plusDays(w * 7)
    fun minusWeeks(w: Long) = plusDays(-w * 7)
    fun plusMonths(m: Long): LocalDate {
        val t = year * 12L + (monthValue - 1) + m; val y = t.floorDiv(12L).toInt(); val mo = t.mod(12L).toInt() + 1
        return LocalDate(y, mo, minOf(dayOfMonth, length(y, mo)))
    }
    fun minusMonths(m: Long) = plusMonths(-m)
    fun plusYears(y: Long) = plusMonths(y * 12)
    fun minusYears(y: Long) = plusMonths(-y * 12)
    fun withDayOfMonth(d: Int) = of(year, monthValue, d)
    fun withDayOfYear(d: Int) = of(year, 1, 1).plusDays(d - 1L)
    fun with(d: DayOfWeek) = plusDays((d.ordinal - dayOfWeek.ordinal).toLong())
    fun atStartOfDay(z: ZoneId) = LocalDateTime(this, LocalTime.MIDNIGHT).atZone(z)
    fun atTime(h: Int, m: Int) = LocalDateTime(this, LocalTime.of(h, m))
    fun atTime(t: LocalTime) = LocalDateTime(this, t)
    fun isBefore(o: LocalDate) = this < o
    fun isAfter(o: LocalDate) = this > o
    fun format(f: DateTimeFormatter) = f.format(this)
    override fun compareTo(other: LocalDate) = toEpochDay().compareTo(other.toEpochDay())
    override fun equals(other: Any?) = other is LocalDate && compareTo(other) == 0
    override fun hashCode() = toEpochDay().hashCode()
    override fun toString() = (if (year in 0..9999) year.toString().padStart(4, '0') else if (year > 9999) "+$year" else "-" + (-year).toString().padStart(4, '0')) + "-" + two(monthValue) + "-" + two(dayOfMonth)
    companion object {
        val EPOCH get() = of(1970, 1, 1)
        private fun leap(y: Int) = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
        internal fun length(y: Int, m: Int) = when (m) { 2 -> if (leap(y)) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }
        fun of(y: Int, m: Int, d: Int): LocalDate {
            if (m !in 1..12) throw DateTimeException("Invalid value for MonthOfYear: $m")
            if (d < 1 || d > length(y, m)) throw DateTimeException("Invalid date $y-$m-$d")
            return LocalDate(y, m, d)
        }
        fun ofEpochDay(n: Long): LocalDate {
            val z = n + 719468; val era = z.floorDiv(146097L); val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365; val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153; val d = (doy - (153 * mp + 2) / 5 + 1).toInt(); val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
            return LocalDate((yoe + era * 400 + if (m <= 2) 1 else 0).toInt(), m, d)
        }
        fun parse(t: CharSequence): LocalDate {
            val m = Regex("""(\d{4})-(\d\d)-(\d\d)""").matchEntire(t) ?: throw DateTimeParseException("Text '$t' could not be parsed", t.toString(), 0)
            val (y, mo, d) = m.destructured
            return try { of(y.toInt(), mo.toInt(), d.toInt()) } catch (e: DateTimeException) { throw DateTimeParseException("Text '$t' could not be parsed: ${e.message}", t.toString(), 0) }
        }
        fun now(): LocalDate = now(ZoneId.systemDefault())
        fun now(z: ZoneId): LocalDate = Instant.now().atZone(z).toLocalDate()
    }
}

class LocalTime private constructor(val hour: Int, val minute: Int, val second: Int, val nano: Int) : Comparable<LocalTime> {
    fun toSecondOfDay() = hour * 3600 + minute * 60 + second
    override fun compareTo(other: LocalTime) = compareValuesBy(this, other, { it.toSecondOfDay() }, { it.nano })
    override fun equals(other: Any?) = other is LocalTime && compareTo(other) == 0
    override fun hashCode() = toSecondOfDay()
    override fun toString() = two(hour) + ":" + two(minute) + if (second != 0) ":" + two(second) else ""
    companion object {
        val MIDNIGHT = LocalTime(0, 0, 0, 0)
        fun of(h: Int, m: Int, s: Int = 0, n: Int = 0): LocalTime {
            if (h !in 0..23 || m !in 0..59 || s !in 0..59) throw DateTimeException("Invalid time $h:$m:$s")
            return LocalTime(h, m, s, n)
        }
    }
}

class LocalDateTime(private val date: LocalDate, private val time: LocalTime) {
    companion object { fun parse(t: String): LocalDateTime { val (d, c) = t.split('T'); val p = c.split(':').map { it.toInt() }; return LocalDateTime(LocalDate.parse(d), LocalTime.of(p[0], p[1], p.getOrElse(2) { 0 })) } }
    fun toLocalDate() = date
    fun toLocalTime() = time
    fun atZone(z: ZoneId): ZonedDateTime {
        // The offset in force before a change wins in a gap or an overlap, as java.time has it.
        val local = date.toEpochDay() * DAY + time.toSecondOfDay()
        val early = z.offsetAt(local - z.offsetAt(local) - 7200); val a = local - early
        val sec = if (z.offsetAt(a) == early) a else { val late = z.offsetAt(a); val b = local - late; if (z.offsetAt(b) == late) b else a }
        return ZonedDateTime.at(sec, time.nano, z)
    }
}

class ZonedDateTime private constructor(private val epochSec: Long, val nano: Int, val zone: ZoneId, private val offsetSec: Int) {
    private val local = epochSec + offsetSec
    private val sod = local.mod(DAY).toInt()
    val offset: ZoneOffset get() = ZoneOffset.ofTotalSeconds(offsetSec)
    fun toLocalDate(): LocalDate = LocalDate.ofEpochDay(local.floorDiv(DAY))
    fun toLocalTime(): LocalTime = LocalTime.of(hour, minute, second, nano)
    fun toInstant(): Instant = Instant.ofEpochSecond(epochSec, nano.toLong())
    fun toEpochSecond(): Long = epochSec
    val year get() = toLocalDate().year
    val monthValue get() = toLocalDate().monthValue
    val dayOfMonth get() = toLocalDate().dayOfMonth
    val dayOfWeek get() = toLocalDate().dayOfWeek
    val hour get() = sod / 3600
    val minute get() = sod / 60 % 60
    val second get() = sod % 60
    fun get(f: IsoFields.Field): Int = f.of(toLocalDate())
    fun format(f: DateTimeFormatter) = f.format(this)
    companion object { fun of(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int, n: Int, z: ZoneId) = LocalDateTime(LocalDate.of(y, mo, d), LocalTime.of(h, mi, s, n)).atZone(z)
        fun at(sec: Long, nano: Int, z: ZoneId) = ZonedDateTime(sec, nano, z, z.offsetAt(sec)) }
}
typealias OffsetDateTime = ZonedDateTime

class YearMonth private constructor(val year: Int, val monthValue: Int) : Comparable<YearMonth> {
    fun plusMonths(n: Long): YearMonth { val t = year * 12L + monthValue - 1 + n; return YearMonth(t.floorDiv(12L).toInt(), t.mod(12L).toInt() + 1) }
    fun minusMonths(n: Long) = plusMonths(-n)
    fun atDay(d: Int) = LocalDate.of(year, monthValue, d)
    fun lengthOfMonth() = LocalDate.length(year, monthValue)
    override fun compareTo(other: YearMonth) = compareValuesBy(this, other, { it.year }, { it.monthValue })
    override fun equals(other: Any?) = other is YearMonth && compareTo(other) == 0
    override fun hashCode() = year * 12 + monthValue
    override fun toString() = year.toString().padStart(4, '0') + "-" + two(monthValue)
    companion object {
        fun of(y: Int, m: Int) = YearMonth(y, m)
        fun from(d: LocalDate) = YearMonth(d.year, d.monthValue)
        fun from(d: ZonedDateTime) = from(d.toLocalDate())
        fun now(): YearMonth = from(LocalDate.now())
        fun now(z: ZoneId): YearMonth = from(LocalDate.now(z))
        fun parse(t: String): YearMonth { val (y, m) = t.split('-'); return YearMonth(y.toInt(), m.toInt()) }
    }
}
