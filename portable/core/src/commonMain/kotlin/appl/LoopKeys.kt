// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.loop

import android.content.Context
import android.util.Base64
import dev.fonebrew.domain.loop.LoopSigner
import dev.fonebrew.domain.loop.LoopSigning
import dev.fonebrew.domain.loop.SignatureCheck
import dev.fonebrew.phone.Phone
import dev.fonebrew.portable.Host
import dev.fonebrew.security.KeystoreSecret
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** Ed25519 as RFC 8032 has it, by the phone's own CryptoKit. */
object Ed25519 : SignatureCheck {
    const val SEED = 32
    private fun port() = Phone.signer ?: throw IllegalStateException("This phone can't sign loops.")
    override fun holds(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean = publicKey.size == 32 && signature.size == 64 && Phone.signer?.holds(publicKey, message, signature) == true
    fun publicKey(seed: ByteArray): ByteArray = port().publicKey(seed)
    fun sign(seed: ByteArray, message: ByteArray): ByteArray = port().sign(seed, message)
}

/** The owner's own key for signing loops, kept in the Keychain and opened only while it signs, and the names given to other people's. */
class LoopKeys(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("loop_keys", Context.MODE_PRIVATE)
    private val _known = MutableStateFlow(read())
    val known: StateFlow<Map<String, String>> = _known.asStateFlow()
    fun remember(fingerprint: String, name: String) = write(_known.value + (fingerprint to name.trim().take(60)))
    fun forget(fingerprint: String) = write(_known.value - fingerprint)
    fun mine(): String? = prefs.getString("public", null)?.let { LoopSigning.fingerprint(unb64(it)) }

    fun signer(): LoopSigner {
        prefs.getString("public", null)?.let { p -> prefs.getString("sealed", null)?.let { s -> Locked(unb64(p), s).takeIf(::works)?.let { return it } } }
        val seed = Host.random(Ed25519.SEED)
        try {
            val public = Ed25519.publicKey(seed); val sealed = KeystoreSecret.encrypt(b64(seed))
            prefs.edit().putString("public", b64(public)).putString("sealed", sealed).apply()
            return Locked(public, sealed)
        } finally { seed.fill(0) }
    }
    private fun works(s: LoopSigner) = runCatching { "fonebrew".encodeToByteArray().let { Ed25519.holds(s.publicKey, it, s.sign(it)) } }.getOrDefault(false)
    private class Locked(override val publicKey: ByteArray, private val sealed: String) : LoopSigner {
        override val inKeystore = false
        override fun sign(message: ByteArray): ByteArray { val seed = unb64(KeystoreSecret.decrypt(sealed)); return try { Ed25519.sign(seed, message) } finally { seed.fill(0) } }
    }
    private fun read(): Map<String, String> = runCatching { val o = JSONObject(prefs.getString("known", null) ?: "{}"); o.keys().asSequence().associateWith { o.getString(it) } }.getOrDefault(emptyMap())
    private fun write(m: Map<String, String>) { _known.value = m; prefs.edit().putString("known", JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, v) } }.toString()).apply() }
    private companion object { fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP); fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP) }
}
