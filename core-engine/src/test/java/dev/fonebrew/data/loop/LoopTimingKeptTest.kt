// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.loop

import dev.fonebrew.domain.loop.LoopEvery
import dev.fonebrew.domain.loop.LoopTiming
import org.junit.Assert.assertEquals
import org.junit.Test

class LoopTimingKeptTest {
    @Test fun `what a loop is to do is kept with its time, and a time kept before there was any still reads`() {
        val t = LoopTiming("l", "Morning", LoopEvery.WEEK, 7, 30, 20_000, params = mapOf("city" to "Pune"), spendLimitMinor = 50, handled = 1, outcome = "Finished.", purpose = "Say what is new")
        assertEquals(listOf(t), LoopsByThemselves.decode(LoopsByThemselves.encode(listOf(t))))
        val old = """[{"loop":"l","name":"Morning","every":"DAY","hour":7,"minute":30,"from":20000,"on":true}]"""
        assertEquals("", LoopsByThemselves.decode(old).single().purpose)
    }
}
