// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cloud

/**
 * Whether an address a person typed can be used as it stands. One that starts with http:// isn't encrypted, so
 * it is only ever used for a server close by: on this phone, or on the same private network. Pure, no lookups;
 * [dev.fonebrew.data.net.NearbyHttp] checks once more where a name really leads.
 */
object ServerAddress {
    enum class Reach {
        /** Encrypted, wherever it is. */
        SECURE,
        /** Not encrypted, and on this phone or its own network. */
        NEARBY,
        /** Not encrypted, and somewhere out there: never used. */
        OPEN,
        /** Not an address that can be read. */
        UNREADABLE,
    }

    fun reach(address: String): Reach {
        val at = parse(address) ?: return Reach.UNREADABLE
        return if (at.scheme == "https") Reach.SECURE else if (isNearby(at.host)) Reach.NEARBY else Reach.OPEN
    }

    /** A server of one's own on one's own network often has no key at all. */
    fun keyOptional(address: String): Boolean = parse(address)?.let { isNearby(it.host) } ?: false

    /** Two addresses that a key given for one may be sent to: same way in, same machine, same port. */
    fun sameServer(a: String, b: String): Boolean {
        val x = parse(a) ?: return false; val y = parse(b) ?: return false
        return x.scheme == y.scheme && x.host.equals(y.host, true) && x.port == y.port
    }

    /** Why nothing is sent there, in words, or null when it can be used. */
    fun refusal(address: String): String? = when (reach(address)) {
        Reach.OPEN -> "That address starts with http://, so anyone on the way could read what you send. Use one that starts with https://."
        Reach.UNREADABLE -> "That isn't an address. It should look like https://example.org/v1, or http://192.168.1.4:11434/v1 on your own network."
        else -> null
    }

    /** What to know before using it, or null. */
    fun caution(address: String): String? {
        val host = parse(address)?.host ?: return null
        return when {
            reach(address) != Reach.NEARBY || isThisPhone(host) -> null
            v4(host)?.let(::isShared) == true -> "Addresses that begin like this are Tailscale's, and what you send through it is encrypted on the way. Some mobile networks use them too. " +
                "There, others could read what you send, the answers, and the key if you give one."
            else -> "This address isn't encrypted. Anyone on the same network could read what you send, the answers, and the key if you give one."
        }
    }

    /** What to say when nothing answered. */
    fun silent(address: String): String = if (keyOptional(address)) {
        "Couldn't reach it. Check that the server is running and that this phone is on the same network. Some servers, such as Ollama, answer only their own computer until you change that in their settings."
    } else "Couldn't reach it. Check the connection and the address."

    /** [host] as it stands in an address: a private or link-local number, this phone, or a name that only means something at home. */
    fun isNearby(host: String): Boolean {
        val h = host.trim().removeSurrounding("[", "]").trimEnd('.').lowercase()
        if (isThisPhone(h)) return true
        if (':' in h) return isNearbyV6(h)
        val v4 = v4(h)
        if (v4 != null) return isPrivate(v4)
        // A name without a dot, such as "nas", is one a home network gives. It is only used if it leads to a private number.
        if ('.' !in h) return h.any { it.isLetter() }
        return HOME_NAMES.any { h.endsWith(it) && h.length > it.length }
    }

    /** 100.64.0.0 to 100.127.255.255: what Tailscale gives its machines, and some mobile networks their phones. */
    private fun isShared(v4: ByteArray): Boolean = v4[0].toInt() == 100 && (v4[1].toInt() and 0xc0) == 0x40

    /** The same for the number a name led to, 4 or 16 bytes. */
    fun isPrivate(address: ByteArray): Boolean {
        fun at(i: Int) = address[i].toInt() and 0xff
        return when (address.size) {
            4 -> at(0) == 10 || at(0) == 127 || (at(0) == 172 && at(1) in 16..31) || (at(0) == 192 && at(1) == 168) || (at(0) == 169 && at(1) == 254) || isShared(address)
            16 -> (0..14).all { at(it) == 0 } && at(15) == 1 || at(0) == 0xfe && (at(1) and 0xc0) == 0x80 || (at(0) and 0xfe) == 0xfc
            else -> false
        }
    }

    private fun isThisPhone(host: String): Boolean = host == "localhost" || host == "::1" || host == "[::1]" || v4(host)?.get(0)?.toInt() == 127

    private fun isNearbyV6(h: String): Boolean {
        val first = h.substringBefore(':')
        if (first.length != 4) return false
        val n = first.toIntOrNull(16) ?: return false
        return n and 0xffc0 == 0xfe80 || n and 0xfe00 == 0xfc00
    }

    private fun v4(h: String): ByteArray? {
        val p = h.split('.')
        if (p.size != 4 || p.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } || it.toInt() > 255 }) return null
        return ByteArray(4) { p[it].toInt().toByte() }
    }

    private class Parts(val scheme: String, val host: String, val port: Int)

    /** Read by hand, since java.net.URI knows no host with an underscore in it. A name before an @ can hide where an address leads, so there may be none. */
    private fun parse(address: String): Parts? {
        val m = SHAPE.matchEntire(address.trim()) ?: return null
        val scheme = m.groupValues[1].lowercase()
        return Parts(scheme, m.groupValues[2], m.groupValues[3].toIntOrNull() ?: if (scheme == "https") 443 else 80)
    }

    private val SHAPE = Regex("""(?i)(https?)://(\[[0-9A-Fa-f:.]+]|[^/?#@:%\[\]\s\\]+)(?::(\d{1,5}))?(?:[/?#]\S*)?""")
    private val HOME_NAMES = listOf(".local", ".home", ".lan", ".home.arpa")
}
