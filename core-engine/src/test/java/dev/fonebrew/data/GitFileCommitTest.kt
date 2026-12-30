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

    @Test fun `only text that goes back as it came is opened`() {
        fun file(bytes: ByteArray, more: String = "") = """{"content":"${java.util.Base64.getEncoder().encodeToString(bytes)}","encoding":"base64"$more}"""
        assertEquals("für\n", decodeContentsBody(file("für\n".toByteArray())))
        assertEquals("", decodeContentsBody(file(ByteArray(0), ""","size":0""")))
        assertEquals("letters of another kind", null, decodeContentsBody(file("für".toByteArray(Charsets.ISO_8859_1))))
        assertEquals("too large, so the words are left out", null, decodeContentsBody("""{"content":"","encoding":"none","size":2000000}"""))
        assertEquals(null, decodeContentsBody("""{"content":"","encoding":"base64","size":2000000}"""))
    }

    @Test fun `a file that is emptied stays a file`() {
        val there = object : AgentRepo {
            override suspend fun list(path: String): RepoOutcome<List<RepoEntry>> = RepoOutcome.Missing
            override suspend fun read(path: String) = RepoOutcome.Ok("old")
        }
        runBlocking { GitFileCommit({ _, _ -> there }, { _, _, c, _ -> sent += c; listOf("abc") }).commit(host, "t", "a.txt", "old", "", "Empty") }
        assertEquals(dev.fonebrew.domain.diff.ChangeOp.MODIFY, sent.single().effective.single().op)
    }

    @Test fun `one that the host has already gets no commit, and it says so`() {
        val there = object : AgentRepo {
            override suspend fun list(path: String): RepoOutcome<List<RepoEntry>> = RepoOutcome.Missing
            override suspend fun read(path: String) = RepoOutcome.Ok("old")
        }
        val r = runBlocking { GitFileCommit({ _, _ -> there }, { _, _, _, _ -> emptyList() }).commit(host, "t", "src/a.txt", "old", "new", "m") }
        assertEquals("a.txt reads that way on Work already, so nothing was committed.", r.exceptionOrNull()!!.message)
    }
}
