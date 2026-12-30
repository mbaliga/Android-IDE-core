package dev.fonebrew.domain.stream

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

/** The shape both engines have: another thread hands over pieces as fast as they come, and the reader is slow. */
class PiecesTest {
    private val many = 5_000

    private fun answer(end: Throwable? = null) = pieces<Int> {
        val writer = thread(isDaemon = true) { repeat(many) { trySend(it) }; close(end) }
        awaitClose { writer.interrupt() }
    }

    @Test fun `a slow reader gets every piece in order`() = runBlocking {
        val got = ArrayList<Int>()
        withTimeout(30_000) { answer().collect { if (it % 100 == 0) Thread.sleep(1); got += it } }
        assertEquals((0 until many).toList(), got)
    }

    @Test fun `everything that came before it broke off is still handed over`() = runBlocking {
        val got = ArrayList<Int>()
        val broke = runCatching { answer(IllegalStateException("cut")).collect { if (it % 100 == 0) Thread.sleep(1); got += it } }.exceptionOrNull()
        assertEquals("cut", broke?.message)
        assertEquals(many, got.size)
    }

    @Test fun `nothing is lost behind what the agent puts on top of it`() = runBlocking {
        val got = answer().transformWhile { emit(it); if (it % 100 == 0) Thread.sleep(1); it < 3_000 }.toList()
        assertEquals((0..3_000).toList(), got)
        assertEquals(70, answer().take(70).toList().size)
    }

    @Test fun `stopping while pieces wait ends the writer and doesn't hang`() = runBlocking {
        val closed = CompletableDeferred<Unit>()
        val begun = CompletableDeferred<Unit>()
        val job = launch(kotlinx.coroutines.Dispatchers.Default) {
            pieces<Int> {
                val writer = thread(isDaemon = true) { while (!Thread.currentThread().isInterrupted) if (trySend(1).isFailure) break }
                awaitClose { writer.interrupt(); writer.join(5_000); closed.complete(Unit) }
            }.collect { begun.complete(Unit); kotlinx.coroutines.delay(5) }
        }
        withTimeout(10_000) { begun.await(); job.cancelAndJoin(); closed.await() }
        assertTrue(job.isCancelled)
    }
}
