package dev.fonebrew.data.execution

import dev.fonebrew.contracts.authority.AuthorityDecision
import dev.fonebrew.contracts.authority.Principal
import dev.fonebrew.contracts.authority.PrincipalKind
import dev.fonebrew.contracts.authority.PrincipalStatus
import dev.fonebrew.contracts.authority.ResourceKind
import dev.fonebrew.contracts.authority.ResourceScope
import dev.fonebrew.contracts.execution.ExecutionProvider
import dev.fonebrew.data.project.PrivateProjectWorkspace
import dev.fonebrew.data.project.ProjectRegistry
import dev.fonebrew.domain.agent.Consent
import dev.fonebrew.domain.agent.ConsentPolicy
import dev.fonebrew.domain.agent.RawCall
import dev.fonebrew.domain.agent.SideEffect
import dev.fonebrew.domain.agent.ToolRegistry
import dev.fonebrew.domain.authority.AuthorityEngine
import dev.fonebrew.domain.authority.InMemoryGrantStore
import dev.fonebrew.domain.authority.InMemoryPrincipalStore
import dev.fonebrew.domain.execution.CommandOutcome
import dev.fonebrew.domain.execution.CommandPort
import dev.fonebrew.domain.execution.GuardedLauncher
import dev.fonebrew.domain.execution.LaunchAuthority
import dev.fonebrew.domain.execution.LaunchSource
import dev.fonebrew.domain.execution.LocalProcessExecutionProvider
import dev.fonebrew.domain.execution.ProjectRunner
import dev.fonebrew.domain.execution.ProviderResolver
import dev.fonebrew.domain.execution.ReceiptSink
import dev.fonebrew.domain.execution.RunGrants
import dev.fonebrew.domain.loop.LoopCommands
import dev.fonebrew.domain.execution.RunTarget
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.RunCommandTool
import dev.fonebrew.domain.loop.ToolOutcome
import dev.fonebrew.domain.loop.ToolSideEffect
import dev.fonebrew.domain.project.ProjectRunTools
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant

class ProjectCommandServiceTest {
    private lateinit var root: File
    private lateinit var registry: ProjectRegistry
    private val grants = InMemoryGrantStore(); private val principals = InMemoryPrincipalStore()
    private lateinit var service: ProjectCommandService
    private var requireConfirmation = false

    @Before fun setUp() {
        assumeTrue(File("/bin/sh").canExecute())
        root = Files.createTempDirectory("pcs").toFile(); registry = ProjectRegistry(root)
        val rec = registry.reserve("demo", null).also { registry.directoryOf(it).mkdirs(); registry.commit(it) }
        PrivateProjectWorkspace(rec.id, registry.directoryOf(rec)).write("hello.txt", "hi there".toByteArray())
        principals.add(Principal("user.local", PrincipalKind.USER, "You", null, PrincipalStatus.ACTIVE, Instant.now()))
        principals.add(Principal("agent.local", PrincipalKind.LOCAL_AGENT_PERSONA, "Agent", "user.local", PrincipalStatus.ACTIVE, Instant.now()))
        principals.add(Principal("loop.local", PrincipalKind.LOOP_RUN, "Loops", "user.local", PrincipalStatus.ACTIVE, Instant.now()))
        val engine = AuthorityEngine(grants, principals, "t")
        val local = LocalProcessExecutionProvider(shell = "/bin/sh", allowedRoots = listOf(File(root, "trees")))
        val launcher = GuardedLauncher(
            LaunchAuthority { id, t, src ->
                if (requireConfirmation) AuthorityDecision.RequireConfirmation("d", id, "agent.local", t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), "C", "p", Instant.now(), "g", "prompt")
                else engine.evaluate(id, when (src) { LaunchSource.AGENT -> "agent.local"; LaunchSource.LOOP -> "loop.local"; else -> "user.local" }, t.capabilityId, ResourceScope(ResourceKind.EXECUTION_TARGET, t.targetId), RunGrants.PURPOSE)
            },
            ProviderResolver { if (it == RunTarget.Local) local as ExecutionProvider else null }, ReceiptSink { },
        )
        service = ProjectCommandService(registry, { PrivateProjectWorkspace(it.id, registry.directoryOf(it)) }, ProjectRunner({ r, c -> launcher.launch(r, c) }, { launcher.preflight(it) }, null)) { t ->
            val g = RunGrants.defaultGrantFor(t, "loop.local", Instant.now(), RunGrants.ONE_START)
            grants.add(g); { grants.removeById(g.grantId) }
        }
    }

    @Test fun `a loop starts exactly the command it has a yes for, days later too, and nothing is left open behind it`() {
        val yes = setOf(LoopCommands.made("cat hello.txt", "phone", null, service::homeOf).key)
        val port = service.forLoop(yes)
        fun go(cmd: String, project: String? = null) = runBlocking { port.run(LaunchSource.LOOP, cmd, "phone", project, 20) }
        assertEquals(CommandOutcome.Kind.SUCCEEDED, go("cat hello.txt").kind)
        assertEquals(CommandOutcome.Kind.SUCCEEDED, go("cat hello.txt", "demo").kind)
        assertTrue(grants.grantsForPrincipal("loop.local").isEmpty())
        val other = go("cat hello.txt; ls")
        assertEquals(CommandOutcome.Kind.REFUSED, other.kind); assertTrue(other.text, "Run by itself" in other.text)
        assertEquals(CommandOutcome.Kind.UNAVAILABLE, go("cat hello.txt", "nope").kind)
        // Another project is the usual one now, so the same words would run somewhere else.
        registry.reserve("a first one", null).also { registry.directoryOf(it).mkdirs(); registry.commit(it) }
        assertEquals(CommandOutcome.Kind.REFUSED, go("cat hello.txt").kind)
        assertEquals("the plain door stays shut", CommandOutcome.Kind.REFUSED, run(LaunchSource.LOOP, "cat hello.txt", project = "demo").kind)
    }

    private fun allow(principal: String) = grants.add(RunGrants.defaultGrantFor(RunTarget.Local, principal, Instant.now()))
    private fun run(src: LaunchSource, cmd: String, target: String = "phone", project: String? = null, wait: Int = 20) = runBlocking { service.run(src, cmd, target, project, wait) }

    @Test fun `the agent is refused until the user allows the AGENT - the user's own permission is not enough - and the refusal says how`() {
        allow("user.local")
        val r = run(LaunchSource.AGENT, "cat hello.txt")
        assertEquals(CommandOutcome.Kind.REFUSED, r.kind); assertTrue(r.text, r.text.contains("allowed the agent") && r.text.contains("Run"))
        allow("agent.local")
        val ok = run(LaunchSource.AGENT, "cat hello.txt")
        assertEquals(ok.text, CommandOutcome.Kind.SUCCEEDED, ok.kind); assertTrue(ok.text.contains("hi there"))
    }

    @Test fun `loops need their own grant too, and see untrusted-output semantics through the tool`() {
        allow("user.local")
        val tool = RunCommandTool(service)
        assertEquals(ToolSideEffect.EXECUTE, tool.sideEffect)
        val refused = runBlocking { tool.invoke(mapOf("command" to "cat hello.txt")) }
        assertTrue(refused is ToolOutcome.Failed && refused.reason.contains("refused"))
        allow("loop.local")
        val ok = runBlocking { tool.invoke(mapOf("command" to "cat hello.txt")) }
        assertTrue(ok is ToolOutcome.Ok && ok.text.contains("hi there"))
    }

    @Test fun `a target that needs the user's own confirmation is refused to a caller that cannot show a prompt`() {
        requireConfirmation = true
        val r = run(LaunchSource.AGENT, "true")
        assertEquals(CommandOutcome.Kind.REFUSED, r.kind); assertTrue(r.text.contains("confirm each run themselves"))
    }

    @Test fun `failures, unknown names and long runs are reported as what they are`() {
        allow("agent.local")
        assertEquals(CommandOutcome.Kind.FAILED, run(LaunchSource.AGENT, "echo oops >&2; exit 4").also { assertTrue(it.text.contains("oops")) }.kind)
        assertEquals(CommandOutcome.Kind.UNAVAILABLE, run(LaunchSource.AGENT, "true", target = "mainframe").kind)
        assertEquals(CommandOutcome.Kind.UNAVAILABLE, run(LaunchSource.AGENT, "true", project = "nope").kind)
        assertEquals(CommandOutcome.Kind.UNAVAILABLE, run(LaunchSource.AGENT, "true", target = "termux").kind)   // no Termux provider wired here
        val still = run(LaunchSource.AGENT, "sleep 6", wait = 1)
        assertEquals(CommandOutcome.Kind.STILL_RUNNING, still.kind); assertTrue(still.text.contains("Do not start it again"))
    }

    @Test fun `a program that isn't there is not told as tests that failed`() {
        allow("agent.local")
        val r = run(LaunchSource.AGENT, "PATH=/nowhere cargo test")
        assertEquals(r.text, CommandOutcome.Kind.UNAVAILABLE, r.kind)
        assertTrue(r.text, "pkg install -y rust" in r.text && "not a fault in the code" in r.text)
    }

    @Test fun `people do not use this door`() {
        try { run(LaunchSource.RUN_PANEL, "true"); org.junit.Assert.fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun `the agent tool is a per-call-consent write tool and rejects bad input before anything runs`() {
        val reg = ProjectRunTools.register(ToolRegistry(), service)
        val spec = reg.get("run_command")!!
        assertEquals(SideEffect.WRITE_LOCAL, spec.effect); assertEquals(Consent.PER_CALL, ConsentPolicy().forEffect(spec.effect))
        fun exec(body: String?, args: Map<String, String> = emptyMap()) = (reg.validate(RawCall(0, "run_command", args, body)) as ToolRegistry.Validated.Ok).let { v -> runBlocking { v.spec.execute(v.args) } }
        assertFalse(exec("   ").ok); assertFalse(exec("x".repeat(5000)).ok)
        allow("agent.local")
        val r = exec("cat hello.txt", mapOf("target" to "phone", "wait" to "10"))
        assertTrue(r.summary + r.data, r.ok && r.data.contains("hi there"))
        assertTrue(reg.validate(RawCall(0, "run_command", emptyMap(), null)) is ToolRegistry.Validated.Bad)
    }

    @Test fun `the describe-only registry knows the tool so imported loops are described, but it can run nothing`() {
        val t = LoopTools.describeOnly.find("run_command")!!
        assertEquals("termux: make", t.summarize(mapOf("command" to "make", "target" to "termux")))
        assertNotNull(t.validate(mapOf("command" to "")));  assertNull(t.validate(mapOf("command" to "make")))
        assertNotNull(t.validate(mapOf("command" to "make", "target" to "mainframe")))
        val o = runBlocking { t.invoke(mapOf("command" to "make")) }
        assertTrue(o is ToolOutcome.Failed)
        assertEquals(emptyList<String>(), t.hosts(mapOf("command" to "make")))
    }
}
