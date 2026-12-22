package dev.fonebrew.domain.backup

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How often a copy of everything is saved without being asked. */
enum class CopyEvery(val hours: Long) { DAY(24), WEEK(24 * 7) }

/**
 * Copies that save themselves: how often, into which folder, and how the last one went.
 * [made] is the ones this phone put there, newest first, so that only those are ever cleared away.
 */
data class CopiesKept(
    val every: CopyEvery? = null,
    val folder: String = "",
    val folderName: String = "",
    val lastAt: Long = 0,
    val failedAt: Long = 0,
    val failure: String? = null,
    val made: List<String> = emptyList(),
)

object CopySchedule {
    /** How many of its own copies it leaves in the folder. */
    const val KEEP = 3
    /** Android runs these when it suits the battery, so one that comes a little early still counts. */
    private const val EARLY_MS = 3L * 60 * 60 * 1000

    fun due(k: CopiesKept, now: Long): Boolean {
        val every = k.every ?: return false
        // A clock that was set back must not hold copies up until it catches up again.
        return k.folder.isNotEmpty() && (k.lastAt > now || now - k.lastAt >= every.hours * 60 * 60 * 1000 - EARLY_MS)
    }

    fun saved(k: CopiesKept, file: String, now: Long): CopiesKept =
        k.copy(lastAt = now, failedAt = 0, failure = null, made = (listOf(file) + (k.made - file)).take(KEEP))

    /** The older ones that make way for [file]. */
    fun makesWay(k: CopiesKept, file: String): List<String> = (listOf(file) + (k.made - file)).drop(KEEP)

    fun failed(k: CopiesKept, why: String, now: Long): CopiesKept = k.copy(failedAt = now, failure = why)

    fun fileName(on: LocalDate): String = "Fonebrew $on, saved by itself.zip"

    /** Where things stand, in a sentence or two. */
    fun line(k: CopiesKept, zone: ZoneId): String? {
        if (k.every == null) return null
        val last = if (k.lastAt == 0L) "None saved yet." else "Last saved ${at(k.lastAt, zone)}."
        return if (k.failure == null) last else "The try ${at(k.failedAt, zone)} didn't work: ${k.failure} $last"
    }

    private fun at(ms: Long, zone: ZoneId): String = "on " + AT.format(Instant.ofEpochMilli(ms).atZone(zone))

    private val AT = DateTimeFormatter.ofPattern("d MMM 'at' HH:mm", Locale.ENGLISH)
}
