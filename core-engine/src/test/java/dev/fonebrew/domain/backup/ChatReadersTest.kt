// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import dev.fonebrew.domain.backup.ChatReaders.Answer
import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitLookupApi
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ChatReadersTest {
    private fun ask(now: Readers, agreed: Readers? = null) = ChatReaders.byHand("me/notes", now, agreed) as Answer.Ask

    @Test fun `the first time it always names the repository and asks`() {
        for (r in Readers.entries) assertTrue(ask(r).let { it.question + it.detail }.contains("me/notes"))
        assertFalse(ask(Readers.CHOSEN).safeFirst)
        for (r in Readers.entries - Readers.CHOSEN) assertTrue(r.name, ask(r).safeFirst)
        val open = ask(Readers.EVERYONE)
        assertEquals("Anyone can read me/notes", open.question); assertTrue(open.detail.contains("everyone could read your chats"))
        assertTrue("not knowing is never told as private", ask(Readers.UNKNOWN).detail.contains("couldn't find out"))
    }

    @Test fun `a yes covers as many readers as there were, and no more`() {
        for (now in Readers.entries) for (agreed in Readers.entries) {
            val go = now <= agreed
            assertEquals("$now after $agreed", go, ChatReaders.byHand("r", now, agreed) == Answer.Go)
            assertEquals("$now after $agreed", go, ChatReaders.byItself("r", now, agreed) == Answer.Go)
        }
        assertTrue(ask(Readers.EVERYONE, Readers.CHOSEN).detail.contains("It wasn't public when you said yes before."))
    }

    @Test fun `by itself it never sends where nobody said yes, unless it is private`() {
        assertEquals(Answer.Go, ChatReaders.byItself("r", Readers.CHOSEN, null))
        for (r in Readers.entries - Readers.CHOSEN) {
            val held = ChatReaders.byItself("me/notes", r, null) as Answer.Hold
            assertTrue(held.why, "me/notes" in held.why && "Settings, Dev" in held.why); assertTrue(ChatReaders.waitsForPerson(held.why))
        }
        assertFalse(ChatReaders.waitsForPerson(null)); assertFalse(ChatReaders.waitsForPerson("it couldn't be reached."))
    }

    @Test fun `what each host says about its repository`() {
        fun p(kind: GitHostKind, json: String) = GitLookupApi.parseReaders(json, kind)
        assertEquals(Readers.EVERYONE, p(GitHostKind.GITHUB, """{"private":false,"visibility":"public"}""")); assertEquals(Readers.CHOSEN, p(GitHostKind.GITHUB, """{"private":true,"visibility":"private"}"""))
        assertEquals(Readers.SIGNED_IN, p(GitHostKind.GITHUB, """{"private":true,"visibility":"internal"}""")); assertEquals(Readers.EVERYONE, p(GitHostKind.GITHUB, """{"private":false}"""))
        assertEquals(Readers.EVERYONE, p(GitHostKind.GITLAB, """{"visibility":"public"}""")); assertEquals(Readers.SIGNED_IN, p(GitHostKind.GITLAB, """{"visibility":"internal"}""")); assertEquals(Readers.CHOSEN, p(GitHostKind.GITLAB, """{"visibility":"private"}"""))
        assertEquals(Readers.EVERYONE, p(GitHostKind.GITEA, """{"private":false,"internal":false}""")); assertEquals(Readers.SIGNED_IN, p(GitHostKind.GITEA, """{"private":true,"internal":true}""")); assertEquals(Readers.CHOSEN, p(GitHostKind.GITEA, """{"private":true}"""))
        assertEquals(Readers.EVERYONE, p(GitHostKind.BITBUCKET, """{"is_private":false}""")); assertEquals(Readers.CHOSEN, p(GitHostKind.BITBUCKET, """{"is_private":true}"""))
        for (k in GitHostKind.entries) for (j in listOf("{}", "", "[]", "<html>", """{"visibility":"new-word"}""", """{"private":"yes"}""")) assertEquals("$k $j", Readers.UNKNOWN, p(k, j))
    }

    private fun host(kind: GitHostKind, base: String = "", owner: String = "me") = GitHost("h", "notes", kind, base, owner, "notes", "main", "", "")

    @Test fun `each host is asked at its own address`() {
        fun url(h: GitHost) = GitContentsApi.repository(h, "t").also { assertEquals("GET", it.method); assertTrue(it.headers.getValue("Authorization").endsWith(" t")) }.url
        assertEquals("https://api.github.com/repos/me/notes", url(host(GitHostKind.GITHUB)))
        assertEquals("https://git.example.org/api/v1/repos/me/notes", url(host(GitHostKind.GITEA, "https://git.example.org/")))
        assertEquals("https://gitlab.com/api/v4/projects/team%2Fsub%2Fnotes", url(host(GitHostKind.GITLAB, owner = "team/sub")))
        assertEquals("https://api.bitbucket.org/2.0/repositories/me/notes", url(host(GitHostKind.BITBUCKET)))
    }

    private val strangers = ArrayList<String>()
    private fun readers(code: Int, body: String, agreed: Readers? = null, stranger: () -> Unit = {}) = ChatRepoReaders({ code to body }, { agreed }) { strangers += it; stranger() }
    private fun who(r: ChatRepoReaders, h: GitHost) = runBlocking { r.who(h, "t") }

    @Test fun `where the host doesn't say, the repository is tried without a sign-in`() {
        assertEquals(Readers.CHOSEN, who(readers(200, """{"private":true}"""), host(GitHostKind.GITHUB))); assertTrue("no need to try", strangers.isEmpty())
        assertEquals(Readers.EVERYONE, who(readers(403, ""), host(GitHostKind.GITHUB))); assertEquals(listOf("https://github.com/me/notes.git"), strangers)
        val plain = host(GitHostKind.PLAIN, "https://example.org/me/notes.git")
        assertEquals(Readers.EVERYONE, who(readers(0, ""), plain))
        for (f in listOf(GitFailure.AuthRequired("x"), GitFailure.NotFound("x"))) assertEquals(Readers.SIGNED_IN, who(readers(0, "") { throw GitClientException(f) }, plain))
        assertEquals("an SSH address can't be tried", Readers.UNKNOWN, who(readers(0, ""), host(GitHostKind.PLAIN, "git@example.org:me/notes.git")))
    }

    @Test fun `a server that can't be reached is not taken for an answer`() {
        assertTrue(runCatching { who(ChatRepoReaders({ throw IOException("no network") }, { null }) {}, host(GitHostKind.GITHUB)) }.exceptionOrNull() is IOException)
        for (c in listOf(429, 500, 503)) assertTrue(runCatching { who(readers(c, ""), host(GitHostKind.GITHUB)) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { who(readers(403, "") { throw GitClientException(GitFailure.ProtocolError("x")) }, host(GitHostKind.GITHUB)) }.isFailure)
    }

    @Test fun `nothing goes to a repository that became public, by itself or by hand`() = runBlocking {
        val public = """{"private":false}"""; val h = host(GitHostKind.GITHUB)
        assertTrue(ChatReaders.waitsForPerson(readers(200, public, Readers.CHOSEN).refusal(h, "t", byItself = true)))
        assertTrue(readers(200, public, Readers.CHOSEN).refusal(h, "t", byItself = false)!!.contains("has changed"))
        assertTrue(readers(200, public, null).refusal(h, "t", byItself = false) != null)
        assertNull(readers(200, public, Readers.EVERYONE).refusal(h, "t", byItself = true))
        assertNull(readers(200, """{"private":true}""", null).refusal(h, "t", byItself = true))
    }

    @Test fun `a plain address is named whole`() {
        val a = readers(0, "").byHand(host(GitHostKind.PLAIN, "https://example.org/me/notes.git"), Readers.EVERYONE) as Answer.Ask
        assertTrue(a.question, a.question.contains("https://example.org/me/notes.git"))
    }
}
