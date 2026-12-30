package dev.fonebrew.data.gitcore

import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.gitcore.transport.CredentialRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GitHostCredentialProviderTest {
    private fun host(id: String, kind: GitHostKind, base: String, owner: String = "octo") = GitHost(id, id, kind, base, owner, "repo", "main", "A", "a@x")
    private val tokens = mapOf("gh" to "ghp_GITHUBTOKEN", "gt" to "GITEATOKEN")
    private val hosts = listOf(host("gh", GitHostKind.GITHUB, ""), host("gt", GitHostKind.GITEA, "https://git.example.org", "carol"))
    private val p = GitHostCredentialProvider({ hosts }, { tokens[it] })
    private fun req(host: String, hint: String? = null) = CredentialRequest("https", host, 443, hint)

    @Test fun eachTokenIsOnlyEverReturnedForItsOwnHost() {
        assertEquals("ghp_GITHUBTOKEN", p.credentialFor(req("github.com"))!!.password())
        assertEquals("GITEATOKEN", p.credentialFor(req("git.example.org"))!!.password())
        assertNull(p.credentialFor(req("evil.example.net")))
        assertNull(p.credentialFor(req("gist.github.com")))
        assertNull(p.credentialFor(req("github.com.evil.net")))
    }

    @Test fun usernameFollowsTheHostConventionAndTheHint() {
        assertEquals("octo", p.credentialFor(req("github.com"))!!.username)
        assertEquals("alice", p.credentialFor(req("github.com", "alice"))!!.username)
        assertEquals("carol", p.credentialFor(req("git.example.org"))!!.username)
    }

    @Test fun blankOrMissingTokenGivesNothingAndNothingPrints() {
        assertNull(GitHostCredentialProvider({ hosts }, { null }).credentialFor(req("github.com")))
        assertNull(GitHostCredentialProvider({ hosts }, { " " }).credentialFor(req("github.com")))
        val c = p.credentialFor(req("github.com"))
        assertNotNull(c); assertFalse(c.toString().contains("GITHUBTOKEN"))
    }

    @Test fun theTokenSavedWithTheRepositoryComesFirstThenTheOwnersThenTheRestAndEachOnce() {
        fun gh(id: String, owner: String, repo: String) = GitHost(id, id, GitHostKind.GITHUB, "", owner, repo, "main", "A", "a@x")
        val all = listOf(gh("a", "octo", "one"), gh("b", "team", "two"), gh("c", "octo", "three"), gh("d", "else", "four"), gh("e", "else", "five"))
        fun asked(path: String, tokens: (String) -> String?) = GitHostCredentialProvider({ all }, tokens).credentialsFor(CredentialRequest("https", "github.com", 443, null, path)).map { it.password() }
        assertEquals(listOf("T-c", "T-a", "T-b"), asked("/Octo/three.git") { "T-$it" })
        assertEquals(listOf("T-b", "T-a", "T-c"), asked("/team/two") { "T-$it" })
        assertEquals("one token for all of them is one sign-in", listOf("same", "T-e"), asked("/octo/one") { if (it == "e") "T-e\n" else "same " })
        assertEquals(emptyList<String>(), asked("/octo/one") { null })
    }

    @Test fun aTokenOfAnotherPortIsLeftOutWhenThisOneHasItsOwn() {
        val two = listOf(host("web", GitHostKind.GITEA, "https://box.home"), host("other", GitHostKind.GITEA, "https://box.home:3000"))
        val q = GitHostCredentialProvider({ two }, { "T-$it" })
        assertEquals(listOf("T-other"), q.credentialsFor(CredentialRequest("https", "box.home", 3000, null, "/octo/repo.git")).map { it.password() })
        assertEquals(listOf("T-web"), q.credentialsFor(req("box.home")).map { it.password() })
        assertEquals(dev.fonebrew.domain.gitcore.transport.SignInPlace.SETTINGS, q.credentialFor(req("box.home"))!!.savedIn)
    }

    @Test fun gitLabAndBitbucketGetTheirFixedNameAndNeverTheGroup() {
        val more = listOf(host("gl", GitHostKind.GITLAB, "", "group/sub"), host("bb", GitHostKind.BITBUCKET, "", "team"), host("own", GitHostKind.PLAIN, "https://box.example.org/n.git", "me"))
        val q = GitHostCredentialProvider({ more }, { "T-$it" })
        assertEquals("oauth2" to "T-gl", q.credentialFor(req("gitlab.com"))!!.let { it.username to it.password() })
        assertEquals("x-token-auth" to "T-bb", q.credentialFor(req("bitbucket.org"))!!.let { it.username to it.password() })
        assertEquals("me" to "T-own", q.credentialFor(req("box.example.org"))!!.let { it.username to it.password() })
        assertNull(q.credentialFor(req("api.bitbucket.org")))
    }
}
