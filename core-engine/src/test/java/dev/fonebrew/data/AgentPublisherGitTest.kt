package dev.fonebrew.data

import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.PublishChoice
import dev.fonebrew.domain.agent.PublishPlanner
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitRequest
import dev.fonebrew.domain.gitcore.GitTestSupport
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.gitcore.transport.GitHttpFixture
import dev.fonebrew.domain.gitcore.transport.JdkHttpTransport
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The agent reading and publishing where files come by Git: a real Git server, and a stand-in for the web API. */
class AgentPublisherGitTest {
    private lateinit var server: GitHttpFixture
    private val asked = mutableListOf<GitRequest>()
    private val api = object : GitTransport() {
        override suspend fun execute(req: GitRequest): Resp {
            asked += req
            return Resp(201, """{"iid":4,"state":"opened","draft":true,"web_url":"https://gitlab.com/me/notes/-/merge_requests/4"}""")
        }
    }
    private val lab = GitHost("h", "Mine", GitHostKind.GITLAB, "", "me", "notes", "main", "Me", "me@example.org")
    private lateinit var mirrors: GitMirrors

    @Before fun up() {
        assumeTrue(GitTestSupport.gitAvailable())
        server = GitHttpFixture().also { it.createBare("notes.git") }
        val fs = JvmFileSystem()
        // Whatever the host's own address is, this test's server answers for it.
        mirrors = GitMirrors(GitTestSupport.tempDir("mirrors"), fs) { _, _ -> GitClient(fs, { JdkHttpTransport(server.url("notes.git")) }) }
    }
    @After fun down() { if (::server.isInitialized) server.close() }

    private fun git(vararg a: String) = GitTestSupport.git(server.bare("notes.git"), *a).trim()
    private suspend fun seed() = mirrors.of(lab, "t").let { it.refresh(); it.commit(mapOf("src/a.txt" to "old".toByteArray(), "gone.txt" to "x".toByteArray()), "Start") }
    private val change = ChangeSet(listOf(FileChange("src/a.txt", "old", "new"), FileChange("gone.txt", "x", "")))

    private suspend fun publish(host: GitHost, choice: PublishChoice) = AgentPublisher(api, mirrors = mirrors).publish(
        host, "t", (PublishPlanner.plan(choice, change, host) as PublishPlanner.PlanResult.Ready).plan, "Agent: tidy", EngineBadge("Local", false), null,
    )

    @Test fun `it reads folders and files, and says what isn't there`() = runBlocking {
        seed()
        val repo = agentRepoFor(api, mirrors, lab, "t")
        assertEquals(listOf("gone.txt" to false, "src" to true), (repo.list("") as RepoOutcome.Ok).value.map { it.name to it.isDir })
        assertEquals("old", (repo.read("src/a.txt") as RepoOutcome.Ok).value)
        assertTrue(repo.read("nope.txt") is RepoOutcome.Missing)
        assertTrue(repo.read("../x") is RepoOutcome.Failed)
        assertTrue("nothing went to the web API", asked.isEmpty())
    }

    @Test fun `a new branch goes up with its commit, then one merge request is opened`() = runBlocking {
        seed()
        val out = publish(lab, PublishChoice.BranchAndPr("fonebrew/agent/tidy-1"))
        assertEquals(4, out.pullRequest!!.number)
        assertEquals("new", git("show", "fonebrew/agent/tidy-1:src/a.txt"))
        assertEquals("src/a.txt", git("ls-tree", "-r", "--name-only", "fonebrew/agent/tidy-1"))
        assertEquals("old", git("show", "main:src/a.txt"))
        assertEquals(git("rev-parse", "fonebrew/agent/tidy-1"), out.headSha)
        assertEquals("https://gitlab.com/api/v4/projects/me%2Fnotes/merge_requests", asked.single().url)
    }

    @Test fun `a plain address gets the branch and nothing is asked of a web API`() = runBlocking {
        val plain = lab.copy(kind = GitHostKind.PLAIN, baseUrl = "https://box.example.org/notes.git")
        mirrors.of(plain, "t").let { it.refresh(); it.commit(mapOf("src/a.txt" to "old".toByteArray(), "gone.txt" to "x".toByteArray()), "Start") }
        val out = publish(plain, PublishChoice.BranchAndPr("fonebrew/agent/tidy-2"))
        assertNull(out.pullRequest); assertNull(out.pullRequestProblem)
        assertEquals("new", git("show", "fonebrew/agent/tidy-2:src/a.txt"))
        assertTrue(asked.isEmpty())
    }

    @Test fun `a commit straight to the branch stops when someone else pushed first`() = runBlocking {
        seed()
        agentRepoFor(api, mirrors, lab, "t").read("src/a.txt")
        val fs = JvmFileSystem()
        GitMirrors(GitTestSupport.tempDir("theirs"), fs) { _, _ -> GitClient(fs, { JdkHttpTransport(server.url("notes.git")) }) }
            .of(lab, "t").let { it.refresh(); it.commit(mapOf("src/a.txt" to "theirs".toByteArray()), "Theirs") }
        assertTrue(runCatching { publish(lab, PublishChoice.Direct) }.isFailure)
        assertEquals("theirs", git("show", "main:src/a.txt"))
    }

    @Test fun `a note that can't be written doesn't undo a push, and publishing again leaves one commit`() = runBlocking {
        seed()
        val plan = (PublishPlanner.plan(PublishChoice.Direct, change, lab) as PublishPlanner.PlanResult.Ready).plan
        suspend fun go() = AgentPublisher(api, noRoomForNotes(), mirrors = mirrors).publish(lab, "t", plan, "Agent: tidy", EngineBadge("Local", false), null)
        val first = go()
        assertEquals(git("rev-parse", "main"), first.headSha)
        mirrors.of(lab, "t").refresh()
        assertTrue(go().allThere)
        assertEquals("the start and the one change", "2", git("rev-list", "--count", "main"))
    }
}
