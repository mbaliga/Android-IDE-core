// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.gitcore.client

import dev.fonebrew.data.gitcore.GitHostCredentialProvider
import dev.fonebrew.data.gitcore.OkHttpGitTransport
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.gitcore.GitTestSupport
import dev.fonebrew.domain.gitcore.client.ClientEnv.client
import dev.fonebrew.domain.gitcore.client.ClientEnv.clone
import dev.fonebrew.domain.gitcore.client.ClientEnv.failure
import dev.fonebrew.domain.gitcore.client.ClientEnv.seed
import dev.fonebrew.domain.gitcore.transport.Credential
import dev.fonebrew.domain.gitcore.transport.CredentialProvider
import dev.fonebrew.domain.gitcore.transport.CredentialRequest
import dev.fonebrew.domain.gitcore.transport.GitHttpFixture
import dev.fonebrew.domain.gitcore.transport.GitHttpFixture.Answer
import dev.fonebrew.domain.gitcore.transport.SignInPlace
import dev.fonebrew.domain.project.ChainedCredentialProvider
import dev.fonebrew.domain.project.SavedHttpsCredentialProvider
import dev.fonebrew.domain.project.SavedHttpsLogin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Base64

/** Several sign-ins saved for one host: which goes first, what happens when it is refused, and where none of them goes. */
class NextSignInTest {
    private lateinit var fx: GitHttpFixture
    private lateinit var work: File
    private val servers = ArrayList<AutoCloseable>()

    @Before fun setUp() {
        assumeTrue("git http-backend is not available in this environment", ClientEnv.available)
        fx = GitHttpFixture(); work = GitTestSupport.tempDir("next")
    }
    @After fun tearDown() { if (::fx.isInitialized) fx.close(); servers.forEach { it.close() } }

    private fun provider(answer: (CredentialRequest) -> List<Credential>) = object : CredentialProvider {
        override fun credentialFor(request: CredentialRequest) = answer(request).firstOrNull()
        override fun credentialsFor(request: CredentialRequest) = answer(request)
    }
    private fun GitHttpFixture.passwords() = log.mapNotNull { it.authorization }.map { String(Base64.getDecoder().decode(it.removePrefix("Basic "))).substringAfter(':') }

    /** A host that wants a token and gives [refusal] to one that isn't good for the request. */
    private fun GitHttpFixture.tokensFor(refusal: Int, good: (token: String, path: String, pushing: Boolean) -> Boolean) {
        tamper = { _, path, _, _ ->
            val token = log.last().authorization?.let { String(Base64.getDecoder().decode(it.removePrefix("Basic "))).substringAfter(':') }
            val pushing = "receive-pack" in path || "receive-pack" in log.last().query.orEmpty()
            if (token == null) Answer(401, "text/plain", ByteArray(0)) else if (!good(token, path, pushing)) Answer(refusal, "text/plain", ByteArray(0)) else null
        }
    }

    @Test fun aRefusedSignInMakesRoomForTheNextWhateverTheRefusal() {
        seed(fx, "a.git")
        for (refusal in listOf(401, 403, 404)) {
            fx.log.clear(); fx.tokensFor(refusal) { token, _, _ -> token == "good" }
            val dir = File(work, "c$refusal")
            clone(client(provider { listOf(Credential("me", "expired"), Credential("me", "expired"), Credential("me", "good"), Credential("me", "never")) }), fx.url("a.git"), dir)
            assertTrue(File(dir, "f1.txt").exists())
            assertEquals("the first request has none, and the refused one is tried once", listOf("expired", "good"), fx.passwords().distinct())
            assertEquals(1, fx.passwords().count { it == "expired" })
            assertEquals(null, fx.log.first().authorization)
        }
    }

    @Test fun whenAllAreRefusedTheLastOneIsNamedAndThereIsAnEndToIt() {
        seed(fx, "a.git")
        val some = provider { listOf(Credential("me", "one", SignInPlace.SETTINGS), Credential("me", "two", SignInPlace.GIT_ACCESS)) }
        for (refusal in listOf(401, 403)) {
            fx.tokensFor(refusal) { _, _, _ -> false }
            assertEquals(GitFailure.AuthFailed("127.0.0.1", SignInPlace.GIT_ACCESS), failure { clone(client(some), fx.url("a.git"), File(work, "x")) })
        }
        fx.tokensFor(404) { _, _, _ -> false }
        assertEquals(GitFailure.NotFound("127.0.0.1", SignInPlace.GIT_ACCESS), failure { clone(client(some), fx.url("a.git"), File(work, "x")) })
        fx.log.clear()
        val f = failure { clone(client(provider { (1..20).map { Credential("me", "SEKRET-$it") } }), fx.url("a.git"), File(work, "x")) }
        assertEquals(OkHttpGitTransport.MAX_SIGN_INS, fx.passwords().size)
        assertFalse("SEKRET" in f.toString() + f.explanation)
    }

    @Test fun eachRepositoryGetsItsOwnTokenAndOneThatNoneCoversGetsTheLoginOfTheHost() {
        for (r in listOf("a.git", "b.git", "c.git")) seed(fx, r)
        fx.tokensFor(404) { token, path, _ -> token == "for-all" || "/${token.removePrefix("for-")}.git" in path }
        fun connected(name: String) = GitHost(name, name, GitHostKind.PLAIN, fx.url("$name.git"), "me", "", "main", "", "")
        val saved = ChainedCredentialProvider(
            GitHostCredentialProvider({ listOf(connected("a"), connected("b")) }, { "for-$it" }),
            SavedHttpsCredentialProvider({ listOf(SavedHttpsLogin("127.0.0.1:${fx.port}", "me")) }, { "for-all" }),
        )
        clone(client(saved), fx.url("b.git"), File(work, "b"))
        assertEquals(setOf("for-b"), fx.passwords().toSet())
        fx.log.clear()
        clone(client(saved), fx.url("c.git"), File(work, "c"))
        assertEquals(listOf("for-a", "for-b", "for-all"), fx.passwords().distinct())
    }

    @Test fun aTokenThatMayOnlyReadMakesRoomForTheOneThatMayPush() {
        seed(fx, "a.git"); fx.tokensFor(403) { token, _, pushing -> token == "writes" || !pushing }
        val both = client(provider { listOf(Credential("me", "reads"), Credential("me", "writes")) })
        val dir = File(work, "p"); clone(both, fx.url("a.git"), dir)
        val mine = ClientEnv.localCommit(dir, "x.txt", "x")
        assertTrue(runBlocking { both.push(dir.absolutePath, specs = listOf(PushSpec.branch("main"))) }.allOk)
        assertEquals(mine.toString().takeLast(40), ClientEnv.rev(fx.bare("a.git"), "refs/heads/main"))
    }

    @Test fun whatIsLeftForOneHostNeverGoesToTheHostItRedirectsTo() {
        seed(fx, "r.git")
        val b = GitHttpFixture(fx.root).also { servers.add(it) }
        b.requireAuth = "bob" to "bobs-password"; fx.requireAuth = "alice" to "right"; fx.redirectTo = "http://localhost:${b.port}"
        val asked = ArrayList<Pair<String, String>>()
        val f = failure { clone(client(provider { r -> asked += r.host to r.path; if (r.host == "localhost") emptyList() else listOf("wrong", "right", "spare").map { Credential("alice", it) } }), fx.url("r.git"), File(work, "x")) }
        assertEquals(GitFailure.AuthRequired("localhost"), f)
        assertEquals(listOf("127.0.0.1" to "/r.git", "localhost" to "/r.git"), asked)
        assertEquals(listOf("wrong", "right"), fx.passwords())
        assertTrue(b.log.isNotEmpty() && b.log.all { it.authorization == null })
    }

    @Test fun anAddressWhereNothingAnswersSaysSo() {
        val f = failure { clone(client(), "http://127.0.0.1:1/r.git", File(work, "x")) }
        assertEquals("Nothing answered at that address. Check that it is right and switched on.", f.explanation)
    }
}
