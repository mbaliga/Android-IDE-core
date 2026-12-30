package dev.fonebrew.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadResumeTest {

    @Test
    fun planWithoutPartAsksForTheWholeFile() {
        val plan = DownloadResume.plan(0)
        assertNull(plan.rangeHeader)
        assertFalse(plan.resuming)
    }

    @Test
    fun planWithPartAsksForTheRemainder() {
        val plan = DownloadResume.plan(1_234)
        assertEquals("bytes=1234-", plan.rangeHeader)
        assertTrue(plan.resuming)
    }

    @Test
    fun honoredRangeAppendsAtPartSize() {
        val o = DownloadResume.interpret(206, "bytes 1234-9999/10000", 1_234)
        assertEquals(1_234, o.startAt)
        assertFalse(o.alreadyComplete)
        assertNull(o.error)
    }

    @Test
    fun mismatchedRangeStartRestartsClean() {
        val o = DownloadResume.interpret(206, "bytes 500-9999/10000", 1_234)
        assertEquals(0, o.startAt)
        assertNull(o.error)
    }

    @Test
    fun missingContentRangeOn206RestartsClean() {
        assertEquals(0, DownloadResume.interpret(206, null, 1_234).startAt)
    }

    @Test
    fun fullBodyResponseRestartsClean() {
        val o = DownloadResume.interpret(200, null, 1_234)
        assertEquals(0, o.startAt)
        assertNull(o.error)
    }

    @Test
    fun unsatisfiableRangeWithMatchingTotalIsComplete() {
        val o = DownloadResume.interpret(416, "bytes */1234", 1_234)
        assertTrue(o.alreadyComplete)
        assertNull(o.error)
    }

    @Test
    fun unsatisfiableRangeOtherwiseRestartsClean() {
        // Smaller or larger than what is here, or not said: the answer's body is an error page either way.
        for (range in listOf("bytes */99999", "bytes */1000", "bytes */*", null)) {
            val o = DownloadResume.interpret(416, range, 1_234)
            assertFalse(o.alreadyComplete)
            assertTrue("$range must not be written down as the file", o.askAgain)
            assertEquals(0, o.startAt)
            assertNull(o.error)
        }
    }

    @Test
    fun refusingTheWholeFileIsAnErrorAndNotAskedForever() {
        val o = DownloadResume.interpret(416, null, 0)
        assertFalse(o.askAgain)
        assertTrue(o.error!!, "416" in o.error!!)
    }

    @Test
    fun onlyAWholeFileCountsAsFinished() {
        assertNull(DownloadResume.problem(10, 10, "application/octet-stream"))
        assertNull(DownloadResume.problem(10, -1, null))
        assertTrue("web page" in DownloadResume.problem(10, 10, "text/html; charset=utf-8")!!)
        assertTrue("before its end" in DownloadResume.problem(9, 10, null)!!)
        assertTrue("empty" in DownloadResume.problem(0, 0, null)!!)
    }

    @Test
    fun httpErrorsSurfaceAndKeepThePart() {
        val o = DownloadResume.interpret(503, null, 1_234)
        assertEquals("That site has a problem of its own (503). Try again later.", o.error)
    }
}
