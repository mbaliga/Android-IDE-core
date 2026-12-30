package dev.fonebrew.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundTimeTest {
    @Test fun `work waits from the moment the time is up until the app is opened`() = runBlocking {
        val t = BackgroundTime()
        t.whenAllowed()
        assertFalse(t.startsAfresh())
        t.ranOut()
        val step = async { t.whenAllowed(); "went on" }
        delay(20)
        assertFalse(step.isCompleted)
        assertTrue(t.startsAfresh())
        assertEquals("went on", step.await())
        t.whenAllowed()
    }

    @Test fun `a quick answer keeps hold, a slow one lets go and takes hold again`() = runBlocking {
        val held = ArrayList<Boolean>()
        assertTrue(lettingGo(held::add, patience = 60_000) { true })
        assertEquals(emptyList<Boolean>(), held)
        val answer = CompletableDeferred<Boolean>()
        val q = async { lettingGo(held::add, patience = 1) { answer.await() } }
        delay(50)
        assertEquals(listOf(false), held)
        answer.complete(true)
        assertTrue(q.await())
        assertEquals(listOf(false, true), held)
    }

    @Test fun `stopping while a question stands takes hold of nothing again`() = runBlocking {
        val held = ArrayList<Boolean>()
        val q = async { lettingGo(held::add, patience = 1) { CompletableDeferred<Boolean>().await() } }
        delay(50); yield()
        q.cancelAndJoin()
        assertEquals(listOf(false), held)
    }
}
