// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class LoopScheduleTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(text: String, z: ZoneId = zone) = LocalDateTime.parse(text).atZone(z).toInstant().toEpochMilli()
    /** 22 December 2026 is a Tuesday. */
    private fun timing(every: LoopEvery, from: String = "2026-12-22") = LoopTiming("l", "Morning", every, 8, 30, LocalDate.parse(from).toEpochDay(), handled = at("2026-12-22T07:00"))

    @Test fun `each kind of repeat finds its next time`() {
        val after = at("2026-12-25T09:00") // a Friday, after the time
        assertEquals(at("2026-12-26T08:30"), LoopSchedule.next(timing(LoopEvery.DAY), after, zone))
        assertEquals(at("2026-12-28T08:30"), LoopSchedule.next(timing(LoopEvery.WORKDAY), after, zone))
        assertEquals(at("2026-12-29T08:30"), LoopSchedule.next(timing(LoopEvery.WEEK), after, zone))
        assertNull(LoopSchedule.next(timing(LoopEvery.ONCE), after, zone))
        assertEquals(at("2026-12-22T08:30"), LoopSchedule.next(timing(LoopEvery.ONCE), at("2026-12-22T08:00"), zone))
        assertNull(LoopSchedule.next(timing(LoopEvery.DAY).copy(on = false), after, zone))
    }

    @Test fun `it keeps to the clock on the wall when the clocks change`() {
        val london = ZoneId.of("Europe/London") // summer time began on 28 March 2027
        val t = timing(LoopEvery.DAY)
        assertEquals(at("2027-03-28T08:30", london), LoopSchedule.next(t, at("2027-03-27T08:30", london), london))
    }

    @Test fun `it is due once, and the latest turn stands for the ones that were missed`() {
        val t = timing(LoopEvery.DAY)
        assertNull(LoopSchedule.due(t, at("2026-12-22T08:29"), zone))
        val late = at("2026-12-24T09:10")
        val due = LoopSchedule.due(t, late, zone)!!
        assertEquals(at("2026-12-24T08:30"), due)
        assertFalse(LoopSchedule.tooLate(due, late))
        assertNull(LoopSchedule.due(LoopSchedule.started(t, due, late), late, zone))
        assertTrue(LoopSchedule.tooLate(due, at("2026-12-24T14:31")))
    }

    @Test fun `once means once`() {
        val t = timing(LoopEvery.ONCE)
        val due = LoopSchedule.due(t, at("2026-12-22T08:40"), zone)!!
        val done = LoopSchedule.ended(LoopSchedule.started(t, due, due), due, "Finished.", true)
        assertFalse(done.on)
        assertEquals("Off. Finished. Last run on 22 Dec at 08:30.", LoopSchedule.state(done, due, zone))
        assertFalse(LoopSchedule.missed(t, due, zone).on)
    }

    @Test fun `it says when it runs and how it went`() {
        assertEquals("Every Tuesday at 08:30", LoopSchedule.line(timing(LoopEvery.WEEK)))
        assertEquals("Once, 22 Dec at 08:30", LoopSchedule.line(timing(LoopEvery.ONCE)))
        assertEquals("Weekdays at 08:30", LoopSchedule.line(timing(LoopEvery.WORKDAY)))
        val now = at("2026-12-23T10:00")
        val cut = LoopSchedule.cutOff(timing(LoopEvery.DAY).copy(startedAt = at("2026-12-23T08:41")), zone)
        assertEquals(0, cut.startedAt)
        assertEquals("Next on 24 Dec at 08:30. The run on 23 Dec at 08:41 was cut off when Android closed Fonebrew.", LoopSchedule.state(cut, now, zone))
        assertEquals("Stopped at its spending limit." to false, LoopSchedule.outcome(GraphRunResult(emptyList(), "budget:spend", false)))
        assertEquals("Finished." to true, LoopSchedule.outcome(GraphRunResult(emptyList(), "reached end", true)))
    }

    @Test fun `times are read the ways people write them`() {
        assertEquals(7 to 30, LoopSchedule.time("7:30")); assertEquals(7 to 5, LoopSchedule.time(" 07.05"))
        assertEquals(19 to 30, LoopSchedule.time("1930")); assertEquals(7 to 0, LoopSchedule.time("7"))
        listOf("", "25:00", "7:60", "7:5", "noon").forEach { assertNull(it, LoopSchedule.time(it)) }
    }

    @Test fun `a run that Android cuts short still has a next turn`() {
        val now = at("2026-12-23T08:40")
        val running = LoopSchedule.started(timing(LoopEvery.DAY), at("2026-12-23T08:30"), at("2026-12-23T08:31"))
        assertEquals(at("2026-12-24T08:30"), LoopSchedule.wake(listOf(running), now, zone, notBefore = now + LoopSchedule.AGAIN_MS))
        // Another loop is due as well: it gets its turn, though not while Android wants the phone.
        val due = timing(LoopEvery.DAY).copy(loopId = "m", handled = at("2026-12-22T09:00"))
        assertEquals(now + LoopSchedule.AGAIN_MS, LoopSchedule.wake(listOf(running, due), now, zone, notBefore = now + LoopSchedule.AGAIN_MS))
        assertEquals(now, LoopSchedule.wake(listOf(due), now, zone))
        assertNull(LoopSchedule.wake(listOf(due.copy(on = false)), now, zone))
        // The app is started again for that turn, and nothing of the last one is in the way.
        val right = LoopSchedule.leftOver(listOf(running, due), mine = null, zone = zone).single()
        assertEquals(at("2026-12-24T08:30"), LoopSchedule.due(right, at("2026-12-24T08:35"), zone))
        assertTrue(right.outcome!!, "cut off" in right.outcome!!)
        assertTrue(LoopSchedule.leftOver(listOf(running), mine = running.loopId, zone = zone).isEmpty())
    }

    @Test fun `why a run by itself stopped is said, and what is missing by name`() {
        fun said(why: String) = LoopSchedule.outcome(GraphRunResult(emptyList(), why, reachedEnd = false)).first
        assertTrue(said("missing params: city").contains("city"))
        assertEquals("Stopped: a step failed. The page took too long.", said("tool error: web_read: The page took too long."))
        assertTrue(said("budget:steps").contains("limit"))
    }

    @Test fun `a loop is for what it says itself, or else for what was written with its time`() {
        fun graph(objective: String?, withStep: Boolean = true) = BpmnGraph(
            "g", nodes = listOfNotNull(BpmnNode("start", BpmnNodeKind.START_EVENT, ext = objective?.let { mapOf(LoopPurpose.KEY to it) }.orEmpty()), BpmnNode("a", BpmnNodeKind.TASK).takeIf { withStep }),
        )
        val t = timing(LoopEvery.DAY).copy(purpose = "Say what is new")
        assertEquals("Sum it up", LoopPurpose.of(graph("Sum it up"), t)); assertEquals("Say what is new", LoopPurpose.of(graph(null), t)); assertEquals("Say what is new", LoopPurpose.of(graph(" "), t))
        assertNull(LoopPurpose.refusal(graph(null), "Say what is new"))
        assertEquals("It doesn't say yet what it is for. Its steps would have nothing to go by.", LoopPurpose.refusal(graph(null), LoopPurpose.of(graph(null), timing(LoopEvery.DAY))))
        assertNull("one that asks no model needs none", LoopPurpose.refusal(graph(null, withStep = false), ""))
    }

    @Test fun `a run that stopped because nobody could be asked about a key says so`() {
        val (said, went) = LoopSchedule.outcome(GraphRunResult(emptyList(), "${GraphRunner.KEPT_HERE} Look it up", reachedEnd = false))
        assertEquals("Stopped: what Look it up gave back may hold a key or a password, and nobody was there to say whether the cloud may read it.", said); assertFalse(went)
    }
}
