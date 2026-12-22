// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.loop

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.fonebrew.domain.loop.LoopSigner
import dev.fonebrew.domain.loop.LoopSigning
import dev.fonebrew.security.KeystoreSecret
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * The owner's own key for signing loops they share, and the keys of others they chose to remember.
 *
 * The key is made on this phone the first time it is needed. Where the phone's key store can sign this way
 * itself (some phones from Android 13), the private half never leaves it. Elsewhere it is kept locked with
 * a key that the key store holds, and opened only for as long as signing takes. It isn't in any copy of
 * everything: a new phone makes a new key.
 */
class LoopKeys(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("loop_keys", Context.MODE_PRIVATE)
    private val _known = MutableStateFlow(read())
    /** Names the owner gave, by fingerprint. */
    val known: StateFlow<Map<String, String>> = _known.asStateFlow()

    fun remember(fingerprint: String, name: String) = write(_known.value + (fingerprint to name.trim().take(60)))
    fun forget(fingerprint: String) = write(_known.value - fingerprint)

    /** This phone's own fingerprint, or null before the first loop is signed. */
    fun mine(): String? = prefs.getString(PUBLIC, null)?.let { LoopSigning.fingerprint(unb64(it)) }

    @Synchronized
    fun signer(): LoopSigner = kept() ?: fromKeystore() ?: locked()

    private fun kept(): LoopSigner? {
        val public = prefs.getString(PUBLIC, null)?.let(::unb64) ?: return null
        val sealed = prefs.getString(SEALED, null)
        val signer = if (sealed != null) Locked(public, sealed) else Held(public, (keystore().getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry)?.privateKey ?: return null)
        return signer.takeIf(::works)
    }

    private fun fromKeystore(): LoopSigner? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return runCatching {
            val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
                initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).setAlgorithmParameterSpec(ECGenParameterSpec("ed25519")).setDigests(KeyProperties.DIGEST_NONE).build())
                generateKeyPair()
            }
            // The last 32 bytes of the usual wrapping are the key itself.
            val signer = Held(pair.public.encoded.takeLast(32).toByteArray(), pair.private)
            check(works(signer))
            prefs.edit().putString(PUBLIC, b64(signer.publicKey)).remove(SEALED).apply()
            signer
        }.onFailure { runCatching { keystore().deleteEntry(ALIAS) } }.getOrNull()
    }

    private fun locked(): LoopSigner {
        val seed = ByteArray(Ed25519.SEED).also(SecureRandom()::nextBytes)
        try {
            val public = Ed25519.publicKey(seed)
            val sealed = KeystoreSecret.encrypt(b64(seed))
            prefs.edit().putString(PUBLIC, b64(public)).putString(SEALED, sealed).apply()
            return Locked(public, sealed)
        } finally { seed.fill(0) }
    }

    /** Signs something and checks it, so a key that can't sign is never handed out. */
    private fun works(s: LoopSigner): Boolean = runCatching { TRIAL.let { Ed25519.holds(s.publicKey, it, s.sign(it)) } }.getOrDefault(false)

    private class Held(override val publicKey: ByteArray, private val key: PrivateKey) : LoopSigner {
        override val inKeystore = true
        override fun sign(message: ByteArray): ByteArray = Signature.getInstance("Ed25519").run { initSign(key); update(message); sign() }
    }

    private class Locked(override val publicKey: ByteArray, private val sealed: String) : LoopSigner {
        override val inKeystore = false
        override fun sign(message: ByteArray): ByteArray {
            val seed = unb64(KeystoreSecret.decrypt(sealed))
            return try { Ed25519.sign(seed, message) } finally { seed.fill(0) }
        }
    }

    private fun keystore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun read(): Map<String, String> = runCatching {
        val o = JSONObject(prefs.getString(KNOWN, null) ?: "{}")
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    private fun write(m: Map<String, String>) {
        _known.value = m
        prefs.edit().putString(KNOWN, JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, v) } }.toString()).apply()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "fonebrew.loops.signing"
        const val PUBLIC = "public"
        const val SEALED = "sealed"
        const val KNOWN = "known"
        val TRIAL = "fonebrew".toByteArray()
        fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
        fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)
    }
}
