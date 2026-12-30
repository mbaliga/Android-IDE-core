package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.ExecutionBudget
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionHandle
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.contracts.execution.ExecutionRequest
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ReconnectTokenHandle
import dev.fonebrew.contracts.execution.SecretHandleRef
import dev.fonebrew.contracts.execution.SessionReauthorization
import dev.fonebrew.contracts.execution.TerminationCause
import dev.fonebrew.contracts.execution.TypedOperation
import dev.fonebrew.contracts.execution.OperationClass
import dev.fonebrew.domain.runtime.termux.ShTermuxTransport
import dev.fonebrew.domain.runtime.termux.TermuxJobRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MemoryRunJournal : RunJournal {
    private val m = java.util.concurrent.ConcurrentHashMap<String, RunJournalEntry>()
    override fun put(entry: RunJournalEntry) { m[entry.handleId] = entry }
    override fun get(handleId: String) = m[handleId]
    override fun byToken(token: String) = m.values.firstOrNull { it.reconnectToken == token }
    override fun remove(handleId: String) { m.remove(handleId) }
    override fun all() = m.values.toList()
}

/** The Termux provider end to end over the real job scripts and a real shell (only the RUN_COMMAND hop is replaced). */
class TermuxExecutionProviderTest {
    private lateinit var root: File
    private lateinit var transport: ShTermuxTransport
    private lateinit var journal: MemoryRunJournal
    private val scopes = ArrayList<CoroutineScope>()

    @Before fun setUp() {
        assumeTrue(File("/bin/sh").canExecute())
        root = Files.createTempDirectory("termuxprov").toFile(); File(root, "home").mkdirs()
        transport = ShTermuxTransport(root); journal = MemoryRunJournal()
    }
    @After fun tearDown() { scopes.forEach { it.cancel() }; if (::root.isInitialized) root.deleteRecursively() }

    private fun provider(ready: TermuxExecutionProvider.Readiness = TermuxExecutionProvider.Readiness.Ready, cleanup: Boolean = true, unreachableAfter: Int = 2): TermuxExecutionProvider {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return TermuxExecutionProvider(
            TermuxJobRunner(transport, File(root, "jobs").path, home = File(root, "home").path), { ready }, journal, scope,
            pollMs = 50, maxPollMs = 200, unreachableAfter = unreachableAfter, startGraceMs = 5_000, cleanupAfterFinish = cleanup,
        )
    }

    private fun request(command: String, args: List<String> = emptyList(), wallClock: Long? = null, secrets: List<SecretHandleRef> = emptyList()): ExecutionRequest =
        RunRequestFactory.build(RunTarget.Local, command, "grant_test").let {
            it.copy(
                operation = TypedOperation(OperationClass.ONE_SHOT_COMMAND, command, args),
                budget = ExecutionBudget(SessionReauthorization(3600, false), wallClockSeconds = wallClock),
                secretHandles = secrets,
            )
        }

    private fun go(p: TermuxExecutionProvider, r: ExecutionRequest): ExecutionHandle = runBlocking { p.start(p.prepare(r)) }

    private fun finish(p: TermuxExecutionProvider, h: ExecutionHandle, ms: Long = 20_000): Pair<List<ExecutionEvent>, ExecutionReceipt> = runBlocking {
        val events = withTimeout(ms) { p.observe(h).toList() }
        events to (events.filterIsInstance<ExecutionEvent.ReceiptReady>().single().receipt)
    }

    @Test fun `a successful run streams its output and ends SUCCEEDED_UNVERIFIED with a receipt`() {
        val p = provider(); val h = go(p, request("echo hello; echo oops >&2"))
        val (events, r) = finish(p, h)
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        assertTrue(events.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text }.let { it.contains("hello") && it.contains("oops") })
        assertTrue(r.logs.excerpt!!.contains("hello"))
        assertEquals(TerminationCause.NORMAL, r.terminationCause)
        assertEquals("grant_test", r.provenance.initiatingPrincipal)
    }

    @Test fun `a failing command is FAILED_SAFE with its exit status in the reason`() {
        val p = provider(); val h = go(p, request("exit 3"))
        val (events, r) = finish(p, h)
        assertEquals(ExecutionExitState.FAILED_SAFE, r.exitState)
        assertTrue(events.filterIsInstance<ExecutionEvent.StateChanged>().last().reason!!.contains("3"))
    }

    @Test fun `argv form runs the program with hostile arguments unchanged`() {
        val p = provider(); val arg = "a b; echo pwned \$HOME `id` 'q' \"d\"\nline2"
        val h = go(p, request("printf", listOf("%s", arg)))
        val (events, r) = finish(p, h)
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        assertEquals(arg, events.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text })
    }

    @Test fun `cancel is CANCELLED only after the stop is observed, and the receipt says so`() {
        val p = provider(); val h = go(p, request("sleep 60"))
        runBlocking { delay(400) }
        val c = runBlocking { p.cancel(h, CancelMode.COOPERATIVE) }
        assertTrue(c.accepted); assertEquals(c.knownStoppedDescription, ExecutionState.CANCELLED, c.resultingState)
        val (_, r) = finish(p, h)
        assertEquals(ExecutionExitState.CANCELLED, r.exitState); assertEquals(TerminationCause.USER_CANCELLED, r.terminationCause)
    }

    @Test fun `a wall-clock overrun ends FAILED_SAFE only once the stop is confirmed`() {
        val p = provider(); val h = go(p, request("sleep 60", wallClock = 1))
        val (events, r) = finish(p, h, 30_000)
        assertEquals(ExecutionExitState.FAILED_SAFE, r.exitState)
        assertTrue(events.filterIsInstance<ExecutionEvent.StateChanged>().last().reason!!.contains("1 second limit"))
    }

    @Test fun `a command that ended by itself while the app was closed is not called timed out, however late the look`() {
        val first = provider(); val h = go(first, request("sleep 0.3; echo done", wallClock = 1))
        scopes.first().cancel()
        Thread.sleep(1_500)
        val second = provider()
        val back = runBlocking { second.reconnect(ReconnectTokenHandle(h.reconnectToken!!.token)) }!!
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, finish(second, back).second.exitState)
    }

    @Test fun `an unreachable Termux is TARGET_STATE_UNKNOWN while the command keeps running - then recovers`() {
        val p = provider(); val h = go(p, request("sleep 2; echo finished"))
        runBlocking { delay(300) }
        transport.unreachable = "Termux stopped"
        val seenUnknown = runBlocking {
            withTimeout(10_000) { var s = false; while (!s) { s = p.reconnect(ReconnectTokenHandle(h.reconnectToken!!.token))!!.state == ExecutionState.TARGET_STATE_UNKNOWN; delay(50) }; s }
        }
        assertTrue("reported unknown, not failed", seenUnknown)
        transport.unreachable = null
        val (_, r) = finish(p, h)
        assertEquals("the job really did finish; unreachability did not fake a failure", ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        assertTrue(r.logs.excerpt!!.contains("finished"))
    }

    @Test fun `kill and relaunch - a new provider reattaches and reports the TRUE state, then the finished result`() {
        val first = provider(); val h = go(first, request("echo started; sleep 2; echo done"))
        runBlocking { delay(500) }
        val token = ReconnectTokenHandle(h.reconnectToken!!.token)
        scopes.first().cancel()                        // the app process dies: all supervision state is gone
        val second = provider()                        // a fresh process: only the journal and Termux's files remain
        val back = runBlocking { second.reconnect(token) }!!
        assertEquals("still running, not the stale pre-crash state and not a failure", ExecutionState.RUNNING, back.state)
        val (events, r) = finish(second, back)
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        val all = events.filterIsInstance<ExecutionEvent.OutputChunk>().joinToString("") { it.text }
        assertTrue("output from before the restart is recovered from the job's files: $all", all.contains("started") && all.contains("done"))
        // and a third process, after completion, still gets the final answer from the journal
        val third = provider()
        val fin = runBlocking { third.reconnect(token) }!!
        assertEquals(ExecutionState.SUCCEEDED_UNVERIFIED, fin.state)
        assertNull(runBlocking { third.reconnect(ReconnectTokenHandle("rt_never_issued")) })
    }

    @Test fun `a job whose records vanished is unknown, not success`() {
        val a = provider(cleanup = false); val h = go(a, request("sleep 5"))
        runBlocking { delay(300) }
        val token = ReconnectTokenHandle(h.reconnectToken!!.token)
        scopes.first().cancel()
        File(root, "jobs").deleteRecursively()
        val b = provider()
        val back = runBlocking { b.reconnect(token) }!!
        assertEquals(ExecutionState.TARGET_STATE_UNKNOWN, back.state)
    }

    @Test fun `secrets are refused and a not-ready Termux refuses to start`() {
        val p = provider()
        try { runBlocking { p.prepare(request("true", secrets = listOf(SecretHandleRef("h", "purpose")))) }; fail() } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("secrets")) }
        val notReady = provider(TermuxExecutionProvider.Readiness.NotReady("permission not granted"))
        try { runBlocking { notReady.prepare(request("true")) }; fail() } catch (e: IllegalStateException) { assertTrue(e.message!!.contains("permission")) }
    }

    @Test fun `a launcher the plugin refused is FAILED_SAFE - nothing ran`() {
        val refusing = object : dev.fonebrew.domain.runtime.termux.TermuxTransport {
            override suspend fun run(run: dev.fonebrew.domain.runtime.termux.TermuxRun) = dev.fonebrew.domain.runtime.termux.TermuxRunResult(false, null, "", "", "RUN_COMMAND permission denied")
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        val p = TermuxExecutionProvider(TermuxJobRunner(refusing, File(root, "jobs").path), { TermuxExecutionProvider.Readiness.Ready }, journal, scope)
        val h = go(p, request("echo hi"))
        assertEquals(ExecutionState.FAILED_SAFE, h.state)
        assertTrue(h.stateReason!!.contains("refused"))
        val (_, r) = finish(p, h)
        assertEquals(ExecutionExitState.FAILED_SAFE, r.exitState)
    }

    @Test fun `output of several megabytes is bounded in the receipt and in memory`() {
        val p = provider(); val h = go(p, request("i=0; while [ \$i -lt 60000 ]; do echo \"line \$i xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx\"; i=\$((i+1)); done"))
        val (_, r) = finish(p, h, 90_000)
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        assertTrue(r.logs.excerpt!!.length <= 4096)
        assertTrue("tail of the output is kept", r.logs.excerpt!!.contains("line 59999"))
        assertTrue("an omission marker is present", r.logs.excerpt!!.contains("omitted"))
    }
}
