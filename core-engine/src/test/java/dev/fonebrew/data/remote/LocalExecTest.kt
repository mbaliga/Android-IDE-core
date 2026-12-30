// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalExecTest {
    @get:Rule val tmp = TemporaryFolder()
    @Before fun setUp() = assumeTrue(File("/bin/sh").canExecute())

    private fun run(command: String, seconds: Long = 20) = runBlocking { LocalExec.run(command, tmp.root, seconds, "/bin/sh") }
    private fun beats() = File(tmp.root, "beat").let { if (it.isFile) it.length() else 0L }
    /** Two processes deep, holding the output open, and each still at work until something ends it. */
    private val stubborn = "(while :; do printf x >> beat; sleep 0.05; done) & (sleep 60) & echo started; wait"

    @Test fun `it says what the command printed and nothing of its own`() {
        assertEquals("one\ntwo\n", run("echo one; echo two >&2"))
        assertEquals("it's \"\$HOME\"\n", run("printf '%s\\n' \"it's \\\"\\\$HOME\\\"\""))
        assertEquals("", run("true"))
    }

    @Test fun `stopping ends the command and all it started, at once`() = runBlocking {
        val job = launch(Dispatchers.Default) { LocalExec.run(stubborn, tmp.root, 60, "/bin/sh") }
        while (beats() < 3) delay(20)
        val from = System.currentTimeMillis()
        job.cancelAndJoin()
        assertTrue("took ${System.currentTimeMillis() - from} ms", System.currentTimeMillis() - from < 5_000)
        val was = beats(); delay(400)
        assertEquals("nothing is left running", was, beats())
    }

    @Test fun `one that goes on too long is ended the same way, with what it had said`() {
        val from = System.currentTimeMillis()
        val out = run(stubborn, seconds = 1)
        assertTrue(out, out.startsWith("started\n") && out.endsWith("[stopped after 1s]"))
        assertTrue(System.currentTimeMillis() - from < 6_000)
        val was = beats(); Thread.sleep(400)
        assertEquals(was, beats())
    }

    @Test fun `output without end is cut and does not fill the memory`() {
        val out = run("yes | head -c 300000")
        assertTrue(out.length < 21_000 && out.endsWith("[truncated, 300000 chars total]"))
    }
}
