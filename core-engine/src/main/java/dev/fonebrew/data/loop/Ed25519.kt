// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.loop

import dev.fonebrew.domain.loop.SignatureCheck
import org.bouncycastle.math.ec.rfc8032.Ed25519 as Rfc8032

/** Ed25519 as RFC 8032 has it, from the Bouncy Castle that the SSH library brings. */
object Ed25519 : SignatureCheck {
    const val SEED = Rfc8032.SECRET_KEY_SIZE

    override fun holds(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
        publicKey.size == Rfc8032.PUBLIC_KEY_SIZE && signature.size == Rfc8032.SIGNATURE_SIZE && Rfc8032.verify(signature, 0, publicKey, 0, message, 0, message.size)

    fun publicKey(seed: ByteArray): ByteArray = ByteArray(Rfc8032.PUBLIC_KEY_SIZE).also { Rfc8032.generatePublicKey(seed, 0, it, 0) }

    fun sign(seed: ByteArray, message: ByteArray): ByteArray = ByteArray(Rfc8032.SIGNATURE_SIZE).also { Rfc8032.sign(seed, 0, message, 0, message.size, it, 0) }
}
