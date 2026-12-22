package dev.fonebrew.domain.project

import dev.fonebrew.data.gitcore.SshGitTransport
import dev.fonebrew.domain.gitcore.transport.CredentialRequest
import dev.fonebrew.domain.gitcore.transport.SshKeyMaterial
import dev.fonebrew.domain.remote.HostKey
import dev.fonebrew.domain.remote.KnownHosts
import dev.fonebrew.domain.remote.Trust
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitAccessTest {
    private fun req(host: String) = CredentialRequest("https", host, 443, null)

    @Test fun `a saved login answers only its own host and never a parent or sibling domain`() {
        val p = SavedHttpsCredentialProvider({ listOf(SavedHttpsLogin("git.example.com", "me")) }, { if (it == "git.example.com") "tok" else null })
        val c = p.credentialFor(req("GIT.example.com"))!!
        assertEquals("me", c.username); assertEquals("tok", c.password())
        assertNull(p.credentialFor(req("example.com")))
        assertNull(p.credentialFor(req("evil.git.example.com")))
        assertNull(p.credentialFor(req("git.example.com.evil.test")))
    }

    @Test fun `missing or blank secret yields nothing and chain falls through in order`() {
        val none = SavedHttpsCredentialProvider({ listOf(SavedHttpsLogin("a.test", "u")) }, { "" })
        assertNull(none.credentialFor(req("a.test")))
        val second = SavedHttpsCredentialProvider({ listOf(SavedHttpsLogin("a.test", "u2")) }, { "s2" })
        assertEquals("u2", ChainedCredentialProvider(none, second).credentialFor(req("a.test"))!!.username)
        assertNull(ChainedCredentialProvider(none).credentialFor(req("a.test")))
    }

    @Test fun `credential toString never leaks`() {
        val c = SavedHttpsCredentialProvider({ listOf(SavedHttpsLogin("a.test", "alice")) }, { "SECRET-TOKEN" }).credentialFor(req("a.test"))!!
        assertFalse(c.toString().contains("SECRET-TOKEN") || c.toString().contains("alice"))
    }

    @Test fun `ssh key selection prefers a host bound key over the default and returns null when none`() {
        val keys = listOf(SavedSshKey("d", "default", emptyList(), null), SavedSshKey("h", "host", listOf("git.example.com"), null), SavedSshKey("p", "port", listOf("git.example.com:2222"), null))
        val prov = SavedSshKeyProvider({ keys }) { SshKeyMaterial("PEM-$it") }
        assertEquals("PEM-h", prov.keyFor("git.example.com", 22, "git")!!.privateKeyPem())
        assertEquals("PEM-d", prov.keyFor("other.test", 22, "git")!!.privateKeyPem())
        assertNull(SavedSshKeyProvider({ keys.drop(1) }) { SshKeyMaterial("x") }.keyFor("other.test", 22, "git"))
        assertFalse(SshKeyMaterial("PEM-SECRET").toString().contains("SECRET"))
    }

    @Test fun `host key policy proceeds silently only when vetted and records unknown and changed keys for the user`() {
        val seen = ArrayList<PendingHostTrust>()
        val policy = PromptingHostKeyPolicy { seen += it }
        val k1 = HostKey("ssh-ed25519", "SHA256:aaa"); val k2 = HostKey("ssh-ed25519", "SHA256:bbb")
        val known = KnownHosts().pin("h.test:22", k1)
        assertTrue(policy.accept("h.test:22", known.classify("h.test:22", k1)))
        assertTrue(seen.isEmpty())
        assertFalse(policy.accept("new.test:22", known.classify("new.test:22", k2)))
        assertEquals(PendingHostTrust("new.test:22", k2, null), seen.last())
        assertFalse(seen.last().changed)
        assertFalse(policy.accept("h.test:22", known.classify("h.test:22", k2)))
        assertEquals(PendingHostTrust("h.test:22", k2, k1), seen.last())
        assertTrue("a changed key must be flagged, never silently accepted", seen.last().changed)
        // once the user pins the new key the same presentation is vetted
        assertTrue(policy.accept("h.test:22", known.pin("h.test:22", k2).classify("h.test:22", k2)))
    }

    @Test fun `ssh port quoting helper keeps single quotes inert`() {
        assertEquals("'a'\\''b'", SshGitTransport.quote("a'b"))
    }
}
