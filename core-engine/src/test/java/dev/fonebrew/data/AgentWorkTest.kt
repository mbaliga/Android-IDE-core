package dev.fonebrew.data

import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.diff.ChangeSet
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentWorkTest {
    private val answer = CompletableDeferred<Result<AgentRepoRunner.Proposal>>()
    private val jobs = BackgroundJobs()
    private val review = AgentReviewHolder()
    private val awake = mutableListOf<Boolean>()
    private var token: CancelToken? = null
    private val work = AgentWork(
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        run = { _, cancel, _ -> token = cancel; answer.await() },
        jobs = jobs, review = review, keepAlive = { awake += it },
    )

    private fun ask(words: String = "Rename the flag") = AgentWork.Ask(words, emptyList(), "m", onDevice = true, budgets = AgentBudgets())
    private fun proposal() = AgentRepoRunner.Proposal(ChangeSet(emptyList()), emptyList(), "raw")

    @Test fun `the run and its proposal are kept with nobody watching`() {
        assertTrue(work.start(ask()))
        assertTrue(work.state.value.busy)
        assertEquals(1, jobs.jobs.value.count { it.finishedAt == null })
        answer.complete(Result.success(proposal()))
        val s = work.state.value
        assertFalse(s.busy)
        assertNotNull(s.proposal)
        assertEquals("Rename the flag", s.ask?.objective)
        assertNotNull(review.pending.value)
        assertFalse(jobs.jobs.value.single().failed)
        assertEquals(listOf(true, false), awake)
    }

    private fun kept(file: java.io.File) = dev.fonebrew.data.project.SuggestionFile(file)
    private fun reopened(file: java.io.File, holder: AgentReviewHolder = AgentReviewHolder(), restored: (AgentWork.Ask) -> Unit = {}) = AgentWork(
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), run = { _, _, _ -> answer.await() }, jobs = jobs, review = holder,
        kept = kept(file), restored = restored, io = Dispatchers.Unconfined, clock = { 77 },
    )

    @Test fun `a proposal comes back after the app was closed, for the host it was read from, until it is sent`() {
        val file = java.io.File.createTempFile("suggestion", ".json").apply { delete(); deleteOnExit() }
        val change = ChangeSet(listOf(dev.fonebrew.domain.diff.FileChange("a.txt", "a", "b")))
        reopened(file).start(ask().copy(from = "host-2"))
        answer.complete(Result.success(AgentRepoRunner.Proposal(change, listOf("a.txt"), "raw", null, "rec")))

        var host: String? = null
        val holder = AgentReviewHolder()
        val again = reopened(file, holder) { host = it.from }
        assertEquals("host-2", host)
        assertTrue(again.state.value.waiting)
        assertEquals(change, again.state.value.proposal?.changeSet)
        assertEquals("rec", again.state.value.proposal?.recordId)
        assertEquals("the widget says so too", 77L, holder.pending.value?.proposedAt)

        again.approve(change); again.unapprove()
        assertTrue("going back lets nothing go", reopened(file).state.value.waiting)
        again.approve(change); again.sent()
        assertFalse(again.state.value.waiting)
        assertNull(holder.pending.value)
        assertNull(reopened(file).state.value.ask)
    }

    @Test fun `when only a part was sent the rest goes on waiting with its yes, on disk too`() {
        val file = java.io.File.createTempFile("suggestion", ".json").apply { delete(); deleteOnExit() }
        val a = dev.fonebrew.domain.diff.FileChange("a.txt", "a", "b"); val c = dev.fonebrew.domain.diff.FileChange("c.txt", "", "new")
        val w = reopened(file)
        w.start(ask()); answer.complete(Result.success(AgentRepoRunner.Proposal(ChangeSet(listOf(a, c)), emptyList(), "raw", null, "rec")))
        w.approve(ChangeSet(listOf(a, c)))
        val left = ChangeSet(listOf(c)); w.sentPart(left)
        assertTrue("the page of the next try shows just these", w.state.value.approved === left && w.state.value.waiting)
        assertEquals(left, reopened(file).state.value.proposal?.changeSet)
    }

    @Test fun `a second ask waits its turn, and a run in hand can't be put away`() {
        work.start(ask())
        assertFalse(work.start(ask("Something else")))
        work.clear()
        assertEquals("Rename the flag", work.state.value.ask?.objective)
    }

    @Test fun `stopping asks the step in hand to be the last`() {
        work.start(ask())
        work.stop()
        assertTrue(token!!.isCancelled)
        assertTrue(work.state.value.busy)
    }

    @Test fun `a failure leaves nothing to review and lets the phone sleep`() {
        work.start(ask())
        answer.complete(Result.failure(IllegalStateException("no network")))
        assertNull(work.state.value.proposal)
        assertNull(review.pending.value)
        assertTrue(work.state.value.status!!.contains("no network"))
        assertTrue(jobs.jobs.value.single().failed)
        assertEquals(listOf(true, false), awake)
    }
}
