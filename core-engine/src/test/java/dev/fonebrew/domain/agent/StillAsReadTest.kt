package dev.fonebrew.domain.agent

import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StillAsReadTest {
    private fun repo(vararg files: Pair<String, String>, broken: Set<String> = emptySet()) = object : AgentRepo {
        override suspend fun list(path: String) = RepoOutcome.Ok(emptyList<RepoEntry>())
        override suspend fun read(path: String): RepoOutcome<String> =
            if (path in broken) RepoOutcome.Failed("HTTP 500") else files.toMap()[path]?.let { RepoOutcome.Ok(it) } ?: RepoOutcome.Missing
    }
    private val changes = ChangeSet(listOf(FileChange("a.txt", "a", "b"), FileChange("gone.txt", "bye", ""), FileChange("new.txt", "", "hello")))
    private fun problem(r: AgentRepo) = runBlocking { StillAsRead.problem(r, changes) }

    @Test fun `files that read as they did may be written`() = assertNull(problem(repo("a.txt" to "a", "gone.txt" to "bye")))

    @Test fun `one that changed, went away or has appeared since stops all of it`() {
        assertEquals("a.txt changed since the agent read it, so nothing was sent. Leave it out, or ask the agent again.", problem(repo("a.txt" to "theirs", "gone.txt" to "bye")))
        assertTrue(problem(repo("gone.txt" to "bye"))!!.startsWith("a.txt changed"))
        assertTrue(problem(repo("a.txt" to "a", "gone.txt" to "bye", "new.txt" to "somebody's"))!!.startsWith("new.txt changed"))
        assertTrue(problem(repo("gone.txt" to "other", "new.txt" to "x"))!!.startsWith("a.txt, gone.txt and new.txt changed"))
    }

    @Test fun `one that already reads as it should is no reason to stop`() =
        assertNull(problem(repo("a.txt" to "b", "gone.txt" to "bye", "new.txt" to "hello")))

    @Test fun `not knowing is not a yes`() {
        assertTrue(problem(repo("gone.txt" to "bye", broken = setOf("a.txt")))!!.contains("couldn't be read"))
    }

    @Test fun `only what isn't there yet is left, and a file that was to go and is gone counts as there`() {
        fun left(r: AgentRepo) = runBlocking { StillAsRead.look(r, changes) }.also { assertNull(it.problem) }.left.effective.map { it.path }
        assertEquals(listOf("a.txt", "gone.txt", "new.txt"), left(repo("a.txt" to "a", "gone.txt" to "bye")))
        assertEquals(listOf("gone.txt"), left(repo("a.txt" to "b", "gone.txt" to "bye", "new.txt" to "hello")))
        assertEquals(emptyList<String>(), left(repo("a.txt" to "b", "new.txt" to "hello")))
    }
}
