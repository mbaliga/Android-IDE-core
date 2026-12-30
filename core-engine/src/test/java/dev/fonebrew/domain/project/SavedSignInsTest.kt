// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.transport.CredentialProvider
import dev.fonebrew.domain.gitcore.transport.CredentialRequest
import dev.fonebrew.domain.gitcore.transport.SignInPlace
import dev.fonebrew.domain.gitcore.transport.SshKeyMaterial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which saved sign-in is used, and what happens when one is saved again. */
class SavedSignInsTest {
    private fun key(id: String, vararg hosts: String) = SavedSshKey(id, id, hosts.toList(), null)
    private fun List<SavedSshKey>.picked(host: String, port: Int = 22) = SavedSshKeyProvider({ this }) { SshKeyMaterial(it) }.keyFor(host, port, "git")?.privateKeyPem()

    @Test fun `a key saved again is the one that is used`() {
        val first = emptyList<SavedSshKey>().withKey(key("old", "git.home", "nas")).withKey(key("any"))
        val again = first.withKey(key("new", "NAS", "git.home"))
        assertEquals(listOf("any", "new"), again.map { it.id })
        assertEquals("new", again.picked("git.home"))
        assertEquals(listOf("new", "any2"), again.withKey(key("any2")).map { it.id })
    }

    @Test fun `the newest key wins and one for the host goes before one for any`() {
        // From before a key took the place of another: both are still on the list.
        assertEquals("b", listOf(key("a", "git.home"), key("b", "git.home"), key("c")).picked("git.home"))
        assertEquals("a new key for the host goes before an older one for its port", "b", listOf(key("a", "git.home:2222"), key("b", "git.home")).picked("git.home", 2222))
        assertEquals("d", listOf(key("c"), key("d"), key("a", "git.home")).picked("elsewhere"))
        assertNull(listOf(key("a", "git.home:2222")).picked("git.home"))
    }

    private fun logins(vararg saved: Pair<String, String>) = SavedHttpsCredentialProvider({ saved.map { SavedHttpsLogin(it.first, "me") } }, { h -> saved.first { it.first == h }.second })
    private fun tokens(p: CredentialProvider, host: String, port: Int) = p.credentialsFor(CredentialRequest("https", host, port, null)).map { it.password() }

    @Test fun `a login with a port is for that port and one without is for them all`() {
        val p = logins("git.home" to "plain", "Git.home:3000" to " with-port\n")
        assertEquals(listOf("with-port", "plain"), tokens(p, "git.home", 3000))
        assertEquals(listOf("plain"), tokens(p, "git.home", 443))
        assertEquals(emptyList<String>(), tokens(logins("git.home:3000" to "t"), "git.home", 443))
        assertEquals(emptyList<String>(), tokens(p, "evil.git.home", 3000))
    }

    @Test fun `a chain gives everything it has, in order, and says where each is saved`() {
        val chain = ChainedCredentialProvider(logins("h" to "one"), logins("other" to "no"), logins("h" to "two"))
        assertEquals(listOf("one", "two"), tokens(chain, "h", 443))
        assertEquals(SignInPlace.GIT_ACCESS, chain.credentialFor(CredentialRequest("https", "h", 443, null))!!.savedIn)
    }
}
