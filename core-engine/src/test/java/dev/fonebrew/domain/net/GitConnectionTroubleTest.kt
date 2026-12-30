// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.net

import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure
import dev.fonebrew.domain.gitcore.client.toGitFailure
import dev.fonebrew.domain.gitcore.transport.SignInPlace
import dev.fonebrew.domain.gitcore.transport.TransportErrorKind
import dev.fonebrew.domain.gitcore.transport.TransportException
import dev.fonebrew.domain.gitcore.transport.connectionLost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** What a Git connection throws, from the transport to the words on the screen. */
class GitConnectionTroubleTest {
    private fun shown(e: IOException, serverSaid: String? = null): String {
        val lost = connectionLost(e, "git.home", serverSaid)
        val failure = lost.toGitFailure()
        val words = ProjectTrouble.of(GitClientException(failure, lost))
        assertEquals("the agent and the projects inside get the same words", words, failure.explanation)
        return words
    }

    @Test fun `each kind of broken connection keeps its own sentence`() {
        assertEquals("That address isn't a safe one. It has to start with https.", shown(java.net.UnknownServiceException("CLEARTEXT communication to git.home not permitted by network security policy")))
        val cert = javax.net.ssl.SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.").apply { initCause(java.security.cert.CertificateException("Trust anchor for certification path not found.")) }
        assertEquals("The connection wasn't safe, so it was stopped. Check the address, and this phone's date and time.", shown(cert))
        assertEquals("It couldn't be reached. Check the connection and the address.", shown(java.net.UnknownHostException("Unable to resolve host \"git.home\": No address associated with hostname")))
        assertEquals("Nothing answered at that address. Check that it is right and switched on.", shown(java.net.ConnectException("Failed to connect to git.home/192.168.1.4:3000")))
        assertEquals("No answer came in time. Check the connection and try again.", shown(java.net.SocketTimeoutException("timeout")))
        assertEquals("one that got past the transport", "It couldn't be reached. Check the connection and the address.", java.net.UnknownHostException("git.home").toGitFailure().explanation)
    }

    @Test fun `what a library says is never shown, not even when it is a sentence`() {
        for (raw in listOf("Broken transport; encountered EOF", "Unable to reach a settlement of the ciphers.", "java.io.IOException: bogus thing happened."))
            assertEquals("The connection failed. Check it and the address, then try again.", shown(IOException(raw)))
        assertEquals("The connection failed. Check it and the address, then try again. The server said: \"No such project here\".", shown(IOException("eof"), "No such project here"))
    }

    @Test fun `the sign-in that was refused last is named by where it is saved`() {
        fun of(kind: TransportErrorKind, at: SignInPlace?) = ProjectTrouble.of(GitClientException(TransportException(kind, "refused", host = "git.home", signIn = at).toGitFailure()))
        assertTrue("saved in Settings, Dev." in of(TransportErrorKind.AUTH_FAILED, SignInPlace.SETTINGS))
        assertTrue("saved under Git access" in of(TransportErrorKind.AUTH_FAILED, SignInPlace.GIT_ACCESS))
        assertTrue("saved under Git access" in of(TransportErrorKind.NOT_FOUND, SignInPlace.GIT_ACCESS))
        assertFalse("sign-in tried" in of(TransportErrorKind.NOT_FOUND, null))
        assertEquals(GitFailure.AuthFailed("git.home").explanation, of(TransportErrorKind.AUTH_FAILED, null))
    }
}
