// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.domain.format.LocaleFormat
import java.util.Locale

internal fun gb(bytes: Long): String = "%.1f GB".format(bytes / 1_000_000_000.0)

internal fun ago(millis: Long): String = LocaleFormat.relativeOrAbsolute(millis, System.currentTimeMillis(), java.time.ZoneId.systemDefault(), Locale.getDefault())

/** The heading a chat stands under in the list. */
internal fun ageGroup(millis: Long, now: Long = System.currentTimeMillis()): String {
    val zone = java.time.ZoneId.systemDefault()
    val days = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay() - java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()
    return when { days <= 0L -> "Today"; days == 1L -> "Yesterday"; days < 7 -> "This week"; days < 31 -> "This month"; else -> "Earlier" }
}

internal fun count(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

/** Money typed by a person, in hundredths; null when it can't be read. */
internal object MoneyText {
    fun toMinor(text: String): Long? {
        val t = text.trim().replace(',', '.')
        if (!Regex("[0-9]{0,9}(\\.[0-9]{0,2})?").matches(t) || t.none { it.isDigit() }) return null
        val whole = t.substringBefore('.').ifEmpty { "0" }.toLong(); val part = t.substringAfter('.', "").padEnd(2, '0').toLong()
        return whole * 100 + part
    }
    fun of(minor: Long?): String = minor?.let { if (it % 100 == 0L) "${it / 100}" else "${it / 100}.${(it % 100).toString().padStart(2, '0').trimEnd('0')}" }.orEmpty()
}

/** runCatching that lets a stop through. */
internal suspend fun <T> kept(body: suspend () -> T): Result<T> = try { Result.success(body()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
