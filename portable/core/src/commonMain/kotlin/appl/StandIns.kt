// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.security

import dev.fonebrew.phone.Phone

/** On iPhone a key goes into the Keychain, and this gives back where it is. */
object KeystoreSecret {
    fun encrypt(plaintext: String): String = Phone.secrets.keep(plaintext)
    fun decrypt(encoded: String): String = Phone.secrets.open(encoded) ?: throw IllegalStateException("That key isn't on this phone any more.")
}
