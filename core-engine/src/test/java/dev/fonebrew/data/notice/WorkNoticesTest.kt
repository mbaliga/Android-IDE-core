package dev.fonebrew.data.notice

import dev.fonebrew.data.BackgroundJobs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkNoticesTest {
    private fun job(id: String, kind: String = "loop", done: Boolean = false, failed: Boolean = false, label: String = "Weekly scaffold check") =
        BackgroundJobs.Job(id, label, kind, startedAt = 1, finishedAt = if (done) 2 else null, failed = failed)

    @Test fun `chats that were held back are told once, even after a try that failed for another reason`() {
        val held = (dev.fonebrew.domain.backup.ChatReaders.byItself("me/notes", dev.fonebrew.domain.backup.Readers.EVERYONE, null) as dev.fonebrew.domain.backup.ChatReaders.Answer.Hold).why
        val n = WorkNotices.chatsHeld("it couldn't be reached.", held)!!
        assertEquals("Your chats weren't sent", n.title); assertEquals(true, n.text.startsWith("Anyone can read me/notes now")); assertEquals(false, "notes" in n.quiet)
        assertEquals(null, WorkNotices.chatsHeld(held, held)); assertEquals(null, WorkNotices.chatsHeld(null, "it couldn't be reached.")); assertEquals(null, WorkNotices.chatsHeld(held, null))
    }

    @Test
    fun `a copy that keeps failing says so once`() {
        assertEquals("Your copy wasn't saved", WorkNotices.copyFailed(null, "that folder can't be reached.")?.title)
        assertEquals("That folder can't be reached.", WorkNotices.copyFailed(null, "that folder can't be reached.")?.text)
        assertEquals(null, WorkNotices.copyFailed("still", "still"))
        assertEquals(null, WorkNotices.copyFailed("was", null))
    }

    @Test fun `only what just ended counts, once`() {
        val running = listOf(job("a"), job("b"), job("old", done = true))
        val after = listOf(job("a", done = true), job("b"), job("old", done = true))
        assertEquals(listOf("a"), WorkNotices.ended(running, after).map { it.id })
        assertTrue(WorkNotices.ended(after, after).isEmpty())
    }

    @Test fun `a job that started and ended between two looks was never waited for`() {
        assertTrue(WorkNotices.ended(emptyList(), listOf(job("a", done = true))).isEmpty())
    }

    @Test fun `an agent with changes asks for the review, and one with none does not`() {
        assertEquals("Your review is needed", WorkNotices.of(job("a", "agent", done = true), changes = 3).title)
        assertEquals("The agent has finished", WorkNotices.of(job("a", "agent", done = true), changes = 0).title)
        assertEquals("The agent stopped", WorkNotices.of(job("a", "agent", done = true, failed = true)).title)
    }

    @Test fun `suggestions for a project lead back to the projects`() {
        assertEquals(WorkNotice.Opens.PROJECTS, WorkNotices.of(job("a", "agent-suggest", done = true)).opens)
        assertEquals("The agent stopped", WorkNotices.of(job("a", "agent-suggest", done = true, failed = true)).title)
        assertEquals(WorkNotice.Opens.PROJECTS, WorkNotices.paused(listOf(job("a", "agent-suggest")), answering = false, downloading = false)?.opens)
    }

    @Test fun `a locked phone never shows the name`() {
        for (failed in listOf(true, false)) {
            val n = WorkNotices.of(job("a", done = true, failed = failed))
            assertEquals("Weekly scaffold check", n.title)
            assertFalse(n.quiet.contains("scaffold"))
        }
    }

    @Test fun `when Android's hours run out only someone with work under way is told`() {
        assertEquals(null, WorkNotices.paused(listOf(job("a", done = true)), answering = false, downloading = false))
        assertEquals(null, WorkNotices.paused(listOf(job("a").copy(waiting = true)), answering = false, downloading = false))
        assertEquals(WorkNotice.Opens.PROJECTS, WorkNotices.paused(listOf(job("a", "agent-project")), answering = false, downloading = false)?.opens)
        assertEquals(WorkNotice.Opens.CHAT, WorkNotices.paused(emptyList(), answering = false, downloading = true)?.opens)
    }
}
