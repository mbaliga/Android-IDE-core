// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.math

enum class RoundingMode { UP, DOWN, CEILING, FLOOR, HALF_UP, HALF_DOWN, HALF_EVEN, UNNECESSARY }
class MathContext(val precision: Int)
/** unscaled x 10^-scale, in 64 bits. */
class BigDecimal(private val u: Long, private val sc: Int = 0) : Comparable<BigDecimal> {
    constructor(s: String) : this(parse(s) ?: throw NumberFormatException(s))
    private constructor(o: BigDecimal) : this(o.u, o.sc)
    fun scale() = sc
    fun signum() = u.compareTo(0)
    fun movePointLeft(n: Int) = BigDecimal(u, sc + n)
    fun movePointRight(n: Int) = BigDecimal(u, sc - n)
    fun abs() = BigDecimal(kotlin.math.abs(u), sc)
    fun toDouble(): Double = (toPlainString()).toDouble()
    fun toLong(): Long = setScale(0, RoundingMode.DOWN).u
    fun setScale(n: Int, r: RoundingMode): BigDecimal {
        if (n >= sc) { var v = u; repeat(n - sc) { v = Math.multiplyExact(v, 10) }; return BigDecimal(v, n) }
        var p = 1L; repeat(sc - n) { p *= 10 }
        val q = u / p; val rem = kotlin.math.abs(u % p); val up = when (r) { RoundingMode.HALF_UP -> rem * 2 >= p; RoundingMode.HALF_DOWN -> rem * 2 > p; RoundingMode.HALF_EVEN -> rem * 2 > p || rem * 2 == p && q % 2 != 0L
            RoundingMode.UP -> rem > 0; RoundingMode.CEILING -> rem > 0 && u > 0; RoundingMode.FLOOR -> rem > 0 && u < 0; RoundingMode.DOWN -> false; RoundingMode.UNNECESSARY -> if (rem > 0) throw ArithmeticException("Rounding necessary") else false }
        return BigDecimal(if (up) q + (if (u < 0) -1 else 1) else q, n)
    }
    constructor(d: Double) : this(parse(d.toString()) ?: throw NumberFormatException(d.toString()))
    fun longValueExact(): Long = setScale(0, RoundingMode.UNNECESSARY).u
    fun round(c: MathContext): BigDecimal { val n = kotlin.math.abs(u).toString().length; return if (n <= c.precision) this else setScale(sc - (n - c.precision), RoundingMode.HALF_UP) }
    fun stripTrailingZeros(): BigDecimal { var v = u; var s = sc; if (v == 0L) return ZERO; while (v % 10 == 0L) { v /= 10; s-- }; return BigDecimal(v, s) }
    fun toPlainString(): String { if (sc <= 0) { var v = u; repeat(-sc) { v = Math.multiplyExact(v, 10) }; return v.toString() }
        val a = kotlin.math.abs(u).toString().padStart(sc + 1, '0'); return (if (u < 0) "-" else "") + a.dropLast(sc) + "." + a.takeLast(sc) }
    override fun compareTo(other: BigDecimal) = toDouble().compareTo(other.toDouble())
    override fun equals(other: Any?) = other is BigDecimal && other.u == u && other.sc == sc
    override fun hashCode() = u.hashCode() * 31 + sc
    override fun toString() = toPlainString()
    companion object {
        val ZERO = BigDecimal(0L)
        fun valueOf(v: Long) = BigDecimal(v)
        internal fun parse(s: String): BigDecimal? {
            val m = Regex("""([+-]?)(\d*)(?:\.(\d*))?(?:[eE]([+-]?\d+))?""").matchEntire(s) ?: return null
            val d = m.groupValues[2] + m.groupValues[3]; if (d.isEmpty()) return null
            val v = d.toLongOrNull() ?: return null
            return BigDecimal(if (m.groupValues[1] == "-") -v else v, m.groupValues[3].length - (m.groupValues[4].toIntOrNull() ?: 0))
        }
    }
}
