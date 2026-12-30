// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.domain.agent.AgentRepo
import dev.fonebrew.domain.agent.RepoEntry
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitFileCommitTest {
    private val host = GitHost("h", "Work", GitHostKind.GITLAB, "", "me", "r", "main", "N", "n@x")
    private val sent = ArrayList<ChangeSet>()

    private fun commit(now: RepoOutcome<String>) = runBlocking {
        val there = object : AgentRepo {
            override suspend fun list(path: String): RepoOutcome<List<RepoEntry>> = RepoOutcome.Missing
            override suspend fun read(path: String) = now
        }
        GitFileCommit({ _, _ -> there }, { _, _, c, _ -> sent += c; listOf("abc") }).commit(host, "t", "src/a.txt", "old", "new", "Edit")
    }

    @Test fun `it goes on any host while the file is the one that was opened`() {
        assertEquals("abc", commit(RepoOutcome.Ok("old")).getOrThrow())
        assertEquals("old" to "new", sent.single().effective.single().let { it.oldText to it.newText })
    }

    @Test fun `a newer change of somebody else is never undone, and it says why nothing went`() {
        assertTrue("changed on Work since you opened it" in commit(RepoOutcome.Ok("theirs")).exceptionOrNull()!!.message!!)
        assertTrue("isn't on Work any more" in commit(RepoOutcome.Missing).exceptionOrNull()!!.message!!)
        assertTrue("Nothing was committed." in commit(RepoOutcome.Failed("It couldn't be read.")).exceptionOrNull()!!.message!!)
        assertTrue(sent.isEmpty())
    }
}
