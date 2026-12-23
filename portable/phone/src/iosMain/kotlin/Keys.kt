// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.fonebrew.iphone

import dev.fonebrew.phone.Secrets
import kotlinx.cinterop.*
import platform.CoreFoundation.*
import platform.Foundation.*
import platform.Security.*

/**
 * Keys and tokens in the iOS Keychain: readable only while this device is unlocked, on this device only, and
 * never in iCloud Keychain. What the app writes down elsewhere is only the name an item is kept under.
 */
internal class Keychain(private val service: String = "com.asoc.fonebrew.keys") : Secrets {
    private fun item(name: String?): CFMutableDictionaryRef {
        val q = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)!!
        CFDictionaryAddValue(q, kSecClass, kSecClassGenericPassword)
        put(q, kSecAttrService, service)
        if (name != null) put(q, kSecAttrAccount, name)
        return q
    }
    private fun put(q: CFMutableDictionaryRef, key: CFStringRef?, value: Any) { val v = CFBridgingRetain(value); CFDictionaryAddValue(q, key, v); CFRelease(v) }
    private inline fun <T> with(q: CFMutableDictionaryRef, f: (CFMutableDictionaryRef) -> T): T = try { f(q) } finally { CFRelease(q) }

    override fun keep(text: String): String {
        val name = NSUUID().UUIDString
        val got = with(item(name)) { q ->
            put(q, kSecValueData, text.encodeToByteArray().ns())
            CFDictionaryAddValue(q, kSecAttrAccessible, kSecAttrAccessibleWhenUnlockedThisDeviceOnly)
            CFDictionaryAddValue(q, kSecAttrSynchronizable, kCFBooleanFalse)
            SecItemAdd(q, null)
        }
        if (got != errSecSuccess) throw IllegalStateException("The Keychain wouldn't keep that (code $got).")
        return name
    }
    override fun open(name: String): String? = memScoped {
        val out = alloc<CFTypeRefVar>()
        val got = with(item(name)) { q -> CFDictionaryAddValue(q, kSecReturnData, kCFBooleanTrue); CFDictionaryAddValue(q, kSecMatchLimit, kSecMatchLimitOne); SecItemCopyMatching(q, out.ptr) }
        if (got == errSecSuccess) (CFBridgingRelease(out.value) as? NSData)?.taken()?.decodeToString() else null
    }
    override fun forget(name: String) { with(item(name)) { SecItemDelete(it) } }
    override fun names(): List<String> = memScoped {
        val out = alloc<CFTypeRefVar>()
        val got = with(item(null)) { q -> CFDictionaryAddValue(q, kSecReturnAttributes, kCFBooleanTrue); CFDictionaryAddValue(q, kSecMatchLimit, kSecMatchLimitAll); SecItemCopyMatching(q, out.ptr) }
        if (got != errSecSuccess) return@memScoped emptyList()
        // The account's key is the four letters "acct".
        (CFBridgingRelease(out.value) as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("acct") as? String }
    }
}
