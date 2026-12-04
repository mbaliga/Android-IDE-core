package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.authority.ResourceKind
import dev.fonebrew.contracts.authority.ResourceScope
import dev.fonebrew.contracts.authority.Principal
import dev.fonebrew.contracts.authority.PrincipalKind
import dev.fonebrew.contracts.authority.PrincipalStatus
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.data.project.PrivateProjectWorkspace
import dev.fonebrew.domain.authority.AuthorityEngine
import dev.fonebrew.domain.authority.InMemoryGrantStore
import dev.fonebrew.domain.authority.InMemoryPrincipalStore
import dev.fonebrew.domain.runtime.termux.ShTermuxTransport
import dev.fonebrew.domain.runtime.termux.TermuxJobRunner
import dev.fonebrew.domain.runtime.termux.WorkspaceMirror
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

class ProjectRunnerTest {
    private lateinit var root: File
    private lateinit var projectDir: File
    private lateinit var ws: PrivateProjectWorkspace
    private lateinit var transport: ShTermuxTransport
    private lateinit var runner: ProjectRunner
    private val grants = InMemoryGrantStore(); private val principals = InMemoryPrincipalStore()
    private val persisted = CopyOnWriteArrayList<ExecutionReceipt>()
    private val scopes = ArrayList<CoroutineScope>()

    @Before fun setUp() {
        assumeTrue(File("/bin/sh").canExecute())
        for (t in listOf("tar", "base64", "sha256sum", "find")) assumeTrue(listOf("/bin", "/usr/bin").any { File("$it/$t").canExecute() })
        root = Files.createTempDirectory("prun").toFile(); File(root, "home").mkdirs()
        projectDir = File(root, "project"); ws = PrivateProjectWorkspace("p", projectDir)
        principals.add(Principal("user.local", PrincipalKind.USER, "You", null, PrincipalStatus.ACTIVE, Instant.now()))
        val engine = AuthorityEngine(grants, principals, "t")
        transport = ShTermuxTransport(root)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        val journal = MemoryRunJournal()
        val termux = TermuxExecutionProvider(TermuxJobRunner(transport, File(root, "jobs").path, home = File(root, "home").path), { TermuxExecutionProvider.Readiness.Ready }, journal, scope, pollMs = 50, maxPollMs = 200, startGraceMs = 5000)
        val local = LocalProcessExecutionProvider(shell = "/bin/sh", allowedRoots = listOf(projectDir))
        val launcher = GuardedLauncher(
            LaunchAuthority { id, t, _ -> engine.evaluate(id, "user.local", t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), RunGrants.PURPOSE) },
            ProviderResolver { when (it) { RunTarget.Local -> local; RunTarget.Termux -> termux; else -> null } as ExecutionProvider? }, ReceiptSink { persisted += it }, scope,
        )
        val mirror = WorkspaceMirror(transport, home = File(root, "home").path)
        runner = ProjectRunner({ r, c -> launcher.launch(r, c) }, { launcher.preflight(it) }, mirror, scope, leaseEveryMs = 100)
    }
    @After fun tearDown() { scopes.forEach { it.cancel() }; if (::root.isInitialized) root.deleteRecursively() }

    private fun allow(t: RunTarget) = grants.add(RunGrants.defaultGrantFor(t, "user.local", Instant.now()))
    private fun project() = ProjectRef("proj", projectDir.path, ws)
    private fun finish(l: ProjectLaunch.Started): ExecutionReceipt = runBlocking { withTimeout(30_000) { l.started.events().toList().filterIsInstance<ExecutionEvent.ReceiptReady>().single().receipt } }
    private fun settled(l: ProjectLaunch.Started): WriteBackState = runBlocking { withTimeout(30_000) { l.writeBack.first { it != WriteBackState.Pending } } }

    @Test fun `on this phone the command runs in the project's own directory`() = runBlocking<Unit> {
        ws.write("a.txt", "A".toByteArray()); allow(RunTarget.Local)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Local, "cat a.txt > out.txt; pwd") as ProjectLaunch.Started
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, finish(l).exitState)
        assertEquals("A", File(projectDir, "out.txt").readText())
        assertEquals(WriteBackState.NotApplicable, settled(l))
    }

    @Test fun `in Termux the project is mirrored, the command runs in the copy, and results come back`() = runBlocking<Unit> {
        ws.write("src/a.txt", "hello".toByteArray()); ws.write("node_modules/x/y.js", "dep".toByteArray()); allow(RunTarget.Termux)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "cat src/a.txt > built.txt; ls | tr '\\n' ' '; test ! -e node_modules") as ProjectLaunch.Started
        val r = finish(l)
        assertEquals(r.logs.excerpt, ExecutionExitState.SUCCEEDED_UNVERIFIED, r.exitState)
        val s = settled(l) as WriteBackState.Done
        assertEquals(listOf("built.txt"), s.report.created); assertEquals("hello", File(projectDir, "built.txt").readText())
        assertFalse("the scratch copy is removed after a clean write-back", File(root, "home/.fonebrew/work").listFiles().orEmpty().isNotEmpty())
        assertEquals(1, persisted.size)
    }

    @Test fun `a refused run copies nothing at all`() = runBlocking<Unit> {
        ws.write("a.txt", "A".toByteArray())          // no grant for Termux
        val r = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "true")
        assertTrue(r is ProjectLaunch.Refused)
        assertTrue("no transfer was attempted", transport.calls.isEmpty())
    }

    @Test fun `a failed command brings nothing back`() = runBlocking<Unit> {
        ws.write("a.txt", "A".toByteArray()); allow(RunTarget.Termux)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "echo junk > partial.txt; exit 2") as ProjectLaunch.Started
        assertEquals(ExecutionExitState.FAILED_SAFE, finish(l).exitState)
        assertTrue(settled(l) is WriteBackState.Skipped); assertFalse(File(projectDir, "partial.txt").exists())
    }

    @Test fun `a file you edited while the command ran is never overwritten`() = runBlocking<Unit> {
        ws.write("a.txt", "v1".toByteArray()); allow(RunTarget.Termux)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "echo v2-from-run > a.txt; sleep 1") as ProjectLaunch.Started
        Thread.sleep(300); ws.write("a.txt", "mine".toByteArray())
        finish(l)
        val s = settled(l) as WriteBackState.Done
        assertEquals(listOf("a.txt"), s.report.conflicts); assertEquals("mine", File(projectDir, "a.txt").readText())
        assertTrue("the run's copy is kept when there was a conflict", File(root, "home/.fonebrew/work").listFiles().orEmpty().isNotEmpty())
    }

    @Test fun `ssh and ci targets are not file-backed runs`() = runBlocking<Unit> {
        val host = dev.fonebrew.domain.remote.RemoteHost("h", "h.test", 22, "u")
        assertTrue(runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Ssh(host), "true") is ProjectLaunch.Unavailable)
    }
}
