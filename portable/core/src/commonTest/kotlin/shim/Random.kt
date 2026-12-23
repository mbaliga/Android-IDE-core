// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")
package java.util
/** java.util.Random's documented generator, so seeded tests see the same numbers. */
class Random(seed: Long = System.nanoTime()) {
    private var s = (seed xor 0x5DEECE66DL) and ((1L shl 48) - 1)
    private fun next(bits: Int): Int { s = (s * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1); return (s ushr (48 - bits)).toInt() }
    fun nextInt() = next(32)
    fun nextInt(n: Int): Int { if (n and -n == n) return ((n * next(31).toLong()) shr 31).toInt(); while (true) { val b = next(31); val v = b % n; if (b - v + (n - 1) >= 0) return v } }
    fun nextLong(): Long = (next(32).toLong() shl 32) + next(32)
    fun nextBoolean() = next(1) != 0
    fun nextDouble(): Double = ((next(26).toLong() shl 27) + next(27)) * (1.0 / (1L shl 53))
    fun nextFloat(): Float = next(24) / (1 shl 24).toFloat()
    fun nextBytes(b: ByteArray) { var i = 0; while (i < b.size) { var r = nextInt(); var n = minOf(b.size - i, 4); while (n-- > 0) { b[i++] = r.toByte(); r = r shr 8 } } }
}
