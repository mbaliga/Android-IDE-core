// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class LoopEvery(val label: String) { ONCE("Once"), DAY("Every day"), WORKDAY("Weekdays"), WEEK("Every week") }

/** A loop that starts by itself. There is one of these for a loop at most, under the loop's own id. */
data class LoopTiming(
    val loopId: String,
    val name: String,
    val every: LoopEvery,
    val hour: Int,
    val minute: Int,
    /** The first day it may run, as days since 1970. A weekly one keeps to this day of the week. */
    val from: Long,
    val on: Boolean = true,
    val params: Map<String, String> = emptyMap(),
    /** The most each run may spend on a cloud model. Without one it stays on this phone. */
    val spendLimitMinor: Long? = null,
    /** The last time it was due and was dealt with, whether it ran or not. */
    val handled: Long = 0,
    /** When the run under way began; 0 when none is. */
    val startedAt: Long = 0,
    val lastAt: Long = 0,
    val outcome: String? = null,
    val went: Boolean = true,
    /** What it is to do, for a loop that doesn't say so itself. */
    val purpose: String = "",
)

/** What a loop is for. Every model step reads it first, so a loop with one can't do without. */
object LoopPurpose {
    /** Where a saved loop keeps it, on its start. */
    const val KEY = "objective"

    /** What [graph] says it is for itself. */
    fun of(graph: BpmnGraph): String = graph.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext?.get(KEY).orEmpty()

    /** For a run that starts by itself: the loop's own, or else the one kept with its time. */
    fun of(graph: BpmnGraph, t: LoopTiming): String = of(graph).ifBlank { t.purpose }

    fun missing(graph: BpmnGraph, purpose: String): Boolean = purpose.isBlank() && LoopSpending.modelSteps(graph).isNotEmpty()

    /** Why it can't run without one. */
    fun refusal(graph: BpmnGraph, purpose: String): String? = if (missing(graph, purpose)) "It doesn't say yet what it is for. Its steps would have nothing to go by." else null
}

object LoopSchedule {
    /** Android can wake the app late. Later than this and the turn is skipped, so a morning loop doesn't run at night. */
    const val LATEST_MS = 6L * 60 * 60 * 1000
    /** How long to leave between two tries while another loop is at work. */
    const val AGAIN_MS = 15L * 60 * 1000

    /** Without its limit it has no leave to spend, so it stops running by itself until it gets a new one. */
    fun limitTakenOff(t: LoopTiming): LoopTiming =
        t.copy(on = false, spendLimitMinor = null, lastAt = 0, outcome = dev.fonebrew.domain.cost.CurrencyChange.LOOP_STOPPED, went = true)

    /** The first time it is due after [after], or null when there is none. */
    fun next(t: LoopTiming, after: Long, zone: ZoneId): Long? {
        if (!t.on) return null
        val first = LocalDate.ofEpochDay(t.from)
        var day = maxOf(first, Instant.ofEpochMilli(after).atZone(zone).toLocalDate())
        if (t.every == LoopEvery.ONCE) return at(first, t, zone).takeIf { it > after }
        repeat(9) {
            val fits = when (t.every) {
                LoopEvery.WORKDAY -> day.dayOfWeek != DayOfWeek.SATURDAY && day.dayOfWeek != DayOfWeek.SUNDAY
                LoopEvery.WEEK -> day.dayOfWeek == first.dayOfWeek
                else -> true
            }
            if (fits) at(day, t, zone).takeIf { it > after }?.let { return it }
            day = day.plusDays(1)
        }
        return null
    }

    /** The time it was last due up to [now] and hasn't been dealt with, or null. */
    fun due(t: LoopTiming, now: Long, zone: ZoneId): Long? {
        // Looking further back than the latest it may start finds nothing but turns that were missed.
        var found: Long? = null
        var after = maxOf(t.handled, now - 8 * DAY_MS)
        while (true) { val n = next(t, after, zone)?.takeIf { it <= now } ?: return found; found = n; after = n }
    }

    /** When Android should next wake the app for any of [all], or null. One that is due already is looked at right away, but never before [notBefore]. */
    fun wake(all: List<LoopTiming>, now: Long, zone: ZoneId, notBefore: Long = now): Long? =
        all.mapNotNull { t -> if (t.startedAt == 0L && due(t, now, zone) != null) now else next(t, now, zone) }.minOrNull()?.let { maxOf(it, notBefore) }

    /** Of [all], those with a run left over from an app that Android closed, put right. [mine] is the one this app is running. */
    fun leftOver(all: List<LoopTiming>, mine: String?, zone: ZoneId): List<LoopTiming> = all.filter { it.startedAt > 0 && it.loopId != mine }.map { cutOff(it, zone) }

    /** "7:30", "07.30", "730" or "7" as an hour and a minute, or null. */
    fun time(text: String): Pair<Int, Int>? {
        val m = Regex("(\\d{1,2})(?:[:. ]?(\\d{2}))?").matchEntire(text.trim()) ?: return null
        val hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
        return (hour to minute).takeIf { hour < 24 && minute < 60 }
    }

    fun tooLate(due: Long, now: Long): Boolean = now - due > LATEST_MS

    fun started(t: LoopTiming, due: Long, now: Long): LoopTiming = t.copy(handled = due, startedAt = now, outcome = null)

    fun ended(t: LoopTiming, now: Long, outcome: String, went: Boolean): LoopTiming =
        t.copy(startedAt = 0, lastAt = now, outcome = outcome, went = went, on = t.on && t.every != LoopEvery.ONCE)

    fun missed(t: LoopTiming, due: Long, zone: ZoneId, busy: Boolean = false): LoopTiming =
        t.copy(handled = due, outcome = "Missed ${say(due, zone)}: " + if (busy) "another loop was still running, or waited for you." else "this phone was off or Fonebrew was asleep.", went = false, on = t.on && t.every != LoopEvery.ONCE)

    /** After Android closed the app in the middle of a run there is nothing left of it but its beginning. */
    fun cutOff(t: LoopTiming, zone: ZoneId): LoopTiming =
        ended(t, t.startedAt, "The run ${say(t.startedAt, zone)} was cut off when Android closed Fonebrew.", went = false)

    fun outcome(result: GraphRunResult?): Pair<String, Boolean> = when {
        result == null -> "It stopped with an error." to false
        result.reachedEnd -> "Finished." to true
        result.stoppedBecause == "budget:spend" -> "Stopped at its spending limit." to false
        result.stoppedBecause == StepPricing.UNKNOWN_STOP_REASON -> "Stopped: its cloud model has no price, so the limit couldn't be kept." to false
        result.stoppedBecause.startsWith(GraphRunner.OFF_COURSE) -> "Stopped: ${result.stoppedBecause.removePrefix(GraphRunner.OFF_COURSE).trim()}." to false
        result.stoppedBecause.startsWith(GraphRunner.REFUSED) -> "Stopped: you said no to ${result.stoppedBecause.removePrefix(GraphRunner.REFUSED).trim()}." to false
        result.stoppedBecause.startsWith(GraphRunner.KEPT_HERE) -> "Stopped: what ${result.stoppedBecause.removePrefix(GraphRunner.KEPT_HERE).trim()} gave back may hold a key or a password, and nobody was there to say whether the cloud may read it." to false
        result.stoppedBecause == "cancelled" -> "It was stopped." to false
        result.stoppedBecause.startsWith("missing params:") -> "Not run: it still needs ${result.stoppedBecause.removePrefix("missing params:").trim()}. Open its time and fill that in." to false
        result.stoppedBecause.startsWith("tool error") -> ("Stopped: a step failed" + result.stoppedBecause.substringAfter(": ", "").substringAfter(": ").take(160).trimEnd('.').let { if (it.isEmpty()) "." else ". $it." }) to false
        result.stoppedBecause.startsWith("budget:") || result.stoppedBecause.startsWith("hit step cap") -> "Stopped at a limit you set for it." to false
        else -> "Stopped before the end." to false
    }

    /** "Every day at 07:30", "Once, 24 Dec at 18:00". */
    fun line(t: LoopTiming): String {
        val time = TIME.format(LocalTime.of(t.hour, t.minute))
        val day = LocalDate.ofEpochDay(t.from)
        return when (t.every) {
            LoopEvery.ONCE -> "Once, ${DAY.format(day)} at $time"
            LoopEvery.WEEK -> "Every ${WEEKDAY.format(day)} at $time"
            else -> "${t.every.label} at $time"
        }
    }

    /** What happened last and what comes next. */
    fun state(t: LoopTiming, now: Long, zone: ZoneId): String {
        if (t.startedAt > 0) return "Running now"
        val last = t.outcome?.let { if (t.lastAt > 0 && !it.startsWith("The run") && !it.startsWith("Missed")) "$it Last run ${say(t.lastAt, zone)}." else it }
        val next = next(t, now, zone)?.let { "Next ${say(it, zone)}." } ?: if (t.on) null else "Off."
        return listOfNotNull(next, last).joinToString(" ").ifEmpty { "Nothing more to run." }
    }

    private fun at(day: LocalDate, t: LoopTiming, zone: ZoneId): Long = day.atTime(t.hour, t.minute).atZone(zone).toInstant().toEpochMilli()
    private fun say(ms: Long, zone: ZoneId): String = "on " + AT.format(Instant.ofEpochMilli(ms).atZone(zone))

    private const val DAY_MS = 24L * 60 * 60 * 1000
    private val AT = DateTimeFormatter.ofPattern("d MMM 'at' HH:mm", Locale.ENGLISH)
    private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
}
