// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.backup

import dev.fonebrew.domain.backup.CopyEvery
import dev.fonebrew.ui.chatharness.ChatHarness
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GitCopiesByItselfTest {
    private val h = ChatHarness()
    private var now = 10 * DAY
    private val sent = mutableListOf<String>()
    private var answer: Result<Unit> = Result.success(Unit)
    private fun copies() = GitCopiesByItself(h.context, { sent += it; answer }, {}) { now }

    @Test fun `it sends nothing until a person turns it on, then once a day`() = runBlocking {
        val c = copies()
        c.save(); assertEquals(emptyList<String>(), sent)
        c.set("mine", "My chats", CopyEvery.DAY)
        c.save(); c.save(); assertEquals(listOf("mine"), sent)
        now += DAY; c.save(); assertEquals(listOf("mine", "mine"), sent)
    }

    @Test fun `a try that fails says why and is made again at the next look`() = runBlocking {
        val c = copies(); c.set("mine", "My chats", CopyEvery.WEEK)
        answer = Result.failure(IllegalStateException("it needs a token"))
        c.save(); assertEquals("it needs a token.", c.kept.value.failure); assertEquals(0L, c.kept.value.lastAt)
        answer = Result.success(Unit); c.save()
        assertNull(c.kept.value.failure); assertEquals(now, c.kept.value.lastAt)
    }

    @Test fun `it is still on after a restart, and off once the host is taken out`() = runBlocking {
        copies().set("mine", "My chats", CopyEvery.DAY)
        val later = copies(); assertEquals(CopyEvery.DAY, later.kept.value.every)
        later.hostGone("another"); assertEquals(CopyEvery.DAY, later.kept.value.every)
        later.hostGone("mine"); assertNull(copies().kept.value.every)
        later.save(); assertEquals(emptyList<String>(), sent)
    }

    @Test fun `moved to another host while sending, the new one hasn't had anything yet`() = runBlocking {
        lateinit var c: GitCopiesByItself
        c = GitCopiesByItself(h.context, { c.set("other", "Other", CopyEvery.DAY); Result.success(Unit) }, {}) { now }
        c.set("mine", "My chats", CopyEvery.DAY); c.save()
        assertEquals("other", c.kept.value.folder); assertEquals(0L, c.kept.value.lastAt)
    }

    private companion object { const val DAY = 24L * 60 * 60 * 1000 }
}
