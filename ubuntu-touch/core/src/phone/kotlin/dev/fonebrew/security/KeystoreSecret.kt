// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.security

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Ubuntu Touch has no hardware key store that a confined app can use. API keys and sign-ins are sealed with a
 * key in this app's own folder, readable only by it: other apps can't reach it, but someone who can read the
 * phone's storage could. About says so. Encoded form as on Android: base64(iv):base64(ciphertext).
 */
object KeystoreSecret {
    /** Set once, before anything is sealed. */
    lateinit var file: File

    private val key: SecretKeySpec by lazy {
        if (!file.isFile) {
            file.parentFile.mkdirs()
            Files.createFile(file.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            file.writeBytes(ByteArray(32).also(SecureRandom()::nextBytes))
        }
        SecretKeySpec(file.readBytes(), "AES")
    }

    fun encrypt(plaintext: String): String {
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        return Base64.getEncoder().run { encodeToString(iv) + ":" + encodeToString(c.doFinal(plaintext.toByteArray())) }
    }

    fun decrypt(encoded: String): String {
        val (iv, sealed) = encoded.split(":", limit = 2).map(Base64.getDecoder()::decode)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        return String(c.doFinal(sealed))
    }
}
