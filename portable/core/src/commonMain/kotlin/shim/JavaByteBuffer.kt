// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.nio

enum class ByteOrder { BIG_ENDIAN, LITTLE_ENDIAN }
class ByteBuffer private constructor(private val b: ByteArray, private var p: Int, private var end: Int) {
    private var little = false
    fun order(o: ByteOrder): ByteBuffer { little = o == ByteOrder.LITTLE_ENDIAN; return this }
    fun array() = b
    fun position() = p
    fun position(n: Int): ByteBuffer { p = n; return this }
    fun limit() = end
    fun remaining() = end - p
    fun hasRemaining() = p < end
    fun put(x: Byte): ByteBuffer { b[p++] = x; return this }
    fun put(x: ByteArray): ByteBuffer { x.copyInto(b, p); p += x.size; return this }
    fun get(): Byte = b[p++]
    fun putInt(v: Int): ByteBuffer = num(v.toLong(), 4)
    fun putShort(v: Short): ByteBuffer = num(v.toLong(), 2)
    fun putLong(v: Long): ByteBuffer = num(v, 8)
    fun getInt(): Int = num(4).toInt()
    fun getLong(): Long = num(8)
    fun putFloat(v: Float): ByteBuffer = putInt(v.toRawBits())
    fun getFloat(): Float = Float.fromBits(getInt())
    val float: Float get() = getFloat()
    fun getInt(at: Int): Int { val q = p; p = at; return getInt().also { p = q } }
    private fun num(v: Long, n: Int): ByteBuffer { for (i in 0 until n) b[p + i] = (v shr (8 * (if (little) i else n - 1 - i))).toByte(); p += n; return this }
    private fun num(n: Int): Long { var v = 0L; for (i in 0 until n) v = v or ((b[p + i].toLong() and 0xff) shl (8 * (if (little) i else n - 1 - i))); p += n; return v }
    companion object {
        fun allocate(n: Int) = ByteBuffer(ByteArray(n), 0, n)
        fun wrap(b: ByteArray) = ByteBuffer(b, 0, b.size)
        fun wrap(b: ByteArray, off: Int, len: Int) = ByteBuffer(b, off, off + len)
    }
}
