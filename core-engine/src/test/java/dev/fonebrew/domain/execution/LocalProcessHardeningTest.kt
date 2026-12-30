package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.ExecutionBudget
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionHandle
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.contracts.execution.ExecutionRequest
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.OperationClass
import dev.fonebrew.contracts.execution.ReconnectTokenHandle
import dev.fonebrew.contracts.execution.SessionReauthorization
import dev.fonebrew.contracts.execution.TerminationCause
import dev.fonebrew.contracts.execution.TypedOperation
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The audit's local-execution defects, each reproduced against a real process. */
class LocalProcessHardeningTest {
    @Before fun hasShell() = assumeTrue(File("/bin/sh").canExecute())

    private fun req(command: String, args: List<String> = emptyList(), dir: File? = null, wall: Long? = null, maxOut: Long? = null, env: Map<String, String> = emptyMap()): ExecutionRequest =
        RunRequestFactory.build(RunTarget.Local, command, "grant_l").let {
            it.copy(
                operation = TypedOperation(OperationClass.ONE_SHOT_COMMAND, command, args, dir?.path),
                budget = ExecutionBudget(SessionReauthorization(3600, false), wallClockSeconds = wall, maxOutputBytes = maxOut),
                environment = dev.fonebrew.contracts.execution.RequestEnvironment(env),
            )
        }

    private fun go(p: LocalProcessExecutionProvider, r: ExecutionRequest): ExecutionHandle = runBlocking { p.start(p.prepare(r)) }
    private fun finish(p: LocalProcessExecutionProvider, h: ExecutionHandle, ms: Long = 30_000): Pair<List<ExecutionEvent>, ExecutionReceipt> = runBlocking {
        val ev = withTimeout(ms) { p.observe(h).toList() }; ev to ev.filterIsInstance<ExecutionEvent.ReceiptReady>().single().receipt
    }

    @Test fun `a process that prints far more than a pipe holds finishes - output is drained while it runs`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh")
        val h = go(p, req("i=0; while [ \$i -lt 100000 ]; do echo \"line \$i yyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyy\"; i=\$((i+1)); done"))
        val (_, r) = finish(p, h, 60_000)
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        assertTrue("the end of the output is what the receipt keeps", r.logs.excerpt!!.contains("line 99999"))
        assertTrue(r.logs.excerpt!!.length <= 4096 && r.logs.excerpt!!.contains("omitted"))
    }

    @Test fun `arguments are argv - hostile text arrives unchanged and nothing is evaluated`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh")
        val arg = "x; echo pwned \$(id) `id` 'a' \"b\"\nsecond"
        val (events, r) = finish(p, go(p, req("printf", listOf("%s", arg))))
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        assertEquals(arg, events.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text })
    }

    @Test fun `a lone command string is the user's own shell line - pipes work, and stdin is closed so readers do not hang`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh")
        val (events, r) = finish(p, go(p, req("echo a b c | tr ' ' '\\n' | wc -l; cat; echo after-cat")), 10_000)
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        val out = events.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text }
        assertTrue(out, out.contains("3") && out.contains("after-cat"))
    }

    @Test fun `cancel is confirmed by the observed exit and the receipt says USER_CANCELLED`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh"); val h = go(p, req("sleep 60"))
        Thread.sleep(300)
        val c = runBlocking { p.cancel(h, CancelMode.COOPERATIVE) }
        assertEquals(ExecutionState.CANCELLED, c.resultingState)
        val (_, r) = finish(p, h)
        assertEquals(ExecutionExitState.CANCELLED, r.exitState); assertEquals(TerminationCause.USER_CANCELLED, r.terminationCause)
        assertEquals("cancelling twice reports it already finished", false, runBlocking { p.cancel(h, CancelMode.FORCEFUL) }.accepted)
    }

    @Test fun `a command that ignores TERM is escalated to KILL on a cooperative cancel`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh"); val h = go(p, req("trap '' TERM; while :; do sleep 1; done"))
        Thread.sleep(300)
        val t0 = System.currentTimeMillis()
        val c = runBlocking { p.cancel(h, CancelMode.COOPERATIVE) }
        assertTrue("stopped within a few seconds", System.currentTimeMillis() - t0 < 10_000)
        assertEquals(ExecutionState.CANCELLED, c.resultingState)
    }

    @Test fun `a wall-clock overrun is stopped and ends FAILED_SAFE with the limit in the reason`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh")
        val (events, r) = finish(p, go(p, req("sleep 60", wall = 1)), 20_000)
        assertEquals(ExecutionExitState.FAILED_SAFE, r.exitState)
        assertTrue(events.filterIsInstance<ExecutionEvent.StateChanged>().last().reason!!.contains("1 second limit"))
    }

    @Test fun `exceeding the output limit stops the command`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh")
        val (events, r) = finish(p, go(p, req("yes some-output-line", maxOut = 20_000)), 20_000)
        assertEquals(ExecutionExitState.FAILED_SAFE, r.exitState)
        assertTrue(events.filterIsInstance<ExecutionEvent.StateChanged>().last().reason!!.contains("output limit"))
    }

    @Test fun `the working directory must exist and stay inside the allowed roots even through a symlink`() {
        val root = Files.createTempDirectory("lp-root").toFile(); val outside = Files.createTempDirectory("lp-out").toFile()
        val p = LocalProcessExecutionProvider(shell = "/bin/sh", allowedRoots = listOf(root))
        File(root, "sub").mkdirs()
        val (events, _) = finish(p, go(p, req("pwd", dir = File(root, "sub"))))
        assertTrue(events.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text }.trim().endsWith("sub"))
        for (bad in listOf(outside, File(root, "missing"), File(root, "sub/../../")) ) try { runBlocking { p.prepare(req("pwd", dir = bad)) }; fail("accepted $bad") } catch (_: IllegalArgumentException) {}
        try { Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath()); try { runBlocking { p.prepare(req("pwd", dir = File(root, "link"))) }; fail("symlink escape accepted") } catch (_: IllegalArgumentException) {} } catch (_: Exception) {}
    }

    @Test fun `environment is passed through and bad variable names are refused`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh")
        val (events, _) = finish(p, go(p, req("printf %s \"\$FB_X\"", env = mapOf("FB_X" to "v a l"))))
        assertEquals("v a l", events.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text })
        try { runBlocking { p.prepare(req("true", env = mapOf("A;B" to "v"))) }; fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun `observe after the run finished still delivers the receipt, and reconnect reports the CURRENT state`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh"); val h = go(p, req("echo quick"))
        Thread.sleep(1500)                                                    // nobody was observing while it ran
        val (_, r) = finish(p, h, 5_000); assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        val back = runBlocking { p.reconnect(ReconnectTokenHandle(h.reconnectToken!!.token)) }!!
        assertEquals("not the RUNNING state the handle was issued with", ExecutionState.SUCCEEDED_UNVERIFIED, back.state)
    }

    @Test fun `a run observed only after it finished still delivers what it printed`() {
        // Regression: observe() used to emit just the receipt for a finished run, so a fast command attached late
        // looked like it printed nothing. The first observe waits for the run to end, so the second one is
        // guaranteed to be a LATE observer of a finished run, whatever the scheduler does.
        val p = LocalProcessExecutionProvider(shell = "/bin/sh")
        val h = go(p, req("printf %s \"\$FB_X\"", env = mapOf("FB_X" to "v a l")))
        finish(p, h, 10_000)
        val (late, receipt) = finish(p, h, 5_000)
        assertEquals("v a l", late.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text })
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, receipt.exitState)
        assertEquals(1, late.filterIsInstance<ExecutionEvent.ReceiptReady>().size)
    }

    @Test fun `after an app restart a run that was in flight is UNKNOWN - never success or failure - and a finished one keeps its result`() {
        val journal = MemoryRunJournal()
        val before = LocalProcessExecutionProvider(shell = "/bin/sh", journal = journal)
        val running = go(before, req("sleep 30")); val done = go(before, req("echo ok")); finish(before, done)
        val fresh = LocalProcessExecutionProvider(shell = "/bin/sh", journal = journal)       // the app process was recreated
        val a = runBlocking { fresh.reconnect(ReconnectTokenHandle(running.reconnectToken!!.token)) }!!
        assertEquals(ExecutionState.TARGET_STATE_UNKNOWN, a.state); assertTrue(a.stateReason!!.contains("restarted"))
        val b = runBlocking { fresh.reconnect(ReconnectTokenHandle(done.reconnectToken!!.token)) }!!
        assertEquals(ExecutionState.SUCCEEDED_UNVERIFIED, b.state)
        assertEquals(null, runBlocking { fresh.reconnect(ReconnectTokenHandle("rt_unknown")) })
        runBlocking { before.cancel(running, CancelMode.FORCEFUL) }
    }

    @Test fun `a run is not reported finished until its final state is durable in the journal`() {
        // Regression: the receipt used to be published before the journal was written, so an observer that saw it
        // could reconnect through a fresh provider and find the run still "in flight" (reported as restarted/unknown).
        val reached = java.util.concurrent.CountDownLatch(1); val release = java.util.concurrent.CountDownLatch(1)
        val inner = MemoryRunJournal()
        val gated = object : RunJournal by inner {
            override fun put(entry: RunJournalEntry) {
                if (entry.finalState != null) { reached.countDown(); release.await(10, java.util.concurrent.TimeUnit.SECONDS) }
                inner.put(entry)
            }
        }
        val p = LocalProcessExecutionProvider(shell = "/bin/sh", journal = gated)
        val h = go(p, req("echo ok"))
        assertTrue("the run concluded", reached.await(10, java.util.concurrent.TimeUnit.SECONDS))
        val seen = java.util.concurrent.atomic.AtomicBoolean(false)
        val observer = Thread { runCatching { finish(p, h, 10_000) }; seen.set(true) }.also { it.start() }
        Thread.sleep(400)
        assertFalse("an observer was told the run finished before the journal held its result", seen.get())
        release.countDown(); observer.join(10_000)
        assertTrue(seen.get())
        val fresh = LocalProcessExecutionProvider(shell = "/bin/sh", journal = inner)
        val back = runBlocking { fresh.reconnect(ReconnectTokenHandle(h.reconnectToken!!.token)) }!!
        assertEquals(ExecutionState.SUCCEEDED_UNVERIFIED, back.state)
    }

    @Test fun `the default shell is the Android one when it exists`() {
        val d = LocalProcessExecutionProvider.defaultShell()
        assertTrue(d == "/system/bin/sh" || File(d).canExecute())
        assertNotNull(LocalProcessExecutionProvider().descriptor.capabilityManifest.limits["shell"])
    }

    // ---- a script starts others, and those must not outlive it

    private val dir = Files.createTempDirectory("lp-tree").toFile()
    private val loops = listOf("inner", "back", "orphan")
    private fun beats(name: String) = File(dir, name).let { if (it.isFile) it.length() else 0L }
    /** Runs `sh script`, which has a loop of its own going, one in the background and one that has lost its parent. */
    private fun busyScript(p: LocalProcessExecutionProvider, extra: String = "", wall: Long? = null, maxOut: Long? = null): ExecutionHandle {
        fun loop(f: String) = "while :; do printf x >> $f; sleep 0.05; done"
        File(dir, "inner.sh").writeText("$extra\n${loop("inner")}\n")
        File(dir, "script.sh").writeText("echo started\n(${loop("back")}) &\n( (${loop("orphan")}) & )\nsh inner.sh && echo never\n")
        loops.forEach { File(dir, it).delete() }
        val h = go(p, req("true && sh script.sh", dir = dir, wall = wall, maxOut = maxOut))
        val until = System.currentTimeMillis() + 10_000
        while (loops.any { beats(it) < 2 } && System.currentTimeMillis() < until) Thread.sleep(20)
        assertTrue("all three are at work", loops.all { beats(it) >= 2 })
        return h
    }
    private fun nothingLeft() { val was = loops.map(::beats); Thread.sleep(400); assertEquals("nothing is left running", was, loops.map(::beats)) }

    @Test fun `Stop ends what a script had started before it says so`() {
        for (mode in CancelMode.entries) {
            val p = LocalProcessExecutionProvider(shell = "/bin/sh"); val h = busyScript(p)
            assertEquals(ExecutionState.CANCELLED, runBlocking { p.cancel(h, mode) }.resultingState)
            nothingLeft()
            val (events, r) = finish(p, h)
            assertEquals(ExecutionExitState.CANCELLED, r.exitState)
            assertTrue("its own number is no part of the output", events.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text }.startsWith("started\n"))
        }
    }

    @Test fun `one in there that won't be asked is ended all the same`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh"); val h = busyScript(p, extra = "trap '' TERM")
        assertEquals(ExecutionState.CANCELLED, runBlocking { p.cancel(h, CancelMode.COOPERATIVE) }.resultingState)
        nothingLeft()
    }

    @Test fun `the time limit ends what a script had started`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh"); val h = busyScript(p, wall = 2)
        val (_, r) = finish(p, h, 20_000)
        nothingLeft(); assertEquals(ExecutionExitState.FAILED_SAFE, r.exitState)
    }

    @Test fun `the output limit ends what a script had started`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh"); val h = busyScript(p, extra = "(sleep 0.5; yes a line) &", maxOut = 20_000)
        val (events, r) = finish(p, h, 20_000)
        nothingLeft(); assertEquals(ExecutionExitState.FAILED_SAFE, r.exitState)
        assertTrue(events.filterIsInstance<ExecutionEvent.StateChanged>().last().reason!!.contains("output limit"))
        assertTrue("what comes after the limit isn't kept", events.filterIsInstance<ExecutionEvent.OutputChunk>().sumOf { it.text.length } < 40_000)
    }

    @Test fun `what could not be ended is said, and never called stopped`() {
        val p = LocalProcessExecutionProvider(shell = "/bin/sh", endAll = { all, gently -> all!!.end(gently = gently); false }); val h = go(p, req("echo hello; sleep 60"))
        Thread.sleep(300)
        assertEquals(ExecutionState.TARGET_STATE_UNKNOWN, runBlocking { p.cancel(h, CancelMode.COOPERATIVE) }.resultingState)
        val (events, r) = finish(p, h)
        assertEquals(ExecutionExitState.TARGET_STATE_UNKNOWN, r.exitState); assertEquals(TerminationCause.USER_CANCELLED, r.terminationCause)
        assertTrue(r.logs.excerpt, r.logs.excerpt!!.startsWith("hello\n") && r.logs.excerpt!!.endsWith("\n[a part of it couldn't be ended and may still be running]"))
        assertTrue(events.filterIsInstance<ExecutionEvent.StateChanged>().last().reason!!.endsWith("couldn't be ended and may still be running"))
    }

    @Test fun `a number that belongs to nobody of ours any more is left alone, and nothing seen is not nothing left`() {
        val proc = Files.createTempDirectory("proc").toFile()
        fun put(pid: Int, parent: Int, began: Int, state: String = "S", env: String = "") = File(proc, "$pid").let {
            it.mkdirs(); File(it, "stat").writeText("$pid (a ) name) $state $parent " + "0 ".repeat(17) + "$began 0\n"); File(it, "environ").writeText(env)
        }
        put(1, 0, 1); put(10, 1, 5); put(11, 10, 6); put(12, 11, 7); put(13, 1, 8, env = "A=b\u0000RUN=x\u0000"); put(14, 10, 9, state = "Z"); put(20, 1, 5, env = "RUN=xy")
        val t = ProcessTree(10, "/bin/sh", "RUN=x", proc)
        assertEquals(setOf(10, 11, 12, 13), t.running().toSet())
        put(10, 1, 99)                       // it ended, and somebody else has its number now
        File(proc, "11").deleteRecursively() // 12 has lost its parent, and is still known
        put(12, 1, 7)
        assertEquals(setOf(12, 13), t.running().toSet())
        assertFalse(ProcessTree(777, "/bin/sh", null, proc).end())
    }
}
