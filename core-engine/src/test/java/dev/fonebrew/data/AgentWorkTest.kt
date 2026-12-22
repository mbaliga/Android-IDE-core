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
