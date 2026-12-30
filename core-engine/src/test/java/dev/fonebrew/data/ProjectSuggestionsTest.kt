package dev.fonebrew.data

import dev.fonebrew.data.project.PrivateProjectWorkspace
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.data.project.SuggestionFile
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentRepo
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.project.Draft
import dev.fonebrew.domain.project.DraftJournal
import dev.fonebrew.domain.record.RunEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Suggestions on real files; only what the model says is made up. */
class ProjectSuggestionsTest {
    @get:Rule val folder = TemporaryFolder()

    private val one = ProjectRecord("p1", "Notes", "notes", null, 0)
    private val two = ProjectRecord("p2", "Other", "other", null, 0)
    private val drafts = object : DraftJournal {
        val held = HashMap<String, Draft>()
        override fun put(draft: Draft): Boolean { held[draft.path] = draft; return true }
        override fun get(path: String): Draft? = held[path]
        override fun clear(path: String) { held -= path }
    }
    private val awake = ArrayList<Boolean>()
    private val recorded = ArrayList<Pair<String?, List<RunEvent>>>()
    private var answer = CompletableDeferred<Result<AgentRepoRunner.Proposal>>()
    private var saw: AgentRepo? = null

    private fun dir(p: ProjectRecord) = File(folder.root, p.dirName).apply { mkdirs() }
    private fun kept(p: ProjectRecord) = File(folder.root, "suggestions/${p.id}.json")

    /** The app as it is each time it starts: the files stay, everything in memory is new. */
    private fun app() = ProjectSuggestions(
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        run = { repo, _, _, _, _ -> saw = repo; answer.await() },
        jobs = BackgroundJobs(), workspaceOf = { PrivateProjectWorkspace(it.id, dir(it)) }, journalOf = { drafts },
        keptOf = { SuggestionFile(kept(it)) }, recordApplied = { id, _, what -> recorded += id to what },
        keepAlive = { awake += it }, io = Dispatchers.Unconfined,
    )

    private val changes = ChangeSet(listOf(FileChange("a.txt", "a\n", "A\n"), FileChange("b.txt", "b\n", "B\n")))
    private fun files() { File(dir(one), "a.txt").writeText("a\n"); File(dir(one), "b.txt").writeText("b\n") }
    private fun text(name: String) = File(dir(one), name).readText()
    private fun ProjectSuggestions.go(p: ProjectRecord = one) = start(p, "Shout", "m", onDevice = true, budgets = AgentBudgets())
    private fun suggests(c: ChangeSet = changes) { answer.complete(Result.success(AgentRepoRunner.Proposal(c, listOf("a.txt"), "Done", null, "rec"))) }

    @Test fun `the run holds the phone awake and belongs to nobody's screen`() {
        files()
        val s = app()
        assertTrue(s.go())
        assertEquals(listOf(true), awake)
        assertEquals(one, s.running.value)
        assertFalse("one at a time", s.go(two))
        suggests()
        assertEquals(listOf(true, false), awake)
        assertNull(s.running.value)
        assertTrue(s.of(one).state.value.waiting)
        assertEquals("nothing is written by itself", "a\n", text("a.txt"))
        assertTrue(kotlinx.coroutines.runBlocking { saw!!.read("a.txt") } is RepoOutcome.Ok)
    }

    @Test fun `a suggestion is there after the app was closed, until it is written`() {
        files(); app().also { it.go(); suggests() }
        val s = app()
        val now = s.of(one).state.value
        assertTrue(now.waiting)
        assertEquals("Shout", now.ask?.objective)
        assertEquals(changes, now.proposal?.changeSet)
        s.write(one, changes)
        assertEquals("A\n" to "B\n", text("a.txt") to text("b.txt"))
        assertEquals(listOf("a.txt is written", "b.txt is written"), s.of(one).state.value.said)
        assertEquals("rec", recorded.single().first)
        assertEquals(2, recorded.single().second.size)
        assertFalse(s.of(one).state.value.waiting)
        assertFalse(app().of(one).state.value.waiting)
    }

    @Test fun `a file that changed while it waited is left alone, and its change goes on waiting`() {
        files(); app().also { it.go(); suggests() }
        File(dir(one), "a.txt").writeText("mine\n")
        val s = app()
        s.write(one, changes)
        assertEquals("mine\n" to "B\n", text("a.txt") to text("b.txt"))
        assertEquals("a.txt changed since the agent read it, so it was left alone", s.of(one).state.value.said.first())
        assertEquals(listOf("b.txt"), recorded.single().second.filterIsInstance<RunEvent.FileTouch>().map { it.path })
        assertEquals(listOf("a.txt"), app().of(one).state.value.proposal?.changeSet?.effective?.map { it.path })
    }

    @Test fun `putting it away and deleting the project both end it for good`() {
        files(); app().also { it.go(); suggests(); it.of(one).clear() }
        assertFalse(app().of(one).state.value.waiting)
        answer = CompletableDeferred()
        val s = app()
        s.go(two)
        s.forget(two)
        assertNull(s.running.value)
        assertFalse(kept(two).exists())
    }

    @Test fun `a run cut off in the middle says so once and holds nothing back`() {
        files(); app().go()
        val s = app()
        assertTrue(s.of(one).state.value.status!!.contains("closed before it finished"))
        assertFalse(s.of(one).state.value.busy)
        assertNull(app().of(one).state.value.ask)
        assertTrue(s.go())
    }
}
