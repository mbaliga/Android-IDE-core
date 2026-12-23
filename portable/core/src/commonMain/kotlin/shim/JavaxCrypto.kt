// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package javax.crypto

import java.nio.ByteBuffer
import java.security.MessageDigest

/** HMAC-SHA256 only. */
class Mac private constructor() {
    private val inner = MessageDigest.getInstance("SHA-256"); private var o = ByteArray(64); private var i = ByteArray(64)
    fun init(k: SecretKeySpec) {
        val key = (if (k.key.size > 64) MessageDigest.getInstance("SHA-256").digest(k.key) else k.key).copyOf(64)
        o = ByteArray(64) { (key[it].toInt() xor 0x5c).toByte() }; i = ByteArray(64) { (key[it].toInt() xor 0x36).toByte() }; inner.reset(); inner.update(i)
    }
    fun update(b: ByteArray) = inner.update(b)
    fun update(b: ByteBuffer) = inner.update(b.array(), b.position(), b.remaining())
    fun doFinal(b: ByteArray): ByteArray { update(b); return doFinal() }
    fun doFinal(): ByteArray { val x = inner.digest(); inner.update(i); return MessageDigest.getInstance("SHA-256").let { it.update(o); it.digest(x) } }
    companion object { fun getInstance(a: String): Mac { require(a.equals("HmacSHA256", true)); return Mac() } }
}
class SecretKeySpec(internal val key: ByteArray, a: String)
