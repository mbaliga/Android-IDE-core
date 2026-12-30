package dev.fonebrew.domain.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CancelTokenTest {
    private class Taken : IllegalStateException("taken")

    @Test fun `a wait for a silent model ends when the person stops`() = runBlocking {
        val token = CancelToken()
        val waiting = CompletableDeferred<Unit>()
        var let = false
        val run = launch(Dispatchers.Default) { token.untilStopped { try { waiting.complete(Unit); awaitCancellation() } finally { let = true } } }
        withTimeout(10_000) { waiting.await(); token.cancel(); run.join() }
        assertTrue(let)
        assertFalse("stopping the model doesn't cancel the run, which still has to say how it ended", run.isCancelled)
    }

    @Test fun `it changes nothing for work that ends or fails by itself`() = runBlocking {
        val token = CancelToken()
        var done = 0
        token.untilStopped { done++ }
        val thrown = runCatching { token.untilStopped { throw Taken() } }.exceptionOrNull()
        assertTrue("$thrown", thrown is Taken)
        assertFalse(token.isCancelled)
        assertEquals(1, done)
    }

    @Test fun `nothing is begun once it is stopped`() = runBlocking {
        val token = CancelToken().apply { cancel(); cancel() }
        var begun = false
        token.untilStopped { begun = true }
        assertFalse(begun)
    }

    @Test fun `ending the whole run still ends it`() = runBlocking {
        val token = CancelToken()
        val waiting = CompletableDeferred<Unit>()
        val run = launch(Dispatchers.Default) { token.untilStopped { waiting.complete(Unit); awaitCancellation() } }
        withTimeout(10_000) { waiting.await(); run.cancelAndJoin() }
        assertTrue(run.isCancelled)
    }
}
