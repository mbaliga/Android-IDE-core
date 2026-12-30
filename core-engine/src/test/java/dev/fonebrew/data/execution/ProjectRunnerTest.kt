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
    private val away by lazy { dev.fonebrew.data.execution.FileAwayRuns(File(root, "away")) }
    private val held = CopyOnWriteArrayList<Pair<String, Boolean>>()
    private lateinit var journal: MemoryRunJournal
    private fun termuxIn(scope: CoroutineScope) = TermuxExecutionProvider(TermuxJobRunner(transport, File(root, "jobs").path, home = File(root, "home").path), { TermuxExecutionProvider.Readiness.Ready }, journal, scope, pollMs = 50, maxPollMs = 200, startGraceMs = 5000)

    @Before fun setUp() {
        assumeTrue(File("/bin/sh").canExecute())
        for (t in listOf("tar", "base64", "sha256sum", "find")) assumeTrue(listOf("/bin", "/usr/bin").any { File("$it/$t").canExecute() })
        root = Files.createTempDirectory("prun").toFile(); File(root, "home").mkdirs()
        projectDir = File(root, "project"); ws = PrivateProjectWorkspace("p", projectDir)
        principals.add(Principal("user.local", PrincipalKind.USER, "You", null, PrincipalStatus.ACTIVE, Instant.now()))
        val engine = AuthorityEngine(grants, principals, "t")
        transport = ShTermuxTransport(root)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        journal = MemoryRunJournal()
        val termux = termuxIn(scope)
        val local = LocalProcessExecutionProvider(shell = "/bin/sh", allowedRoots = listOf(projectDir))
        val launcher = GuardedLauncher(
            LaunchAuthority { id, t, _ -> engine.evaluate(id, "user.local", t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), RunGrants.PURPOSE) },
            ProviderResolver { when (it) { RunTarget.Local -> local; RunTarget.Termux -> termux; else -> null } as ExecutionProvider? }, ReceiptSink { persisted += it }, scope,
        )
        val mirror = WorkspaceMirror(transport, home = File(root, "home").path)
        runner = ProjectRunner({ r, c -> launcher.launch(r, c) }, { launcher.preflight(it) }, mirror, scope, leaseEveryMs = 100, away = away, hold = { id, on -> held += id to on })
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

    /** The app is closed: nothing it was doing goes on. A new one has the files on this phone and Termux, and no more. */
    private fun startAgain(): ProjectRunner {
        scopes.forEach { it.cancel() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        val termux = termuxIn(scope)
        return ProjectRunner({ _, _ -> error("nothing is started again") }, { error("nor asked for") }, WorkspaceMirror(transport, home = File(root, "home").path), scope, away = away).also { r ->
            runBlocking {
                r.takeUp({ if (it == "p") project() else null }, { id -> journal.get(id)?.finalState?.let(ExecutionExitState::valueOf) }) { t ->
                    termux.reconnect(dev.fonebrew.contracts.execution.ReconnectTokenHandle(t))?.let { Launch.Started(it, termux) }
                }
            }
        }
    }

    @Test fun `files of a run that ended while the app was closed still come back`() = runBlocking<Unit> {
        ws.write("a.txt", "v1".toByteArray()); ws.write("mine.txt", "v1".toByteArray()); allow(RunTarget.Termux)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "sleep 1; echo v2 > a.txt; echo v2 > mine.txt; echo new > built.txt") as ProjectLaunch.Started
        val id = l.started.handle.handleId
        assertEquals(1, away.all().size)
        val again = startAgain()
        ws.write("mine.txt", "newer".toByteArray())
        val state = withTimeout(30_000) { again.filesOf(id)!!.first { it != WriteBackState.Pending } }
        state.said()!!.let { assertTrue(it, it.startsWith("Changed: a.txt. New: built.txt. Not brought back, because they were changed here while it ran: mine.txt. Termux keeps its copy for a day, in ")) }
        assertEquals("newer", File(projectDir, "mine.txt").readText())
        withTimeout(5_000) { while (away.all().isNotEmpty()) kotlinx.coroutines.delay(20) }
    }

    @Test fun `what can't come back stays in Termux, and it is said where`() = runBlocking<Unit> {
        ws.write("a.txt", "A".toByteArray()); allow(RunTarget.Termux)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "echo B > a.txt; head -c 9000000 /dev/zero > big.bin") as ProjectLaunch.Started
        finish(l)
        val done = settled(l) as WriteBackState.Done
        assertEquals(listOf("a.txt"), done.report.updated)
        assertTrue(done.said()!!, "big.bin" in done.said()!! && done.kept!! in done.said()!!)
        assertEquals(9_000_000L, File(done.kept!!, "big.bin").length())
    }

    @Test fun `files that came back before the app was closed are not taken for edits`() = runBlocking<Unit> {
        ws.write("a.txt", "v1".toByteArray()); allow(RunTarget.Termux)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "sleep 1; echo v2 > a.txt; echo n > new.txt") as ProjectLaunch.Started
        val again = startAgain()
        ws.write("a.txt", "v2\n".toByteArray())
        val state = withTimeout(30_000) { again.filesOf(l.started.handle.handleId)!!.first { it != WriteBackState.Pending } }
        assertEquals("Changed: a.txt. New: new.txt.", state.said())
    }

    @Test fun `the app is held open while a run goes on and let go when its files are back`() = runBlocking<Unit> {
        ws.write("a.txt", "A".toByteArray()); allow(RunTarget.Termux)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "true") as ProjectLaunch.Started
        finish(l); settled(l)
        val id = l.started.handle.handleId
        withTimeout(5_000) { while (held.lastOrNull() != id to false) kotlinx.coroutines.delay(20) }
        assertEquals(id to true, held.first()); assertTrue(away.all().isEmpty())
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
        assertEquals("What it changed was not brought back, because the command did not succeed: partial.txt.", settled(l).said())
    }

    @Test fun `what a command deletes in Termux is deleted here too, unless it was changed meanwhile, and that is said`() = runBlocking<Unit> {
        for (n in listOf("old/a.txt", "old/b.txt", "mine.txt")) ws.write(n, n.toByteArray())
        allow(RunTarget.Termux)
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "rm -r old mine.txt; echo n > new.txt; sleep 1") as ProjectLaunch.Started
        Thread.sleep(300); ws.write("mine.txt", "newer".toByteArray())
        finish(l)
        settled(l).said()!!.let { assertTrue(it, it.startsWith("New: new.txt. Deleted: old/a.txt, old/b.txt. Not brought back, because they were changed here while it ran: mine.txt. Termux keeps its copy for a day, in ")) }
        assertFalse(File(projectDir, "old").exists()); assertEquals("newer", File(projectDir, "mine.txt").readText())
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

    private fun termux(cmd: String): Pair<ProjectLaunch.Started, ExecutionReceipt> = runBlocking {
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, cmd) as ProjectLaunch.Started
        val r = finish(l); settled(l); l to r
    }
    private fun ok(cmd: String) = termux(cmd).second.let { assertEquals("$cmd: ${it.logs.excerpt}", ExecutionExitState.SUCCEEDED_UNVERIFIED, it.exitState) }
    private fun failed(cmd: String) = termux(cmd).let { (l, r) -> assertEquals("$cmd: ${r.logs.excerpt}", ExecutionExitState.FAILED_SAFE, r.exitState); l.missing(r.logs.excerpt.orEmpty()) }

    @Test fun `a script like gradlew runs, and one that a run makes runnable stays so`() {
        ws.write("gradlew", "#!/bin/sh\necho \"ran \$1\" > ran.txt\n".toByteArray()); ws.setExecutable("gradlew", true)
        ws.write("later.sh", "#!/bin/sh\ntrue\n".toByteArray()); allow(RunTarget.Termux)
        ok("./gradlew test"); assertEquals("ran test\n", File(projectDir, "ran.txt").readText())
        assertEquals("not runnable yet", null, failed("./later.sh"))
        ok("chmod +x later.sh; printf '#!/bin/sh\\n' > made.sh; chmod +x made.sh")
        assertTrue(ws.stat("later.sh")!!.executable); assertTrue(ws.stat("made.sh")!!.executable); assertFalse(ws.stat("ran.txt")!!.executable)
        ok("./later.sh && ./made.sh")
        ok("chmod a-x later.sh"); assertFalse(ws.stat("later.sh")!!.executable)
    }

    @Test fun `packages that one run installs are there in the next, and go when the lock file changes`() {
        val node = "#!/bin/sh\n"        // stands in for npm: install makes the folder, test needs a program from it
        ws.write("package.json", """{"scripts":{"test":"jest"},"devDependencies":{"jest":"1"}}""".toByteArray())
        ws.write("package-lock.json", "v1".toByteArray()); ws.write("web/package.json", "{}".toByteArray())
        File(root, "bin").mkdirs()
        File(root, "bin/npm").apply {
            writeText(node + """
                if [ "$1" = install ]; then mkdir -p node_modules/.bin node_modules/pkg web/node_modules/x
                  printf '#!/bin/sh\necho fine\n' > node_modules/pkg/jest.js; chmod +x node_modules/pkg/jest.js; ln -s ../pkg/jest.js node_modules/.bin/jest
                  [ -z "$2" ] || printf "%s" "$2" > package-lock.json; exit 0; fi
                PATH="${'$'}PWD/node_modules/.bin:${'$'}PATH" sh -c jest
            """.trimIndent()); setExecutable(true)
        }
        val npm = "PATH='${File(root, "bin").path}':\"${'$'}PATH\" npm"; allow(RunTarget.Termux)
        val before = failed("$npm test")!!
        assertTrue("told what to do, not that the tests failed: ${before.words}", before.inProject && "npm install" in before.words)
        ok("$npm install"); assertFalse("they stay out of the project itself", File(projectDir, "node_modules").exists())
        ok("$npm test"); ok("$npm test && test -d web/node_modules/x")
        // Changing the code or the scripts keeps them; a failing run does too.
        ws.write("package.json", """{"scripts":{"test":"jest"},"devDependencies":{"jest":"1"},"x":1}""".toByteArray())
        assertEquals(null, failed("$npm test && exit 3")); ok("$npm test")
        // Somebody brings in another lock file: the old packages don't belong to it.
        ws.write("package-lock.json", "v2".toByteArray()); assertTrue(failed("$npm test")!!.inProject)
        // An install that writes its own lock file, followed by tests that fail: the lock doesn't come back, the packages stay.
        assertEquals(null, failed("$npm install v3 && exit 1")); assertEquals("v2", File(projectDir, "package-lock.json").readText()); ok("$npm test")
        // And one whose lock file does come back.
        ok("$npm install v4"); assertEquals("v4", File(projectDir, "package-lock.json").readText()); ok("$npm test")
    }

    @Test fun `a second run at the same time has the packages too`() {
        ws.write("package.json", "{}".toByteArray()); allow(RunTarget.Termux)
        ok("mkdir -p node_modules/a")
        val slow = runBlocking { runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, "sleep 2; test -d node_modules/a") as ProjectLaunch.Started }
        ok("test -d node_modules/a")
        assertEquals(ExecutionExitState.SUCCEEDED_UNVERIFIED, finish(slow).exitState); settled(slow)
        ok("test -d node_modules/a")
    }

    @Test fun `a project's own Python environment is used and still works after it moved`() {
        assumeTrue(File("/usr/bin/python3").canExecute())
        ws.write("app.py", "".toByteArray()); allow(RunTarget.Termux)
        // A stand-in for what pip writes: a script that names the environment's python by its whole path.
        ok("mkdir -p .venv/bin && ln -s /usr/bin/python3 .venv/bin/python && printf '#!%s/.venv/bin/python\\nprint(1)\\n' \"${'$'}PWD\" > .venv/bin/tool && chmod +x .venv/bin/tool")
        ok("tool && test \"${'$'}VIRTUAL_ENV\" = \"${'$'}PWD/.venv\"")
        val gone = failed("python -m pytest_that_is_not_there")
        assertTrue(gone.toString(), gone!!.inProject)
    }

    @Test fun `a program that isn't installed is said to be missing, with the line that brings it`() {
        ws.write("a.go", "x".toByteArray()); allow(RunTarget.Termux)
        val m = failed("PATH=/nowhere cargo test")!!
        assertEquals("cargo isn't installed. Paste this in Termux: pkg install -y rust", m.words)
        assertEquals(null, failed("echo 1 test failed; exit 1"))
    }

    @Test fun `ssh and ci targets are not file-backed runs`() = runBlocking<Unit> {
        val host = dev.fonebrew.domain.remote.RemoteHost("h", "h.test", 22, "u")
        assertTrue(runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Ssh(host), "true") is ProjectLaunch.Unavailable)
    }
}
