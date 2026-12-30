// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.loop

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import dev.fonebrew.data.BackgroundJobs
import dev.fonebrew.data.LoopStore
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.loop.GraphRunResult
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopEvery
import dev.fonebrew.domain.loop.LoopPurpose
import dev.fonebrew.domain.loop.LoopSchedule
import dev.fonebrew.domain.loop.LoopTiming
import dev.fonebrew.service.JobIds
import dev.fonebrew.service.LoopJobService
import dev.fonebrew.ui.loops.LoopAsk
import dev.fonebrew.ui.loops.LoopRunner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/**
 * Loops that start at a time the owner set. Android's job scheduler wakes the app about then; which minute
 * is up to Android. A run stays on this phone unless a spending limit was set for it, and a step that
 * reaches anything else waits for a yes.
 *
 * In a copy of everything the list comes back switched off, or two phones would both run it.
 */
class LoopsByThemselves(context: Context, private val loops: LoopStore, private val jobs: BackgroundJobs, private val runner: () -> LoopRunner) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("loops_by_themselves", Context.MODE_PRIVATE)
    private val _kept = MutableStateFlow(read())
    val kept: StateFlow<List<LoopTiming>> = _kept.asStateFlow()
    /** Set while this process is running one, so a start left over from another process can be told apart. */
    private var mine: String? = null

    fun of(loopId: String): LoopTiming? = _kept.value.firstOrNull { it.loopId == loopId }

    /** Turns that went by before [since] don't count. */
    fun set(t: LoopTiming, since: Long = System.currentTimeMillis()) { put(t.copy(handled = since)); schedule() }

    fun switch(loopId: String, on: Boolean) { of(loopId)?.let { set(it.copy(on = on)) } }

    /** Adds what a copy brought, all of it switched off. Only loops that have no time here yet may be in [list]. */
    fun bringIn(list: List<LoopTiming>) { if (list.isNotEmpty()) write(_kept.value + list.map { it.copy(on = false, startedAt = 0) }) }

    /** Every limit in money, changed by [to]. A loop whose limit is taken off is switched off with it, or it could spend without one. */
    fun changeLimits(to: (Long) -> Long?) {
        if (_kept.value.none { it.spendLimitMinor != null }) return
        write(_kept.value.map { t ->
            val limit = t.spendLimitMinor ?: return@map t
            to(limit)?.let { t.copy(spendLimitMinor = it) } ?: LoopSchedule.limitTakenOff(t)
        })
        schedule()
    }

    fun remove(loopId: String) { write(_kept.value.filterNot { it.loopId == loopId }); schedule() }

    /** Puts right what a closed app left behind and asks Android for the next wake. Call it when the app opens. */
    fun resume() {
        putRight()
        schedule()
    }

    private fun putRight() = LoopSchedule.leftOver(_kept.value, mine, zone()).forEach(::put)

    /**
     * Android took the wake back, and may close the app before [look] gets to its end. So the next turn is asked
     * for now, whatever becomes of the run under way.
     */
    fun cutShort() = schedule(notBefore = System.currentTimeMillis() + LoopSchedule.AGAIN_MS)

    private fun schedule(soonest: Long? = null, notBefore: Long = 0) {
        val android = app.getSystemService(JobScheduler::class.java) ?: return
        val now = System.currentTimeMillis()
        val next = soonest ?: LoopSchedule.wake(_kept.value, now, zone(), maxOf(now, notBefore))
        if (next == null) { android.cancel(JobIds.LOOPS); return }
        val wait = (next - now).coerceAtLeast(0)
        android.schedule(
            JobInfo.Builder(JobIds.LOOPS, ComponentName(app, LoopJobService::class.java)).setMinimumLatency(wait).setOverrideDeadline(wait + SLACK_MS).build(),
        )
    }

    /** Runs what is due, one after another, and asks Android for the next wake. */
    suspend fun look() {
        var later = false
        putRight()
        try {
            while (true) {
                val now = System.currentTimeMillis()
                val (t, due) = _kept.value.filter { it.startedAt == 0L }.firstNotNullOfOrNull { t -> LoopSchedule.due(t, now, zone())?.let { t to it } } ?: break
                if (LoopSchedule.tooLate(due, now)) { put(LoopSchedule.missed(t, due, zone(), busy = keptWaiting.remove(t.loopId))); continue }
                if (runner().busy) { keptWaiting += t.loopId; later = true; break }
                keptWaiting -= t.loopId
                run(t, due)
            }
        } finally {
            schedule(if (later) System.currentTimeMillis() + LoopSchedule.AGAIN_MS else null)
        }
    }

    /** Loops whose time came while another one was at work. */
    private val keptWaiting = HashSet<String>()

    private suspend fun run(t: LoopTiming, due: Long) {
        val loop = loops.get(t.loopId)
        val graph = loop?.bpmnXml?.let { runCatching { BpmnArchive.read(it) }.getOrNull() }
        if (loop == null || graph == null) { put(LoopSchedule.ended(t.copy(handled = due, on = false), System.currentTimeMillis(), "The loop isn't there any more.", went = false)); return }
        val ask = LoopAsk(
            owner = loop.id, loopId = loop.id, name = loop.name, graph = graph,
            objective = LoopPurpose.of(graph, t),
            params = t.params, budget = t.spendLimitMinor?.let { LoopBudget(maxSpendMinor = it) }, attended = false,
        )
        put(LoopSchedule.started(t, due, System.currentTimeMillis()))
        mine = t.loopId
        var how = "It couldn't start." to false
        try {
            val no = runner().refusal(ask)
            if (no != null) {
                how = no to false
                // Said as a job that failed, so the owner hears of it when the app is off screen.
                jobs.finish(jobs.start(loop.name, "loop"), failed = true)
            } else {
                val end = CompletableDeferred<GraphRunResult?>()
                if (runner().start(ask) { end.complete(it) }) how = end.await().let { r -> runner().said?.takeIf { r == null }?.let { it to false } ?: LoopSchedule.outcome(r) }
            }
        } finally {
            mine = null
            of(t.loopId)?.let { put(LoopSchedule.ended(it, System.currentTimeMillis(), how.first, how.second)) }
        }
    }

    private fun zone() = ZoneId.systemDefault()
    private fun put(t: LoopTiming) = write(_kept.value.map { if (it.loopId == t.loopId) t else it }.let { l -> if (l.any { it.loopId == t.loopId }) l else l + t })

    private fun write(list: List<LoopTiming>) {
        _kept.value = list
        prefs.edit().putString(KEY, encode(list)).apply()
    }

    private fun read(): List<LoopTiming> = runCatching { decode(prefs.getString(KEY, null) ?: "[]") }.getOrDefault(emptyList())

    companion object {
        private const val KEY = "kept"
        /** Android may wait this long past the time to do several things in one wake. It refuses anything under 15 minutes. */
        private const val SLACK_MS = 20L * 60 * 1000

        fun encode(list: List<LoopTiming>): String = JSONArray().also { a ->
            for (t in list) a.put(
                JSONObject().put("loop", t.loopId).put("name", t.name).put("every", t.every.name).put("hour", t.hour).put("minute", t.minute).put("from", t.from)
                    .put("on", t.on).put("params", JSONObject().also { p -> t.params.forEach { (k, v) -> p.put(k, v) } }).put("spend", t.spendLimitMinor ?: -1L).put("purpose", t.purpose)
                    .put("handled", t.handled).put("startedAt", t.startedAt).put("lastAt", t.lastAt).put("outcome", t.outcome ?: "").put("went", t.went),
            )
        }.toString()

        fun decode(json: String): List<LoopTiming> {
            val a = JSONArray(json)
            return (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val every = LoopEvery.entries.firstOrNull { it.name == o.optString("every") } ?: return@mapNotNull null
                val p = o.optJSONObject("params") ?: JSONObject()
                LoopTiming(
                    o.getString("loop"), o.optString("name"), every, o.optInt("hour"), o.optInt("minute"), o.optLong("from"), o.optBoolean("on"),
                    p.keys().asSequence().associateWith { p.getString(it) }, o.optLong("spend", -1L).takeIf { it >= 0 },
                    o.optLong("handled"), o.optLong("startedAt"), o.optLong("lastAt"), o.optString("outcome").ifEmpty { null }, o.optBoolean("went", true),
                    purpose = o.optString("purpose"),
                )
            }
        }
    }
}
