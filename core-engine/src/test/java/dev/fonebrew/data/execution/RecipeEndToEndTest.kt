package dev.fonebrew.data.execution

import dev.fonebrew.contracts.authority.Principal
import dev.fonebrew.contracts.authority.PrincipalKind
import dev.fonebrew.contracts.authority.PrincipalStatus
import dev.fonebrew.contracts.authority.ResourceKind
import dev.fonebrew.contracts.authority.ResourceScope
import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.contracts.execution.ExecutionReceipt
import dev.fonebrew.data.project.PrivateProjectWorkspace
import dev.fonebrew.domain.authority.AuthorityEngine
import dev.fonebrew.domain.authority.InMemoryGrantStore
import dev.fonebrew.domain.authority.InMemoryPrincipalStore
import dev.fonebrew.domain.execution.GuardedLauncher
import dev.fonebrew.domain.execution.LaunchAuthority
import dev.fonebrew.domain.execution.LaunchSource
import dev.fonebrew.domain.execution.MemoryRunJournal
import dev.fonebrew.domain.execution.ProjectLaunch
import dev.fonebrew.domain.execution.ProjectRef
import dev.fonebrew.domain.execution.ProjectRunner
import dev.fonebrew.domain.execution.ProviderResolver
import dev.fonebrew.domain.execution.ReceiptSink
import dev.fonebrew.domain.execution.RunGrants
import dev.fonebrew.domain.execution.RunTarget
import dev.fonebrew.domain.execution.TermuxExecutionProvider
import dev.fonebrew.domain.runtime.recipes.FixtureSource
import dev.fonebrew.domain.runtime.recipes.Recipe
import dev.fonebrew.domain.runtime.recipes.RecipeCatalog
import dev.fonebrew.domain.runtime.recipes.RecipeProjects
import dev.fonebrew.domain.runtime.recipes.RecipeStep
import dev.fonebrew.domain.runtime.recipes.StepKind
import dev.fonebrew.domain.runtime.termux.ShTermuxTransport
import dev.fonebrew.domain.runtime.termux.TermuxJobRunner
import dev.fonebrew.domain.runtime.termux.WorkspaceMirror
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.time.Instant

/**
 * The saved recipes (L07-L09) run FOR REAL: the fixture project is created, mirrored into a scratch
 * directory, each step is run by the same guarded path the app uses, results are written back. The
 * toolchains are the host's python/node/clang/cargo standing in for Termux's (Termux's own package
 * behaviour — pkg, its clang/rust builds, pip building a C extension on bionic — is owner-verified).
 */
class RecipeEndToEndTest {
    private lateinit var root: File
    private lateinit var projectDir: File
    private lateinit var ws: PrivateProjectWorkspace
    private lateinit var runner: ProjectRunner
    private lateinit var mirror: WorkspaceMirror
    private val scopes = ArrayList<CoroutineScope>()
    private lateinit var termux: TermuxExecutionProvider

    private val fixtures = FixtureSource { name ->
        val dir = locate("src/main/assets/recipes/$name")
        dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).path to it.readBytes() }
    }
    private fun locate(rel: String): File {
        var d: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) { listOf(File(d, rel), File(d, "core-engine/$rel")).firstOrNull { it.isDirectory }?.let { return it }; d = d?.parentFile }
        error("fixture dir not found: $rel")
    }
    private fun has(tool: String) = (System.getenv("PATH") ?: "").split(':').any { File(it, tool).canExecute() }

    @Before fun setUp() {
        assumeTrue(File("/bin/sh").canExecute())
        for (t in listOf("tar", "base64", "sha256sum", "find")) assumeTrue(has(t))
        root = Files.createTempDirectory("recipes").toFile(); File(root, "home").mkdirs()
        projectDir = File(root, "project"); ws = PrivateProjectWorkspace("proj-1", projectDir)
        val principals = InMemoryPrincipalStore().also { it.add(Principal("user.local", PrincipalKind.USER, "You", null, PrincipalStatus.ACTIVE, Instant.now())) }
        val grants = InMemoryGrantStore().also { it.add(RunGrants.defaultGrantFor(RunTarget.Termux, "user.local", Instant.now())) }
        val engine = AuthorityEngine(grants, principals, "t")
        val transport = ShTermuxTransport(root)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        termux = TermuxExecutionProvider(TermuxJobRunner(transport, File(root, "jobs").path, home = File(root, "home").path), { TermuxExecutionProvider.Readiness.Ready }, MemoryRunJournal(), scope, pollMs = 100, maxPollMs = 400, startGraceMs = 10_000)
        val launcher = GuardedLauncher(
            LaunchAuthority { id, t, _ -> engine.evaluate(id, "user.local", t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), RunGrants.PURPOSE) },
            ProviderResolver { if (it == RunTarget.Termux) termux as ExecutionProvider else null }, ReceiptSink { }, scope,
        )
        mirror = WorkspaceMirror(transport, home = File(root, "home").path)
        runner = ProjectRunner({ r, c -> launcher.launch(r, c) }, { launcher.preflight(it) }, mirror, scope, leaseEveryMs = 200)
    }
    @After fun tearDown() { scopes.forEach { it.cancel() }; if (::root.isInitialized) root.deleteRecursively() }

    private fun project() = ProjectRef("proj", projectDir.path, ws)
    private fun create(r: Recipe) = RecipeProjects.materialize(ws, r, fixtures)

    private fun step(command: String, wall: Long = 900): Pair<ExecutionReceipt, ProjectLaunch.Started> = runBlocking {
        val l = runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, command, wallClockSeconds = wall) as ProjectLaunch.Started
        val receipt = withTimeout(300_000) { l.started.events().toList().filterIsInstance<ExecutionEvent.ReceiptReady>().single().receipt }
        withTimeout(60_000) { l.writeBack.first { it !is dev.fonebrew.domain.execution.WriteBackState.Pending } }
        receipt to l
    }
    private fun ok(r: Recipe, id: String): ExecutionReceipt = step(r.step(id).command, r.step(id).wallClockSeconds).first.also { assertEquals("${r.id}/$id:\n${it.logs.excerpt}", ExecutionExitState.SUCCEEDED_UNVERIFIED, it.exitState) }

    @Test fun `the fixtures contain what the recipes need`() {
        for (r in RecipeCatalog.all) assertTrue("${r.id} fixture is not empty", fixtures.files(r.fixture).isNotEmpty())
        assertTrue(RecipeCatalog.all.all { r -> r.steps.map { it.id }.distinct().size == r.steps.size })
        assertEquals(setOf("python", "typescript", "c", "rust"), RecipeCatalog.all.map { it.id }.toSet())
    }

    @Test fun `C builds, passes its test, runs - and the binary comes back to the project`() {
        assumeTrue(has("clang") || has("gcc")); val r = RecipeCatalog.C
        val shim = if (has("clang")) "" else "clang() { gcc \"\$@\"; }; "
        create(r)
        fun s(id: String) = shim + r.step(id).command
        val build = step(s("build")).first; assertEquals(build.logs.excerpt, ExecutionExitState.SUCCEEDED_UNVERIFIED, build.exitState)
        assertTrue("build/hello was written back", File(projectDir, "build/hello").isFile)
        val test = step(s("test")).first; assertEquals(test.logs.excerpt, ExecutionExitState.SUCCEEDED_UNVERIFIED, test.exitState); assertTrue(test.logs.excerpt!!.contains("ok - greet"))
        val run = step(s("run")).first; assertTrue(run.logs.excerpt!!, run.logs.excerpt!!.contains("Hello, Fonebrew!"))
    }

    @Test fun `a failing test is reported as a failure and nothing is written back`() {
        assumeTrue(has("clang") || has("gcc")); val r = RecipeCatalog.C; create(r)
        ws.write("src/greet.c", File(projectDir, "src/greet.c").readText().replace("Hello, %s!", "Goodbye, %s!").toByteArray())
        val before = projectDir.walkTopDown().filter { it.isFile }.map { it.relativeTo(projectDir).path }.toSet()
        val (rc, l) = step((if (has("clang")) "" else "clang() { gcc \"\$@\"; }; ") + r.step("test").command)
        assertEquals(ExecutionExitState.FAILED_SAFE, rc.exitState)
        assertTrue(runBlocking { l.writeBack.first() } is dev.fonebrew.domain.execution.WriteBackState.Skipped)
        assertEquals(before, projectDir.walkTopDown().filter { it.isFile }.map { it.relativeTo(projectDir).path }.toSet())
    }

    @Test fun `Rust builds, tests and runs with the target directory kept outside the project`() {
        assumeTrue(has("cargo")); val r = RecipeCatalog.RUST; create(r)
        ok(r, "build"); val t = ok(r, "test"); assertTrue(t.logs.excerpt!!.contains("2 passed"))
        val run = ok(r, "run"); assertTrue(run.logs.excerpt!!.contains("Hello, Fonebrew!"))
        assertTrue("no target/ inside the project", !File(projectDir, "target").exists())
        assertTrue("cargo state lives in the per-project env directory", File(mirror.envDir("proj-1"), "cargo-target").isDirectory)
    }

    @Test fun `TypeScript builds, tests, and serves a page that really loads over http, then stops`() {
        assumeTrue(has("node") && (has("tsc") || has("npm"))); val r = RecipeCatalog.TYPESCRIPT; create(r)
        ok(r, "setup"); ok(r, "build"); val t = ok(r, "test"); assertTrue(t.logs.excerpt!!.contains("ok - greet"))
        assertTrue("dist/ came back", File(projectDir, "dist/main.js").isFile)
        val port = ServerSocket(0).use { it.localPort }
        val serve = r.step("serve")
        val l = runBlocking { runner.run(project(), LaunchSource.RUN_PANEL, RunTarget.Termux, serve.command.replace("8080", port.toString()), wallClockSeconds = 120) } as ProjectLaunch.Started
        var html = ""
        val end = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < end && !html.contains("Fonebrew TypeScript fixture")) {
            html = try { (URL("http://127.0.0.1:$port/public/index.html").openConnection() as HttpURLConnection).run { connectTimeout = 500; readTimeout = 1000; inputStream.readBytes().toString(Charsets.UTF_8) } } catch (_: Exception) { Thread.sleep(150); "" }
        }
        assertTrue("the served page loads: $html", html.contains("Fonebrew TypeScript fixture"))
        assertTrue("the compiled module is served too", (URL("http://127.0.0.1:$port/dist/greet.js").openStream().readBytes().toString(Charsets.UTF_8)).contains("Hello"))
        val c = runBlocking { l.started.provider.cancel(l.started.handle, CancelMode.COOPERATIVE) }
        assertEquals(dev.fonebrew.contracts.execution.ExecutionState.CANCELLED, c.resultingState)
    }

    @Test fun `Python makes a virtualenv with a native package outside the project and runs tests in it`() {
        assumeTrue(has("python")); val r = RecipeCatalog.PYTHON; create(r)
        val setup = step(r.step("setup").command).first
        if (setup.exitState != ExecutionExitState.SUCCEEDED_UNVERIFIED) {
            val t = setup.logs.excerpt.orEmpty()
            assumeTrue("pip cannot reach the package index from this machine:\n$t", !Regex("(?i)connection|network|resolution|No matching distribution|Could not find a version|proxy|SSL").containsMatchIn(t))
            org.junit.Assert.fail(t)
        }
        assertTrue(setup.logs.excerpt!!.contains("markupsafe") && setup.logs.excerpt!!.contains("native speedups: True"))
        assertTrue("the virtualenv is NOT inside the project", !File(projectDir, ".venv").exists() && !File(projectDir, "venv").exists())
        assertTrue(File(mirror.envDir("proj-1"), "venv/bin/python").exists())
        val t = ok(r, "test"); assertTrue(t.logs.excerpt!!.contains("test_escapes_html") || t.logs.excerpt!!.contains("OK"))
        val run = ok(r, "run"); assertTrue(run.logs.excerpt!!.contains("&lt;Fonebrew &amp; friends&gt;"))
        // the second setup reuses the environment (it still works, and is fast: the venv already exists)
        ok(r, "setup")
    }
}
