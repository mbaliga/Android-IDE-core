// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundHoldTest {
    /** Android as far as this matters: starts are delivered later, and stopping before one has been shown closes the app. */
    private class Android(private val hold: ForegroundHold, var refuses: Boolean = false) {
        private var given = 0
        private var delivered = 0
        var up = false; private set
        val ask: () -> Boolean = { if (refuses) false else { given++; true } }
        val stop: () -> Unit = { check(delivered == given) { "Android closes the app" }; up = false }

        fun deliver() {
            while (delivered < given) {
                delivered++
                val id = delivered
                up = true // startForeground
                if (hold.shown() && id == given) up = false // stopSelf(id) does nothing when a newer start waits
            }
        }
    }

    private val hold = ForegroundHold()
    private val android = Android(hold)

    @Test fun `work that is over before Android gets there doesn't stop the service too soon`() {
        hold.start("download", android.ask)
        hold.stop("download", android.stop) // would throw
        android.deliver()
        assertFalse(android.up)
    }

    @Test fun `ordinary work is stopped by whoever ends it`() {
        hold.start("download", android.ask); android.deliver(); assertTrue(android.up)
        hold.stop("download", android.stop); assertFalse(android.up)
    }

    @Test fun `it stays until the last one lets go`() {
        hold.start("chat", android.ask); hold.start("loop", android.ask); android.deliver()
        hold.stop("chat", android.stop); assertTrue(android.up)
        hold.stop("loop", android.stop); assertFalse(android.up)
    }

    @Test fun `failing and trying again at once keeps the service for the second try`() {
        hold.start("download", android.ask); hold.stop("download", android.stop)
        hold.start("download", android.ask)
        android.deliver(); assertTrue(android.up)
        hold.stop("download", android.stop); assertFalse(android.up)
    }

    @Test fun `failing again and again before Android gets there ends with no service`() {
        repeat(5) { hold.start("download", android.ask); hold.stop("download", android.stop) }
        android.deliver(); assertFalse(android.up)
    }

    @Test fun `a start that Android refuses isn't waited for`() {
        android.refuses = true
        hold.start("chat", android.ask)
        android.refuses = false
        hold.start("loop", android.ask); android.deliver()
        hold.stop("loop", android.stop); assertTrue(android.up)
        hold.stop("chat", android.stop); assertFalse(android.up)
    }

    @Test fun `after Android stopped it, only work that goes on gets it back`() {
        var asked = 0
        hold.again { asked++; true }; assertEquals(0, asked)
        hold.start("chat", android.ask); android.deliver()
        hold.again { asked++; android.ask() }; assertEquals(1, asked)
        hold.stop("chat", android.stop); android.deliver(); assertFalse(android.up)
    }
}
