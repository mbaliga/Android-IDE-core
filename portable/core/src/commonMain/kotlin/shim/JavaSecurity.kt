// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.security

import dev.fonebrew.portable.Host

class NoSuchAlgorithmException(m: String) : Exception(m)
class SecureRandom {
    fun nextBytes(b: ByteArray) { Host.random(b.size).copyInto(b) }
    fun nextInt(bound: Int): Int { while (true) { val v = nextInt() ushr 1; val r = v % bound; if (v - r + (bound - 1) >= 0) return r } }
    fun nextInt(): Int = Host.random(4).fold(0) { a, x -> (a shl 8) or (x.toInt() and 0xff) }
    fun nextLong(): Long = Host.random(8).fold(0L) { a, x -> (a shl 8) or (x.toLong() and 0xff) }
}

/** SHA-256, SHA-1 and MD5, streaming; SHA-384 and SHA-512 over what was collected. */
class MessageDigest private constructor(private val alg: String) {
    private val big = if (alg == "SHA-512" || alg == "SHA-384") java.io.ByteArrayOutputStream() else null
    private val h = IntArray(8); private val block = ByteArray(64); private var used = 0; private var total = 0L; private val w = IntArray(80)
    init { reset() }
    fun reset() {
        used = 0; total = 0; big?.reset()
        val iv = when (alg) { "SHA-256" -> IV256; else -> IV1 }; iv.copyInto(h)
    }
    fun update(b: Byte) { if (big != null) { big.write(b.toInt()); return }; block[used++] = b; total++; if (used == 64) { run(block, 0); used = 0 } }
    fun update(b: ByteArray) = update(b, 0, b.size)
    fun update(b: ByteArray, off: Int, len: Int) {
        if (big != null) { big.write(b, off, len); return }
        var i = off; val end = off + len; total += len
        if (used > 0) { val n = minOf(64 - used, len); b.copyInto(block, used, i, i + n); used += n; i += n; if (used < 64) return; run(block, 0); used = 0 }
        while (i + 64 <= end) { run(b, i); i += 64 }
        b.copyInto(block, 0, i, end); used = end - i
    }
    fun digest(b: ByteArray): ByteArray { update(b); return digest() }
    fun digest(): ByteArray {
        if (big != null) return sha512(big.toByteArray(), alg == "SHA-384").also { reset() }
        val bits = total * 8; val md5 = alg == "MD5"
        block[used++] = 0x80.toByte()
        if (used > 56) { block.fill(0, used, 64); run(block, 0); used = 0 }
        block.fill(0, used, 56)
        for (i in 0..7) block[56 + i] = (bits ushr (8 * (if (md5) i else 7 - i))).toByte()
        run(block, 0)
        val n = when (alg) { "SHA-256" -> 32; "SHA-1" -> 20; else -> 16 }
        return ByteArray(n) { i -> (h[i / 4] ushr (8 * (if (md5) i % 4 else 3 - i % 4))).toByte() }.also { reset() }
    }
    private fun be(b: ByteArray, i: Int) = ((b[i].toInt() and 0xff) shl 24) or ((b[i + 1].toInt() and 0xff) shl 16) or ((b[i + 2].toInt() and 0xff) shl 8) or (b[i + 3].toInt() and 0xff)
    private fun run(b: ByteArray, o: Int) = when (alg) { "SHA-256" -> sha256(b, o); "SHA-1" -> sha1(b, o); else -> md5(b, o) }
    private fun sha256(b: ByteArray, o: Int) {
        for (i in 0..15) w[i] = be(b, o + 4 * i)
        for (i in 16..63) { val x = w[i - 15]; val y = w[i - 2]; w[i] = w[i - 16] + (x.rotateRight(7) xor x.rotateRight(18) xor (x ushr 3)) + w[i - 7] + (y.rotateRight(17) xor y.rotateRight(19) xor (y ushr 10)) }
        var a = h[0]; var bb = h[1]; var c = h[2]; var d = h[3]; var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
        for (i in 0..63) {
            val t1 = hh + (e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)) + ((e and f) xor (e.inv() and g)) + K256[i] + w[i]
            val t2 = (a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)) + ((a and bb) xor (a and c) xor (bb and c))
            hh = g; g = f; f = e; e = d + t1; d = c; c = bb; bb = a; a = t1 + t2
        }
        h[0] += a; h[1] += bb; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
    }
    private fun sha1(b: ByteArray, o: Int) {
        for (i in 0..15) w[i] = be(b, o + 4 * i)
        for (i in 16..79) w[i] = (w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]).rotateLeft(1)
        var a = h[0]; var bb = h[1]; var c = h[2]; var d = h[3]; var e = h[4]
        for (i in 0..79) {
            val t = a.rotateLeft(5) + e + w[i] + when { i < 20 -> ((bb and c) or (bb.inv() and d)) + 0x5A827999; i < 40 -> (bb xor c xor d) + 0x6ED9EBA1; i < 60 -> ((bb and c) or (bb and d) or (c and d)) + 0x8F1BBCDC.toInt(); else -> (bb xor c xor d) + 0xCA62C1D6.toInt() }
            e = d; d = c; c = bb.rotateLeft(30); bb = a; a = t
        }
        h[0] += a; h[1] += bb; h[2] += c; h[3] += d; h[4] += e
    }
    private fun md5(b: ByteArray, o: Int) {
        for (i in 0..15) w[i] = be(b, o + 4 * i).reverseBytes()
        var a = h[0]; var bb = h[1]; var c = h[2]; var d = h[3]
        for (i in 0..63) {
            val (f, g) = when { i < 16 -> ((bb and c) or (bb.inv() and d)) to i; i < 32 -> ((d and bb) or (d.inv() and c)) to (5 * i + 1) % 16; i < 48 -> (bb xor c xor d) to (3 * i + 5) % 16; else -> (c xor (bb or d.inv())) to 7 * i % 16 }
            val t = d; d = c; c = bb; bb += (a + f + KM[i] + w[g]).rotateLeft(R[i / 16 * 4 + i % 4]); a = t
        }
        h[0] += a; h[1] += bb; h[2] += c; h[3] += d
    }
    private fun Int.reverseBytes() = (this ushr 24) or ((this ushr 8) and 0xff00) or ((this shl 8) and 0xff0000) or (this shl 24)
    companion object {
        fun getInstance(a: String): MessageDigest = MessageDigest(when (a.uppercase()) { "SHA-256", "SHA256" -> "SHA-256"; "SHA-1", "SHA1", "SHA" -> "SHA-1"; "MD5" -> "MD5"; "SHA-384", "SHA-512" -> a.uppercase(); else -> throw NoSuchAlgorithmException(a) })
        private fun primes(n: Int) = generateSequence(2) { it + 1 }.filter { p -> (2..p).takeWhile { it * it <= p }.none { p % it == 0 } }.take(n).toList()
        /** The first 64 bits after the point of a root of [p], by integer bisection over 32-bit limbs. */
        private fun root(p: Int, cube: Boolean): Long {
            fun mul(a: IntArray, b: IntArray): IntArray { val r = LongArray(a.size + b.size); for (i in a.indices) { var c = 0L; for (j in b.indices) { val t = (a[i].toLong() and M) * (b[j].toLong() and M); val u = r[i + j] + (t and M) + c; r[i + j] = u and M; c = (t ushr 32) + (u ushr 32) }; r[i + b.size] += c }; return IntArray(r.size) { r[it].toInt() } }
            val x = intArrayOf(0, 0, 0)
            for (bit in 68 downTo 0) {
                x[bit / 32] = x[bit / 32] or (1 shl (bit % 32))
                val s = mul(x, x).let { if (cube) mul(it, x) else it }; val at = if (cube) 6 else 4 // the whole part starts at bit 192 or 128
                var over = (s[at].toLong() and M) >= p || (at + 1 until s.size).any { s[it] != 0 }
                if (over && (s[at].toLong() and M) == p.toLong() && (0 until at).all { s[it] == 0 } && (at + 1 until s.size).all { s[it] == 0 }) over = false
                if (over) x[bit / 32] = x[bit / 32] and (1 shl (bit % 32)).inv()
            }
            return (x[1].toLong() shl 32) or (x[0].toLong() and M)
        }
        private const val M = 0xffffffffL
        private val K512 by lazy { primes(80).map { root(it, true) }.toLongArray() }
        private val I512 by lazy { primes(8).map { root(it, false) }.toLongArray() }
        private val I384 by lazy { primes(16).drop(8).map { root(it, false) }.toLongArray() }
        private fun sha512(m: ByteArray, short: Boolean): ByteArray {
            val h = (if (short) I384 else I512).copyOf(); val b = ByteArray((m.size + 17 + 127) / 128 * 128); m.copyInto(b); b[m.size] = 0x80.toByte()
            val bits = m.size * 8L; for (i in 0..7) b[b.size - 1 - i] = (bits ushr (8 * i)).toByte()
            val w = LongArray(80); val v = LongArray(8)
            for (o in b.indices step 128) {
                for (i in 0..15) { var x = 0L; for (j in 0..7) x = (x shl 8) or (b[o + 8 * i + j].toLong() and 0xff); w[i] = x }
                for (i in 16..79) { val x = w[i - 15]; val y = w[i - 2]; w[i] = w[i - 16] + (x.rotateRight(1) xor x.rotateRight(8) xor (x ushr 7)) + w[i - 7] + (y.rotateRight(19) xor y.rotateRight(61) xor (y ushr 6)) }
                h.copyInto(v)
                for (i in 0..79) {
                    val t1 = v[7] + (v[4].rotateRight(14) xor v[4].rotateRight(18) xor v[4].rotateRight(41)) + ((v[4] and v[5]) xor (v[4].inv() and v[6])) + K512[i] + w[i]
                    val t2 = (v[0].rotateRight(28) xor v[0].rotateRight(34) xor v[0].rotateRight(39)) + ((v[0] and v[1]) xor (v[0] and v[2]) xor (v[1] and v[2]))
                    v[7] = v[6]; v[6] = v[5]; v[5] = v[4]; v[4] = v[3] + t1; v[3] = v[2]; v[2] = v[1]; v[1] = v[0]; v[0] = t1 + t2
                }
                for (i in 0..7) h[i] += v[i]
            }
            return ByteArray(if (short) 48 else 64) { (h[it / 8] ushr (56 - 8 * (it % 8))).toByte() }
        }
        fun isEqual(a: ByteArray, b: ByteArray): Boolean { if (a.size != b.size) return false; var r = 0; for (i in a.indices) r = r or (a[i].toInt() xor b[i].toInt()); return r == 0 }
        private val IV256 = intArrayOf(0x6a09e667, 0xbb67ae85.toInt(), 0x3c6ef372, 0xa54ff53a.toInt(), 0x510e527f, 0x9b05688c.toInt(), 0x1f83d9ab, 0x5be0cd19)
        private val IV1 = intArrayOf(0x67452301, 0xEFCDAB89.toInt(), 0x98BADCFE.toInt(), 0x10325476, 0xC3D2E1F0.toInt())
        private val R = intArrayOf(7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21)
        private val KM = IntArray(64) { (kotlin.math.abs(kotlin.math.sin(it + 1.0)) * 4294967296.0).toLong().toInt() }
        private val K256 = ("428a2f9871374491b5c0fbcfe9b5dba53956c25b59f111f1923f82a4ab1c5ed5d807aa9812835b01243185be550c7dc372be5d7480deb1fe9bdc06a7c19bf174e49b69c1efbe47860fc19dc6240ca1cc2de92c6f4a7484aa5cb0a9dc76f988da" +
            "983e5152a831c66db00327c8bf597fc7c6e00bf3d5a7914706ca63511429296727b70a852e1b21384d2c6dfc53380d13650a7354766a0abb81c2c92e92722c85a2bfe8a1a81a664bc24b8b70c76c51a3d192e819d6990624f40e3585106aa070" +
            "19a4c1161e376c082748774c34b0bcb5391c0cb34ed8aa4a5b9cca4f682e6ff3748f82ee78a5636f84c878148cc7020890befffaa4506cebbef9a3f7c67178f2").chunked(8).map { it.toLong(16).toInt() }.toIntArray()
    }
}
