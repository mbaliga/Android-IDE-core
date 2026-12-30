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

    @Test
    fun theRestIsWantedOnlyOfTheVeryFileThatWasBegun() {
        val from = DownloadResume.Origin("https://a/m.gguf", "\"v1\"")
        assertEquals(DownloadResume.Plan("bytes=10-", "\"v1\""), DownloadResume.plan(10, from, "https://a/m.gguf"))
        assertTrue(DownloadResume.plan(10, from, "https://b/m.gguf").startOver)
        // Begun by an older version, which kept no mark: it goes on as it did then.
        assertEquals(DownloadResume.Plan("bytes=10-"), DownloadResume.plan(10, null, "https://a/m.gguf"))
        assertEquals(DownloadResume.Plan(null), DownloadResume.plan(0, from, "https://b/m.gguf"))
        assertEquals(from, DownloadResume.Origin.decode(from.encode()))
        assertEquals(from.copy(mark = null), DownloadResume.Origin.decode(from.copy(mark = null).encode()))
        assertNull(DownloadResume.Origin.decode("")); assertNull(DownloadResume.Origin.decode("a\nb\nc"))
    }

    @Test
    fun aMarkIsOnlyOneThatPromisesTheSameBytes() {
        val date = "Wed, 21 Oct 2026 07:28:00 GMT"
        assertEquals("\"abc\"", DownloadResume.Origin.mark("\"abc\"", date))
        assertEquals(date, DownloadResume.Origin.mark("W/\"abc\"", date))
        assertNull(DownloadResume.Origin.mark(null, null))
    }

    @Test
    fun aServerThatGoesOnWithAnotherFileIsCaught() {
        val from = DownloadResume.Origin("u", "\"v1\"")
        assertTrue(DownloadResume.changed(206, from, "\"v2\"", null)); assertTrue(DownloadResume.changed(416, from, "\"v2\"", null))
        assertFalse(DownloadResume.changed(206, from, "\"v1\"", "x")); assertFalse(DownloadResume.changed(206, from, null, null))
        assertFalse("the whole new file comes with it", DownloadResume.changed(200, from, "\"v2\"", null))
        assertTrue(DownloadResume.changed(206, DownloadResume.Origin("u", "Mon"), "\"v2\"", "Tue")); assertFalse(DownloadResume.changed(206, null, "\"v2\"", null))
    }

    @Test
    fun anotherPartOfTheFileIsNeverWrittenDownAsItsBeginning() {
        assertTrue(DownloadResume.interpret(206, "bytes 500-9999/10000", 1_234).askAgain)
        assertFalse(DownloadResume.interpret(206, "bytes 0-9999/10000", 1_234).askAgain)
        assertFalse("asked for all of it and not again and again", DownloadResume.interpret(206, null, 0).askAgain)
    }

    @Test fun `the fingerprint is taken from the header that has one, and nothing else is mistaken for it`() {
        val sha = "a".repeat(64)
        assertEquals(sha, DownloadResume.fingerprint(listOf(null, "\"$sha\"")))
        assertEquals(null, DownloadResume.fingerprint(listOf("\"d41d8cd98f00b204e9800998ecf8427e\"", null)))
    }
}
