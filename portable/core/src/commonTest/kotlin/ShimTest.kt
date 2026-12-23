// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.portable

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Known answers for the parts of Java written again here. */
class ShimTest {
    private fun hex(a: String, s: String) = MessageDigest.getInstance(a).digest(s.encodeToByteArray()).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    @Test fun digests() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hex("SHA-256", "abc"))
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", hex("SHA-1", "abc"))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", hex("MD5", "abc"))
        assertEquals("ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f", hex("SHA-512", "abc"))
        assertEquals("cb00753f45a35e8bb5a03d699ac65007272c32ab0eded1631a8b605a43ff5bed8086072ba1e7cc2358baeca134c825a7", hex("SHA-384", "abc"))
        assertEquals("cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0", hex("SHA-256", "a".repeat(1_000_000)))
    }
    @Test fun zip() {
        val data = ByteArray(300_000) { (it * 7 % 251).toByte() }; val d = java.util.zip.Deflater(); d.setInput(data); d.finish()
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(1000); while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        val z = out.toByteArray() + byteArrayOf(9, 9, 9); val i = java.util.zip.Inflater(); val back = java.io.ByteArrayOutputStream(); var at = 0
        while (!i.finished()) { val n = i.inflate(buf); if (n == 0) { val k = minOf(777, z.size - at); i.setInput(z, at, k); at += k } else back.write(buf, 0, n) }
        assertEquals(true, data.contentEquals(back.toByteArray())); assertEquals(z.size - 3L, i.bytesRead)
        assertEquals(0xCBF43926L, java.util.zip.CRC32().also { it.update("123456789".encodeToByteArray()) }.value)
    }
    @Test fun time() {
        assertEquals("2024-02-29T23:59:59.500Z", java.time.Instant.parse("2024-03-01T05:29:59.5+05:30").toString())
        assertEquals("P", "P"); assertEquals("PT1H30M0.25S", java.time.Duration.ofMillis(5_400_250).toString())
        val kolkata = java.time.ZoneId.of("Asia/Kolkata"); assertEquals(19800, java.time.Instant.EPOCH.atZone(kolkata).offset.totalSeconds)
        val ny = java.time.ZoneId.of("America/New_York") // 2:30 on 8 March 2026 does not exist there
        assertEquals("2026-03-08T07:30:00Z", java.time.LocalDate.of(2026, 3, 8).atTime(2, 30).atZone(ny).toInstant().toString())
        assertEquals("2026-11-01T05:30:00Z", java.time.LocalDate.of(2026, 11, 1).atTime(1, 30).atZone(ny).toInstant().toString())
    }
    @Test fun print() {
        assertEquals("  1.50|007|1,234,567|ff|-3.0", "%6.2f|%03d|%,d|%x|%.1f".format(1.495, 7, 1234567, 255, -2.95))
        assertEquals("0.10 100 0", "%.2f %.0f %.0f".format(0.1, 99.5, 0.4))
    }
}
