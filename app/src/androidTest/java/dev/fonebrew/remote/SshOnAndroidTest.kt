package dev.fonebrew.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fonebrew.data.remote.SshSecurity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyPairGenerator
import java.security.Security
import java.security.Signature
import javax.crypto.KeyAgreement

/** Android's own provider called "BC" lacks what today's SSH servers ask for; the app's has to answer to that name. */
@RunWith(AndroidJUnit4::class)
class SshOnAndroidTest {
    @Test fun theKeyAgreementAndSignaturesOfTodaysServersAreThere() {
        SshSecurity.ready()
        assertEquals("org.bouncycastle.jce.provider.BouncyCastleProvider", Security.getProvider("BC").javaClass.name)
        val pairs = KeyPairGenerator.getInstance("X25519", "BC").let { listOf(it.generateKeyPair(), it.generateKeyPair()) }
        fun agree(mine: Int, theirs: Int) = KeyAgreement.getInstance("X25519", "BC").run { init(pairs[mine].private); doPhase(pairs[theirs].public, true); generateSecret() }
        assertArrayEquals(agree(0, 1), agree(1, 0))
        Signature.getInstance("Ed25519", "BC")
    }
}
