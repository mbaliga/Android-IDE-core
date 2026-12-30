package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.authority.AuthorityDecision
import dev.fonebrew.contracts.authority.Principal
import dev.fonebrew.contracts.authority.PrincipalKind
import dev.fonebrew.contracts.authority.PrincipalStatus
import dev.fonebrew.contracts.authority.ResourceKind
import dev.fonebrew.contracts.authority.ResourceScope
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.contracts.execution.ExecutionRequest
import dev.fonebrew.contracts.execution.PreparedExecution
import dev.fonebrew.domain.authority.AuthorityEngine
import dev.fonebrew.domain.authority.InMemoryGrantStore
import dev.fonebrew.domain.authority.InMemoryPrincipalStore
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

class GuardedLauncherTest {
    private val users = InMemoryPrincipalStore(); private val grants = InMemoryGrantStore()
    private val engine = AuthorityEngine(grants, users, "test-policy")
    private val seen = CopyOnWriteArrayList<String>()           // objectIds the authority was asked about
    private val persisted = CopyOnWriteArrayList<ExecutionReceipt>()
    private val prepared = CopyOnWriteArrayList<ExecutionRequest>()

    private val real = LocalProcessExecutionProvider(shell = "/bin/sh")
    private val counting = object : ExecutionProvider by real {
        override suspend fun prepare(request: ExecutionRequest): PreparedExecution { prepared += request; return real.prepare(request) }
    }
    @Test fun `a machine that can't be reached is an answer, not an exception`() = runBlocking<Unit> {
        grants.add(RunGrants.defaultGrantFor(RunTarget.Local, "user.local", Instant.now()))
        val off = object : ExecutionProvider by real { override suspend fun start(prepared: PreparedExecution): dev.fonebrew.contracts.execution.ExecutionHandle = throw java.net.ConnectException("Connection refused") }
        val l = GuardedLauncher(LaunchAuthority { id, t, _ -> engine.evaluate(id, "user.local", t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), RunGrants.PURPOSE) }, ProviderResolver { off }, ReceiptSink { })
        assertTrue(l.launch(LaunchRequest(LaunchSource.RUN_PANEL, RunTarget.Local, "true")) is Launch.Unavailable)
    }

    private val launcher = GuardedLauncher(
        authority = LaunchAuthority { id, target, source ->
            seen += id
            engine.evaluate(id, when (source) { LaunchSource.AGENT -> "agent.local"; LaunchSource.LOOP -> "loop.local"; else -> "user.local" }, target.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, target.targetId), RunGrants.PURPOSE)
        },
        providers = ProviderResolver { if (it == RunTarget.Local) counting else null },
        receipts = ReceiptSink { persisted += it },
    )

    @Before fun setUp() {
        assumeTrue(File("/bin/sh").canExecute())
        users.add(Principal("user.local", PrincipalKind.USER, "You", null, PrincipalStatus.ACTIVE, Instant.now()))
        users.add(Principal("agent.local", PrincipalKind.LOCAL_AGENT_PERSONA, "Agent", "user.local", PrincipalStatus.ACTIVE, Instant.now()))
        users.add(Principal("loop.local", PrincipalKind.LOOP_RUN, "Loops", "user.local", PrincipalStatus.ACTIVE, Instant.now()))
    }

    private fun grant(principal: String) = grants.add(RunGrants.defaultGrantFor(RunTarget.Local, principal, Instant.now()))
    private fun req(source: LaunchSource = LaunchSource.RUN_PANEL, cmd: String = "echo hi") = LaunchRequest(source, RunTarget.Local, cmd)
    private fun drain(l: Launch.Started) = runBlocking { withTimeout(10_000) { l.events().toList() } }

    @Test fun `without a grant nothing starts and the provider is never touched`() = runBlocking<Unit> {
        val r = launcher.launch(req())
        assertTrue(r is Launch.Refused && r.why is Preflight.NeedsGrant)
        assertTrue(prepared.isEmpty())
    }

    @Test fun `with the user's grant a panel run starts, finishes, and its receipt is persisted without the caller listening`() = runBlocking<Unit> {
        grant("user.local")
        val l = launcher.launch(req()) as Launch.Started
        val deadline = System.currentTimeMillis() + 10_000
        while (persisted.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)     // nobody observed the run
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, persisted.single().exitState)
        assertEquals("the request carried the grant id authority returned, not one the caller chose", 1, prepared.size)
        assertTrue(prepared.single().authorityGrant.grantId.startsWith("grant_run_"))
        assertTrue(drain(l).any { it is ExecutionEvent.ReceiptReady })      // and a late observer still sees it
    }

    @Test fun `the user's grant does not cover the agent or a loop - each needs its own - and the audit names the source`() = runBlocking<Unit> {
        grant("user.local")
        assertTrue(launcher.launch(req(LaunchSource.AGENT)) is Launch.Refused)
        assertTrue(launcher.launch(req(LaunchSource.LOOP)) is Launch.Refused)
        grant("agent.local")
        assertTrue(launcher.launch(req(LaunchSource.AGENT)) is Launch.Started)
        assertTrue(seen.any { it.startsWith("launch:agent:") } && seen.any { it.startsWith("launch:loop:") } && seen.none { it.startsWith("launch:run_panel") && false })
    }

    @Test fun `authority is asked again at every dispatch - a revoked grant stops the next run`() = runBlocking<Unit> {
        grant("user.local")
        assertTrue(launcher.launch(req()) is Launch.Started)
        val before = seen.size
        for (g in grants.grantsForPrincipal("user.local")) grants.removeById(g.grantId)
        assertTrue(launcher.launch(req()) is Launch.Refused)
        assertTrue(seen.size > before)
    }

    @Test fun `a target that needs confirmation starts only with a confirmation for the exact prompt just issued`() = runBlocking<Unit> {
        var prompt = "prompt-1"
        val watched = GuardedLauncher(
            authority = LaunchAuthority { id, t, _ -> AuthorityDecision.RequireConfirmation("d", id, "user.local", t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), "CONFIRM", "p", Instant.now(), "g1", prompt) },
            providers = ProviderResolver { counting }, receipts = ReceiptSink { persisted += it },
        )
        assertEquals(Preflight.NeedsConfirmation("prompt-1"), watched.preflight(req()))
        assertTrue(watched.launch(req()) is Launch.Refused)
        assertTrue("a stale or invented confirmation is not accepted", watched.launch(req(), Confirmation("prompt-OLD")) is Launch.Refused)
        assertTrue(prepared.isEmpty())
        assertTrue(watched.launch(req(), Confirmation("prompt-1")) is Launch.Started)
        prompt = "prompt-2"          // authority issued a new prompt: the old confirmation no longer works
        assertTrue(watched.launch(req(), Confirmation("prompt-1")) is Launch.Refused)
    }

    @Test fun `no provider or a provider that is not ready is Unavailable, not an exception`() = runBlocking<Unit> {
        grant("user.local")
        val none = GuardedLauncher(launcher.let { _ -> LaunchAuthority { id, t, _ -> engine.evaluate(id, "user.local", t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), RunGrants.PURPOSE) } }, ProviderResolver { null }, ReceiptSink { })
        assertTrue(none.launch(req()) is Launch.Unavailable)
        val notReady = object : ExecutionProvider by real { override suspend fun prepare(request: ExecutionRequest): PreparedExecution = error("Termux is not ready: permission not granted") }
        val l2 = GuardedLauncher(LaunchAuthority { id, t, _ -> engine.evaluate(id, "user.local", t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), RunGrants.PURPOSE) }, ProviderResolver { notReady }, ReceiptSink { })
        val r = l2.launch(req()) as Launch.Unavailable
        assertTrue(r.reason.contains("permission"))
    }

    @Test fun `argv, working directory, environment and limits reach the provider unchanged`() = runBlocking<Unit> {
        grant("user.local")
        val dir = java.nio.file.Files.createTempDirectory("gl").toFile()
        val l = launcher.launch(LaunchRequest(LaunchSource.TERMINAL, RunTarget.Local, "printf", listOf("%s", "a b"), dir.path, mapOf("X" to "1"), wallClockSeconds = 30)) as Launch.Started
        drain(l)
        val r = prepared.last()
        assertEquals(listOf("%s", "a b"), r.operation.args); assertEquals(dir.path, r.operation.workingDirectory)
        assertEquals(mapOf("X" to "1"), r.environment.envVars); assertEquals(30L, r.budget.wallClockSeconds)
    }
}
