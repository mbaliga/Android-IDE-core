// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class TroubleTest {
    @Test fun everyAnswerSaysWhatToDoAndKeepsItsNumber() {
        for (code in listOf(302, 400, 401, 402, 403, 404, 408, 409, 413, 418, 422, 429, 500, 503)) {
            val s = Trouble.answered("GitHub", code)
            assertTrue(s, "($code)" in s && "GitHub" in s && s.endsWith("."))
            assertFalse(s, "HTTP" in s)
        }
        assertEquals("GitHub has nothing there (404). Check the name and the address. It said: Not Found.", Trouble.answered("GitHub", 404, "Not Found"))
    }

    @Test fun aServersOwnReasonIsFoundAndItsCodeIsNot() {
        assertEquals("Bad key", Trouble.reasonIn("""{"error":{"message":"Bad key","type":"x"}}"""))
        assertEquals("Not Found", Trouble.reasonIn("""{"message":"Not Found","status":"404"}"""))
        assertEquals("quota is used up", Trouble.reasonIn("""[{"error":{"message":"quota\nis used up"}}]"""))
        assertEquals("prompt is empty", Trouble.reasonIn("""{"name":"bad_request","errors":["prompt is empty"]}"""))
        assertEquals("no", Trouble.reasonIn("""{"error":"no"}"""))
        for (none in listOf(null, "", "<html>502</html>", "{}", "[]")) assertNull(Trouble.reasonIn(none))
    }

    @Test fun whatTheNetworkThrowsIsPutInWords() {
        val o = "It didn't work."
        assertTrue("couldn't be reached" in Trouble.of(UnknownHostException("Unable to resolve host \"x\": No address associated with hostname"), o))
        assertTrue("Nothing answered" in Trouble.of(ConnectException("Failed to connect to /1.2.3.4:443"), o))
        assertTrue("in time" in Trouble.of(SocketTimeoutException("timeout"), o))
        assertTrue("wasn't safe" in Trouble.of(SSLHandshakeException("Trust anchor for certification path not found."), o))
        assertTrue("lost" in Trouble.of(IOException("unexpected end of stream on https://x"), o))
        assertTrue("https" in Trouble.of(IOException("CLEARTEXT communication to x not permitted by network security policy"), o))
        assertTrue("full" in Trouble.of(IOException("write failed: ENOSPC (No space left on device)"), o))
        assertTrue("memory" in Trouble.of(OutOfMemoryError("Failed to allocate"), o))
        assertEquals(o, Trouble.of(IllegalStateException("java.lang.NullPointerException: Attempt to invoke virtual method."), o))
        assertEquals(o, Trouble.of(null, o))
        assertEquals("That didn't work. Try again.", Trouble.words("council failed"))
    }

    @Test fun aFullPhoneIsKnownByWhatSitsUnderneath() {
        assertTrue(Trouble.isFull(RuntimeException(IOException("write failed: ENOSPC (No space left on device)"))))
        assertTrue(Trouble.isFull(IllegalStateException("database or disk is full (code 13 SQLITE_FULL)")))
        assertFalse(Trouble.isFull(IOException("timeout"))); assertFalse(Trouble.isFull(null))
    }

    @Test fun wordsAlreadyMeantForAPersonStayAsTheyAre() {
        val s = "This chat has used what you allowed it."
        assertEquals(s, Trouble.of(IllegalStateException(s), "x"))
        assertEquals(s, Trouble.words(s))
        // A name somebody gave may start small.
        for (own in listOf("notes.pdf couldn't be read.", "my server didn't answer. Try again.")) assertEquals(own, Trouble.words(own))
        val once = runCatching { reaching { throw UnknownHostException("x") } }.exceptionOrNull()!!
        assertTrue(once is IOException && "couldn't be reached" in once.message!!)
        assertEquals(once.message, Trouble.of(once, "x"))
    }
}
