package dev.fonebrew.domain.runtime.termux

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import java.util.Random

/** The job protocol against a real POSIX shell: the scripts are not mocked. */
class TermuxJobRunnerTest {
    private lateinit var root: File
    private lateinit var transport: ShTermuxTransport
    private lateinit var runner: TermuxJobRunner

    @Before fun setUp() {
        assumeTrue("needs /bin/sh", File("/bin/sh").canExecute())
        root = Files.createTempDirectory("termuxjobs").toFile()
        transport = ShTermuxTransport(root)
        File(root, "home").mkdirs()
        runner = TermuxJobRunner(transport, jobsRoot = File(root, "jobs").path, home = File(root, "home").path)
    }
    @After fun tearDown() { if (::root.isInitialized) root.deleteRecursively() }

    private fun newJob(spec: TermuxJobSpec): String = TermuxCorrelation.newId().also {
        // tests run in a temp dir, not in Termux home
        val r = runBlocking { runner.launch(it, spec) }
        assertTrue("launch: $r", r is TermuxJobRunner.LaunchOutcome.Launched)
    }

    private data class Drained(val state: JobState, val exit: Int?, val out: ByteArray, val err: ByteArray, val polls: Int)

    private fun drain(id: String, timeoutMs: Long = 20_000): Drained = runBlocking {
        val out = java.io.ByteArrayOutputStream(); val err = java.io.ByteArrayOutputStream()
        var polls = 0; val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val o = runner.poll(id, out.size().toLong(), err.size().toLong())
            polls++
            val p = (o as PollOutcome.Polled).poll
            out.write(p.outChunk); err.write(p.errChunk)
            val caughtUp = out.size() >= p.outSize && err.size() >= p.errSize
            if ((p.state == JobState.EXITED || p.state == JobState.LOST) && caughtUp) return@runBlocking Drained(p.state, p.exitCode, out.toByteArray(), err.toByteArray(), polls)
            delay(20)
        }
        fail("job did not finish"); error("unreachable")
    }

    private fun withHome(block: () -> Unit) = block()

    // The observer is the shell's own printf builtin on purpose: an external printf is not
    // portable under `--` (newer coreutils implementations treat it as end-of-options and drop it).
    @Test fun `hostile arguments reach the program byte for byte`() = withHome {
        val nasty = listOf(
            "plain", "with space", "tab\there", "new\nline", "two\n\nlines\n", "\$HOME", "\${PREFIX}/bin", "\$(echo pwned)", "`echo pwned`",
            "it's", "\"double\"", "'; echo pwned; '", "a;b&c|d", "*", "?", "[a-z]", "~", "~root", "-n", "--", "-e", "\\n", "§", "\$\$",
            "@ARGV@", "@DIR@", "@ENV@", "unicode: 漢字 😀 é", "!history", "a b  c", "  lead", "trail  ", "=", "x=y", "#comment", "{a,b}",
        )
        val rnd = Random(7)
        val random = (1..60).map { String(CharArray(1 + rnd.nextInt(24)) { "\$'\"`\\ \t;&|<>(){}*?[]#~!%^=+,:/@§abc01".random(kotlin.random.Random(rnd.nextLong())) }) }
        for (arg in nasty + random) {
            val id = newJob(TermuxJobSpec(listOf("sh", "-c", "printf %s \"\$1\"", "sh", arg), workDir = null))
            val d = drain(id)
            assertEquals("exit for <$arg>", 0, d.exit)
            assertEquals("arg <$arg> must arrive unchanged", arg, String(d.out, Charsets.UTF_8))
            assertEquals("no side effect for <$arg>", "", String(d.err))
        }
        assertFalse("nothing was evaluated", File("pwned").exists())
    }

    @Test fun `environment values are data and names are validated`() = withHome {
        val id = newJob(TermuxJobSpec(listOf("sh", "-c", "printf '%s|%s' \"\$FB_A\" \"\$FB_B\""), workDir = null, env = mapOf("FB_A" to "x y\$(echo pwned)", "FB_B" to "it's \"q\"\n")))
        assertEquals("x y\$(echo pwned)|it's \"q\"\n", String(drain(id).out))
        for (bad in listOf("1A", "A-B", "A B", "A;B", "", "A=B")) {
            try { TermuxJobRunner.jobScript("/d", TermuxJobSpec(listOf("true"), null, env = mapOf(bad to "v"))); fail("accepted <$bad>") } catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun `a shell line the user typed runs as a line, exit codes pass through, stderr stays separate`() = withHome {
        val id = newJob(TermuxJobSpec(listOf("echo out; echo err >&2; exit 7"), workDir = null, shellLine = true))
        val d = drain(id)
        assertEquals(JobState.EXITED, d.state); assertEquals(7, d.exit)
        assertEquals("out\n", String(d.out)); assertEquals("err\n", String(d.err))
    }

    @Test fun `output far larger than any pipe buffer is captured whole without a deadlock`() = withHome {
        val id = newJob(TermuxJobSpec(listOf("sh", "-c", "i=0; while [ \$i -lt 40000 ]; do echo line-\$i-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx; i=\$((i+1)); done"), workDir = null))
        val d = drain(id, 60_000)
        assertEquals(0, d.exit)
        val lines = String(d.out).lines().filter { it.isNotEmpty() }
        assertEquals(40000, lines.size)
        assertEquals("line-39999-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx", lines.last())
        assertTrue("took several chunked polls (${d.polls})", d.polls > 5)
    }

    @Test fun `live output is readable while the job is still running`() = withHome {
        val id = newJob(TermuxJobSpec(listOf("sh", "-c", "echo first; sleep 3; echo second"), workDir = null))
        var sawFirstWhileRunning = false
        runBlocking {
            val end = System.currentTimeMillis() + 10_000
            while (System.currentTimeMillis() < end) {
                val p = (runner.poll(id, 0, 0) as PollOutcome.Polled).poll
                if (p.state == JobState.RUNNING && String(p.outChunk).contains("first")) { sawFirstWhileRunning = true; break }
                delay(50)
            }
        }
        assertTrue(sawFirstWhileRunning)
        assertEquals("first\nsecond\n", String(drain(id).out))
    }

    @Test fun `cancel stops a running job and is confirmed by the exit file not assumed`() = withHome {
        val id = newJob(TermuxJobSpec(listOf("sleep", "60"), workDir = null))
        runBlocking { delay(300) }
        assertEquals(JobState.RUNNING, ((runBlocking { runner.poll(id, 0, 0) }) as PollOutcome.Polled).poll.state)
        val t0 = System.currentTimeMillis()
        assertEquals(CancelOutcome.CONFIRMED, runBlocking { runner.cancel(id, graceSeconds = 5) })
        assertTrue("stopped promptly", System.currentTimeMillis() - t0 < 8000)
        val d = drain(id)
        assertEquals(JobState.EXITED, d.state)
        assertTrue("terminated by a signal (143/137)", d.exit in listOf(143, 137))
        assertEquals(CancelOutcome.ALREADY_EXITED, runBlocking { runner.cancel(id, 1) })
    }

    @Test fun `a job that ignores TERM is escalated to KILL and still confirmed`() = withHome {
        val id = newJob(TermuxJobSpec(listOf("sh", "-c", "trap '' TERM; while :; do sleep 1; done"), workDir = null))
        runBlocking { delay(400) }
        assertEquals(CancelOutcome.CONFIRMED, runBlocking { runner.cancel(id, graceSeconds = 1) })
        assertEquals(JobState.EXITED, drain(id).state)
    }

    @Test fun `a vanished job is LOST not success, and a missing directory is MISSING`() = withHome {
        // both of the job's processes are gone and no exit file was ever written (device reboot, OOM-kill of everything)
        val id = TermuxCorrelation.newId()
        File(root, "jobs/$id").apply { mkdirs(); File(this, "pid").writeText("999991\n"); File(this, "child").writeText("999992\n"); File(this, "out").writeText("partial output") }
        val p = (runBlocking { runner.poll(id, 0, 0) } as PollOutcome.Polled).poll
        assertEquals(JobState.LOST, p.state); assertEquals(null, p.exitCode)
        assertEquals("partial output", String(p.outChunk))   // what it did print is still recoverable
        val none = (runBlocking { runner.poll(TermuxCorrelation.newId(), 0, 0) } as PollOutcome.Polled).poll
        assertEquals(JobState.MISSING, none.state)
        // a job whose launcher wrote job.sh but whose script has not started yet is STARTING, not lost
        val starting = TermuxCorrelation.newId()
        File(root, "jobs/$starting").apply { mkdirs(); File(this, "job.sh").writeText("#!/bin/sh\n") }
        assertEquals(JobState.STARTING, (runBlocking { runner.poll(starting, 0, 0) } as PollOutcome.Polled).poll.state)
    }

    /** Regression: STATUS used to read the pid file, then test whether it existed; a job that started in between was reported LOST (and the run UNKNOWN). */
    @Test fun `a job polled while it is starting is never reported lost`() = withHome {
        repeat(150) {
            val id = newJob(TermuxJobSpec(listOf("true"), workDir = null))
            runBlocking {
                var finished = false
                val end = System.currentTimeMillis() + 15_000
                while (!finished && System.currentTimeMillis() < end) {
                    val st = ((runner.poll(id, 0, 0) as PollOutcome.Polled).poll).state
                    assertTrue("a freshly started job was reported $st", st != JobState.LOST && st != JobState.MISSING)
                    finished = st == JobState.EXITED
                }
                assertTrue(finished)
            }
        }
    }

    @Test fun `an unreachable Termux is reported as unreachable, never as a result`() = withHome {
        transport.unreachable = "Termux not installed"
        val o = runBlocking { runner.poll(TermuxCorrelation.newId(), 0, 0) }
        assertTrue(o is PollOutcome.Unreachable)
        assertTrue(runBlocking { runner.launch(TermuxCorrelation.newId(), TermuxJobSpec(listOf("true"), null)) } is TermuxJobRunner.LaunchOutcome.Unknown)
        assertEquals(CancelOutcome.UNREACHABLE, runBlocking { runner.cancel(TermuxCorrelation.newId()) })
    }

    @Test fun `job ids can never traverse and cleanup removes only that job`() = withHome {
        for (bad in listOf("..", "../x", "a", "g".repeat(32), TermuxCorrelation.newId().uppercase(), "")) {
            try { runner.jobDir(bad); fail("accepted <$bad>") } catch (_: IllegalArgumentException) {}
        }
        val a = newJob(TermuxJobSpec(listOf("true"), workDir = null)); val b = newJob(TermuxJobSpec(listOf("true"), workDir = null))
        drain(a); drain(b)
        assertTrue(runBlocking { runner.cleanup(a) })
        assertFalse(File(root, "jobs/$a").exists()); assertTrue(File(root, "jobs/$b").exists())
    }

    @Test fun `garbage collection leaves running jobs alone`() = withHome {
        val running = newJob(TermuxJobSpec(listOf("sleep", "30"), workDir = null))
        val done = newJob(TermuxJobSpec(listOf("true"), workDir = null)); drain(done)
        runBlocking { delay(200) }
        // age the directories by backdating them
        for (id in listOf(running, done)) ProcessBuilder("touch", "-d", "3 hours ago", File(root, "jobs/$id").path).start().waitFor()
        assertTrue(runBlocking { runner.collectGarbage(60) })
        assertTrue("running job kept", File(root, "jobs/$running").exists())
        assertFalse("finished old job removed", File(root, "jobs/$done").exists())
        runBlocking { runner.cancel(running, 1) }
    }

    @Test fun `status parsing rejects garbage`() {
        assertEquals(null, TermuxJobRunner.parseStatus("state=bogus"))
        assertEquals(null, TermuxJobRunner.parseStatus("state=exited\noutsize=1\nerrsize=0\nout_b64=!!!\nerr_b64="))
        assertEquals(null, TermuxJobRunner.parseStatus("state=exited\nexit=notanumber\noutsize=1\nerrsize=0\nout_b64=\nerr_b64="))
        assertNotNull(TermuxJobRunner.parseStatus("state=running\noutsize=0\nerrsize=0\nout_b64=\nerr_b64="))
    }
}
