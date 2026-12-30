// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cloud

import dev.fonebrew.domain.cloud.ServerAddress.Reach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {
    @Test fun `plain http is for this phone and one's own network only`() {
        for (a in listOf(
            "http://192.168.1.4:11434/v1", " http://10.0.0.2/v1 ", "http://172.16.0.1", "http://172.31.255.255", "http://169.254.7.7:80", "http://127.0.0.1:8080/v1",
            "http://localhost:11434", "http://desk.local:11434/v1", "HTTP://NAS.lan/v1", "http://box.home", "http://pi.home.arpa.", "http://[::1]:1/v1", "http://[fe80::1]/v1", "http://[fd12:3456::1]:11434/v1",
            "http://nas:11434", "http://my_nas/v1", "http://local", "http://NAS.", "http://100.64.0.1", "http://100.100.7.8:11434/v1", "http://100.127.255.255",
        )) assertEquals(a, Reach.NEARBY, ServerAddress.reach(a))
        for (a in listOf(
            "http://api.example.com/v1", "http://8.8.8.8", "http://172.15.0.1", "http://172.32.0.1", "http://192.169.1.1", "http://11.0.0.1", "http://100.63.255.255", "http://100.128.0.1", "http://101.64.0.1",
            "http://192.168.1.4.example.com", "http://3232235777", "http://nas.example", "http://evil.com/.local", "http://evil.com?x=.local", "http://192.168.1", "http://0300.0250.1.4",
            "http://[2001:db8::1]", "http://[fd::1]", "http://[::ffff:8.8.8.8]", "http://0.0.0.0",
        )) assertEquals(a, Reach.OPEN, ServerAddress.reach(a))
        assertEquals(Reach.SECURE, ServerAddress.reach("https://my_server.example.com")); assertEquals(Reach.NEARBY, ServerAddress.reach("http://my_nas.local:11434/v1"))
        assertEquals(Reach.SECURE, ServerAddress.reach("https://192.168.1.4/v1")); assertEquals(Reach.SECURE, ServerAddress.reach("https://api.openai.com/v1"))
        for (a in listOf("", "192.168.1.4:11434", "ftp://192.168.1.4", "http://", "http://192.168.1.4@evil.com/v1", "http://a b.local", "http:///v1", "http://desk.local\\@evil.com/", "http://evil.com%2f.local", "http://[192.168.1.4")) {
            assertEquals(a, Reach.UNREADABLE, ServerAddress.reach(a)); assertFalse(a, ServerAddress.keyOptional(a))
        }
    }

    @Test fun `the number a name led to is held to the same rule`() {
        fun b(vararg n: Int) = ByteArray(n.size) { n[it].toByte() }
        for (a in listOf(b(10, 1, 1, 1), b(192, 168, 0, 9), b(172, 20, 0, 1), b(169, 254, 1, 1), b(127, 0, 0, 1), b(100, 64, 0, 1), b(100, 127, 255, 255))) assertTrue(ServerAddress.isPrivate(a))
        for (a in listOf(b(8, 8, 8, 8), b(172, 32, 0, 1), b(192, 0, 0, 1), b(0, 0, 0, 0), b(100, 63, 0, 1), b(100, 128, 0, 1), b())) assertFalse(ServerAddress.isPrivate(a))
        fun v6(first: Int, second: Int, last: Int = 1) = ByteArray(16).also { it[0] = first.toByte(); it[1] = second.toByte(); it[15] = last.toByte() }
        for (a in listOf(v6(0, 0), v6(0xfe, 0x80), v6(0xfe, 0xbf), v6(0xfc, 0), v6(0xfd, 0x12))) assertTrue(ServerAddress.isPrivate(a))
        for (a in listOf(v6(0, 0, 0), v6(0, 0, 2), v6(0x20, 1), v6(0xfe, 0xc0), v6(0xff, 2))) assertFalse(ServerAddress.isPrivate(a))
    }

    @Test fun `an address of the kind Tailscale gives has a sentence of its own`() {
        val said = ServerAddress.caution("http://100.101.102.103:11434/v1")!!
        assertTrue(said, "Tailscale" in said && "mobile networks" in said && "could read" in said)
        assertTrue("Anyone on the same network" in ServerAddress.caution("http://nas:11434")!!)
        assertTrue(ServerAddress.keyOptional("http://nas:11434")); assertNull(ServerAddress.refusal("http://nas:11434"))
    }

    @Test fun `what a person is told`() {
        assertTrue(ServerAddress.caution("http://192.168.1.4:11434/v1")!!.contains("Anyone on the same network could read"))
        assertNull("nothing leaves the phone", ServerAddress.caution("http://127.0.0.1:8080/v1")); assertNull(ServerAddress.caution("https://192.168.1.4/v1")); assertNull(ServerAddress.caution("http://x.com"))
        assertNotNull(ServerAddress.refusal("http://api.example.com/v1")); assertNotNull(ServerAddress.refusal("192.168.1.4"))
        assertNull(ServerAddress.refusal("http://192.168.1.4:11434/v1")); assertNull(ServerAddress.refusal("https://api.openai.com/v1"))
        for (p in KnownProvider.entries.filter { it.baseUrl.isNotEmpty() }) { assertNull(ServerAddress.refusal(p.baseUrl)); assertFalse(ServerAddress.keyOptional(p.baseUrl)) }
    }

    @Test fun `a key stays with the server it was given for`() {
        assertTrue(ServerAddress.sameServer("https://a.com/v1", "https://a.com:443/v2/")); assertTrue(ServerAddress.sameServer("http://nas.lan/v1", "HTTP://NAS.lan:80"))
        assertFalse(ServerAddress.sameServer("https://a.com", "http://a.com")); assertFalse(ServerAddress.sameServer("https://a.com", "https://a.com:8443"))
        assertFalse(ServerAddress.sameServer("https://a.com", "http://192.168.1.4")); assertFalse(ServerAddress.sameServer("", ""))
    }

    @Test fun `no key means no line about one`() {
        assertEquals(emptyMap<String, String>(), ModelList.headers(ProviderKind.OPENAI_COMPATIBLE, ""))
        assertEquals(mapOf("Authorization" to "Bearer k"), ModelList.headers(ProviderKind.OPENAI_COMPATIBLE, "k"))
    }
}
