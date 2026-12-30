package dev.fonebrew.domain.project

import dev.fonebrew.data.gitcore.GitTransports
import dev.fonebrew.data.project.FileDraftJournal
import dev.fonebrew.data.project.PrivateProjectWorkspace
import dev.fonebrew.domain.agent.ConsentGate
import dev.fonebrew.domain.agent.ConsentPolicy
import dev.fonebrew.domain.agent.RawCall
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.agent.ToolRegistry
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.gitcore.GitTestSupport
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.client.ClientEnv
import dev.fonebrew.domain.gitcore.client.ClientEnv.seed
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.gitcore.transport.CredentialProvider
import dev.fonebrew.domain.gitcore.transport.GitHttpFixture
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProjectAgentTest {
    private lateinit var base: File
    private lateinit var ws: PrivateProjectWorkspace
    private lateinit var journal: FileDraftJournal

    @Before fun setUp() {
        base = Files.createTempDirectory("agent").toFile().also { it.deleteOnExit() }
        ws = PrivateProjectWorkspace("p", File(base, "p")); journal = FileDraftJournal(File(base, "d"))
    }

    @Test fun `agent repo lists and reads local files but never exposes git internals or binaries`() = runBlocking<Unit> {
        File(base, "p/.git").mkdirs(); File(base, "p/.git/config").writeText("secret")
        ws.write("src/a.kt", "fun a() {}\n".toByteArray()); ws.write("bin.dat", byteArrayOf(0, 1, 2))
        val repo = ProjectAgentRepo(ws)
        val root = (repo.list("") as RepoOutcome.Ok).value
        assertEquals(listOf("src", "bin.dat"), root.map { it.name })
        assertEquals("fun a() {}\n", (repo.read("src/a.kt") as RepoOutcome.Ok).value)
        assertTrue(repo.read("bin.dat") is RepoOutcome.Failed)
        assertTrue(repo.read("nope.txt") is RepoOutcome.Missing)
        assertTrue(repo.read("../x") is RepoOutcome.Failed)
    }

    @Test fun `applier writes reviewed changes only when the file still equals what the agent read`() {
        ws.write("a.txt", "one\n".toByteArray()); ws.write("b.txt", "bee\n".toByteArray()); ws.write("gone.txt", "bye\n".toByteArray())
        val applier = ProjectEditApplier(ws, journal)
        val res = applier.apply(ChangeSet(listOf(
            FileChange("a.txt", "one\n", "ONE\n"),          // fine
            FileChange("b.txt", "STALE-READ\n", "BEE\n"),   // file changed since the agent read it
            FileChange("new/c.txt", "", "created\n"),         // create
            FileChange("gone.txt", "bye\n", ""),              // delete
            FileChange("../evil.txt", "", "x"),               // escape attempt
            FileChange(".git/config", "", "x"),               // protected
        )))
        assertEquals(ProjectEditApplier.Result.Applied("a.txt", true), res[0])
        assertEquals(ProjectEditApplier.Result.Stale("b.txt"), res[1])
        assertEquals(ProjectEditApplier.Result.Applied("new/c.txt", true), res[2])
        assertEquals(ProjectEditApplier.Result.Applied("gone.txt", true), res[3])
        assertTrue(res[4] is ProjectEditApplier.Result.Failed)
        assertTrue(res[5] is ProjectEditApplier.Result.Failed)
        assertEquals("ONE\n", File(base, "p/a.txt").readText()); assertEquals("bee\n", File(base, "p/b.txt").readText())
        assertFalse(File(base, "p/gone.txt").exists()); assertFalse(File(base, "evil.txt").exists())
        // create never clobbers
        assertEquals(ProjectEditApplier.Result.Stale("a.txt"), applier.apply(ChangeSet(listOf(FileChange("a.txt", "", "x\n"))))[0])
    }

    @Test fun `putting everything back empties a file that was empty, and takes away only what wasn't there`() {
        ws.write("empty.txt", "said\n".toByteArray()); ws.write("new.txt", "said\n".toByteArray())
        val c = dev.fonebrew.domain.project.RunChanges(mapOf("empty.txt" to "", "new.txt" to null), mapOf("empty.txt" to "said\n", "new.txt" to "said\n"))
        assertTrue(c.keep(ChangeSet(emptyList()), ProjectEditApplier(ws, journal)).all { it is ProjectEditApplier.Result.Applied })
        assertEquals("", File(base, "p/empty.txt").readText()); assertFalse(File(base, "p/new.txt").exists())
        assertTrue(c.all().effective.isEmpty())
    }

    @Test fun `an approved hunk enters the editor's OPEN buffer as an undoable unsaved edit`() {
        ws.write("a.txt", "x\ny\n".toByteArray())
        val open = (DocumentSession.open(ws, "a.txt", journal) as DocumentSession.Companion.Opened.Ok).session
        val applier = ProjectEditApplier(ws, journal, openSession = { if (it == "a.txt") open else null })
        val r = applier.apply(ChangeSet(listOf(FileChange("a.txt", "x\ny\n", "x\nY\n"))))
        assertEquals(ProjectEditApplier.Result.Applied("a.txt", false), r[0])
        assertEquals("x\ny\n", File(base, "p/a.txt").readText())   // not on disk until the user saves
        assertEquals("x\nY\n", open.text); assertTrue(open.isDirty)
        assertTrue(open.save() is SaveOutcome.Saved)
        assertEquals("x\nY\n", File(base, "p/a.txt").readText())
    }

    // ---- git tools through the agent's real tool registry and consent policy ------------------

    private lateinit var fx: GitHttpFixture
    @After fun tearDown() { if (::fx.isInitialized) fx.close() }

    @Test fun `git tools obey consent classes and never offer destructive operations`() = runBlocking<Unit> {
        assumeTrue(ClientEnv.available)
        fx = GitHttpFixture(); seed(fx, "r.git")
        val git = ProjectGit(GitClient(JvmFileSystem(), GitTransports(CredentialProvider.NONE)))
        val dir = File(base, "clone"); git.clone(fx.url("r.git"), dir.path).toList()
        val registry = ProjectGitTools.register(ToolRegistry(), git, dir.path) { Identity("Agent", "agent@x.test") }
        assertEquals(setOf("git_status", "git_stage", "git_commit", "git_pull", "git_push"), registry.all.map { it.name }.toSet())
        assertEquals(dev.fonebrew.domain.agent.SideEffect.READ_LOCAL, registry.get("git_status")!!.effect)
        assertEquals(dev.fonebrew.domain.agent.SideEffect.WRITE_LOCAL, registry.get("git_commit")!!.effect)
        assertEquals(dev.fonebrew.domain.agent.SideEffect.NETWORK, registry.get("git_push")!!.effect)
        // default policy: reads auto, writes and network ask per call
        val policy = ConsentPolicy()
        assertEquals(dev.fonebrew.domain.agent.Consent.AUTO, policy.forEffect(registry.get("git_status")!!.effect))
        assertEquals(dev.fonebrew.domain.agent.Consent.PER_CALL, policy.forEffect(registry.get("git_commit")!!.effect))
        assertEquals(dev.fonebrew.domain.agent.Consent.PER_CALL, policy.forEffect(registry.get("git_push")!!.effect))

        fun run(name: String, body: String? = null): dev.fonebrew.domain.agent.ToolResult {
            val v = registry.validate(RawCall(0, name, emptyMap(), body)) as ToolRegistry.Validated.Ok
            return runBlocking { v.spec.execute(v.args) }
        }
        ws2(dir).write("agent.txt", "by the agent\n".toByteArray())
        assertTrue(run("git_status").data.contains("?? agent.txt"))
        assertTrue(run("git_stage", "agent.txt\n").ok)
        assertFalse("path escape refused before git is touched", run("git_stage", "../../etc/passwd").ok)
        assertFalse("empty message refused", run("git_commit", "  ").ok)
        assertTrue(run("git_commit", "agent: add file").ok)
        assertTrue(run("git_push").ok)
        assertEquals("agent: add file", GitTestSupport.git(fx.bare("r.git"), "log", "--format=%s", "-n1", "main").trim())
        assertEquals("Agent", GitTestSupport.git(fx.bare("r.git"), "log", "--format=%an", "-n1", "main").trim())
    }

    private fun ws2(dir: File) = PrivateProjectWorkspace("c", dir)

    @Test fun `a file with words that aren't saved is left alone, and the words stay`() {
        ws.write("a.txt", "one\n".toByteArray()); ws.write("b.txt", "bee\n".toByteArray())
        journal.put(Draft("a.txt", null, "one, and more\n", 1)); journal.put(Draft("b.txt", null, "bee, and more\n", 1))
        val res = ProjectEditApplier(ws, journal).apply(ChangeSet(listOf(FileChange("a.txt", "one\n", "ONE\n"), FileChange("b.txt", "bee\n", ""))))
        assertTrue(res.all { it is ProjectEditApplier.Result.Failed })
        assertEquals("one\n", File(base, "p/a.txt").readText()); assertEquals("bee\n", File(base, "p/b.txt").readText())
        assertEquals("one, and more\n", journal.get("a.txt")!!.text); assertEquals("bee, and more\n", journal.get("b.txt")!!.text)
    }
}
