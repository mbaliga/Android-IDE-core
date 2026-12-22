// SPDX-License-Identifier: GPL-3.0-or-later
// The JVM corners of the Kotlin standard library and java.lang that the shared code leans on, for targets
// with no JVM. Declared in the kotlin packages so the shared files compile unchanged (their names are
// visible there without an import). Compiled with -Xallow-kotlin-package.
@file:Suppress("unused", "NOTHING_TO_INLINE", "PackageDirectoryMismatch", "FunctionName", "UNUSED_PARAMETER", "EXTENSION_SHADOWED_BY_MEMBER")

package kotlin

import dev.fonebrew.portable.Host
import dev.fonebrew.portable.HostLock
import kotlin.math.pow

@Target(AnnotationTarget.FIELD)
expect annotation class Volatile()

// Markers for the JVM only. They mean nothing here, and only need to exist.
annotation class JvmInline
annotation class JvmStatic
annotation class JvmField
annotation class JvmOverloads
annotation class JvmName(val name: String)

/** No effect here: the callers in portable/ keep each such object on one thread at a time. */
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER)
annotation class Synchronized

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER, AnnotationTarget.CONSTRUCTOR)
annotation class Throws(vararg val exceptionClasses: kotlin.reflect.KClass<out Throwable>)

@PublishedApi internal val everyLock = HostLock()

/** One lock for the whole program. Coarse, and it cannot deadlock against itself. */
inline fun <R> synchronized(lock: Any, block: () -> R): R {
    everyLock.lock()
    try { return block() } finally { everyLock.unlock() }
}

object System {
    fun currentTimeMillis(): Long = Host.nowMillis()
    fun nanoTime(): Long = Host.nanoTime()
    fun arraycopy(src: ByteArray, srcPos: Int, dest: ByteArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: IntArray, srcPos: Int, dest: IntArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun arraycopy(src: CharArray, srcPos: Int, dest: CharArray, destPos: Int, length: Int) { src.copyInto(dest, destPos, srcPos, srcPos + length) }
    fun getProperty(name: String): String? = when (name) { "user.dir" -> Host.realpath("."); "java.io.tmpdir" -> Host.tempDir(); "line.separator" -> "\n"; else -> null }
    fun getProperty(name: String, def: String): String = getProperty(name) ?: def
    fun getenv(name: String): String? = null
}

object Math {
    fun exp(a: Double) = kotlin.math.exp(a)
    fun max(a: Int, b: Int) = maxOf(a, b)
    fun max(a: Long, b: Long) = maxOf(a, b)
    fun min(a: Int, b: Int) = minOf(a, b)
    fun min(a: Long, b: Long) = minOf(a, b)
    fun floorDiv(a: Long, b: Long) = a.floorDiv(b)
    fun floorMod(a: Long, b: Long) = a.mod(b)
    fun floorMod(a: Int, b: Int) = a.mod(b)
    fun round(d: Double): Long = kotlin.math.floor(d + 0.5).toLong()
    fun round(d: Float): Int = kotlin.math.floor(d + 0.5f).toInt()
    fun rint(d: Double): Double = kotlin.math.round(d)
    fun floor(d: Double) = kotlin.math.floor(d)
    fun ceil(d: Double) = kotlin.math.ceil(d)
    fun pow(a: Double, b: Double) = a.pow(b)
    fun abs(d: Double) = kotlin.math.abs(d)
    fun abs(d: Float) = kotlin.math.abs(d)
    fun abs(d: Int) = kotlin.math.abs(d)
    fun abs(d: Long) = kotlin.math.abs(d)
    fun sqrt(d: Double) = kotlin.math.sqrt(d)
    fun max(a: Double, b: Double) = maxOf(a, b)
    fun min(a: Double, b: Double) = minOf(a, b)
    fun max(a: Float, b: Float) = maxOf(a, b)
    fun min(a: Float, b: Float) = minOf(a, b)
    fun addExact(a: Long, b: Long): Long { val r = a + b; if (((a xor r) and (b xor r)) < 0) throw ArithmeticException("long overflow"); return r }
    fun addExact(a: Int, b: Int): Int { val r = a.toLong() + b; if (r.toInt().toLong() != r) throw ArithmeticException("integer overflow"); return r.toInt() }
    fun multiplyExact(a: Long, b: Long): Long {
        val r = a * b
        if (a != 0L && (r / a != b || (a == -1L && b == Long.MIN_VALUE))) throw ArithmeticException("long overflow")
        return r
    }
    fun toIntExact(a: Long): Int { if (a.toInt().toLong() != a) throw ArithmeticException("integer overflow"); return a.toInt() }
}

object Character {
    const val MIN_SUPPLEMENTARY_CODE_POINT = 0x10000
    const val MAX_CODE_POINT = 0x10FFFF
    fun isHighSurrogate(c: Char) = c.isHighSurrogate()
    fun isLowSurrogate(c: Char) = c.isLowSurrogate()
    fun isSurrogate(c: Char) = c.isSurrogate()
    fun isSurrogatePair(a: Char, b: Char) = a.isHighSurrogate() && b.isLowSurrogate()
    fun charCount(cp: Int) = if (cp >= 0x10000) 2 else 1
    fun codePointAt(s: CharSequence, i: Int): Int = s.cpAt(i)
    fun codePointCount(s: CharSequence, from: Int, to: Int): Int = s.toString().codePointCount(from, to)
    fun highSurrogate(cp: Int): Char = (0xD800 + ((cp - 0x10000) shr 10)).toChar()
    fun lowSurrogate(cp: Int): Char = (0xDC00 + ((cp - 0x10000) and 0x3FF)).toChar()
    const val CONTROL: Byte = 15; const val FORMAT: Byte = 16; const val NON_SPACING_MARK: Byte = 6; const val ENCLOSING_MARK: Byte = 7; const val COMBINING_SPACING_MARK: Byte = 8
    const val LINE_SEPARATOR: Byte = 13; const val PARAGRAPH_SEPARATOR: Byte = 14
    fun getType(cp: Int): Int = if (cp < 0x10000) when (cp.toChar().category) {
        CharCategory.CONTROL -> 15; CharCategory.FORMAT -> 16; CharCategory.NON_SPACING_MARK -> 6; CharCategory.ENCLOSING_MARK -> 7; CharCategory.COMBINING_SPACING_MARK -> 8
        CharCategory.LINE_SEPARATOR -> 13; CharCategory.PARAGRAPH_SEPARATOR -> 14; else -> 0
    } else if (cp in 0x1F3FB..0x1F3FF) 0 else if (cp in 0xE0000..0xE007F) 16 else if (cp in 0xE0100..0xE01EF || cp in 0x101FD..0x102E0 || cp in 0x1E8D0..0x1E94A) 6 else 0
    fun codePointBefore(s: CharSequence, i: Int): Int = s.cpBefore(i)
    fun toCodePoint(hi: Char, lo: Char) = ((hi.code - 0xD800) shl 10) + (lo.code - 0xDC00) + 0x10000
    fun toChars(cp: Int): CharArray = if (cp < 0x10000) charArrayOf(cp.toChar())
        else charArrayOf((0xD800 + ((cp - 0x10000) shr 10)).toChar(), (0xDC00 + ((cp - 0x10000) and 0x3FF)).toChar())
    fun toString(cp: Int): String = toChars(cp).concatToString()
    fun isLetter(cp: Int): Boolean = if (cp < 0x10000) cp.toChar().isLetter() else astralLetter(cp)
    fun isDigit(cp: Int): Boolean = if (cp < 0x10000) cp.toChar().isDigit() else cp in 0x1D7CE..0x1D7FF
    fun isLetterOrDigit(cp: Int): Boolean = isLetter(cp) || isDigit(cp)
    fun isLetter(c: Char) = c.isLetter()
    fun isDigit(c: Char) = c.isDigit()
    fun isLetterOrDigit(c: Char) = c.isLetterOrDigit()
    fun isWhitespace(cp: Int) = cp < 0x10000 && cp.toChar().isWhitespace()
    fun isWhitespace(c: Char) = c.isWhitespace()
    fun isISOControl(cp: Int) = cp in 0..0x1F || cp in 0x7F..0x9F
    fun isISOControl(c: Char) = c.isISOControl()
    fun toLowerCase(cp: Int): Int = if (cp < 0x10000) cp.toChar().lowercaseChar().code else cp
    fun toLowerCase(c: Char): Char = c.lowercaseChar()
    fun toUpperCase(cp: Int): Int = if (cp < 0x10000) cp.toChar().uppercaseChar().code else cp
    fun toUpperCase(c: Char): Char = c.uppercaseChar()
    fun digit(c: Char, radix: Int): Int = c.digitToIntOrNull(radix) ?: -1
    fun digit(cp: Int, radix: Int): Int = if (cp < 0x10000) digit(cp.toChar(), radix) else -1
    fun getNumericValue(c: Char): Int = c.digitToIntOrNull(36) ?: -1
    fun getNumericValue(cp: Int): Int = if (cp < 0x10000) getNumericValue(cp.toChar()) else -1

    // Letters outside the first 65,536 code points, by block: scripts, maths letters and the CJK extensions.
    private fun astralLetter(cp: Int) = cp in 0x10000..0x100FA || cp in 0x10280..0x10FFF || cp in 0x11000..0x11FFF ||
        cp in 0x12000..0x1254F || cp in 0x13000..0x143FF || cp in 0x16800..0x16FFF || cp in 0x17000..0x1B2FF ||
        cp in 0x1D400..0x1D7CB || cp in 0x1E000..0x1EEFF || cp in 0x20000..0x323AF
}

object Integer {
    const val MAX_VALUE = Int.MAX_VALUE
    fun toHexString(v: Int): String = v.toUInt().toString(16)
    fun toOctalString(v: Int): String = v.toUInt().toString(8)
    fun toBinaryString(v: Int): String = v.toUInt().toString(2)
    fun parseInt(s: String): Int = s.toInt()
    fun parseInt(s: String, radix: Int): Int = s.toInt(radix)
    fun bitCount(v: Int): Int = v.countOneBits()
    fun compare(a: Int, b: Int) = a.compareTo(b)
}

open class VirtualMachineError(message: String? = null) : Error(message)
/** Never thrown here: a stack that runs out ends the program on this platform. */
class StackOverflowError(message: String? = null) : VirtualMachineError(message)
class OutOfMemoryError(message: String? = null) : VirtualMachineError(message)
class InterruptedException(message: String? = null) : Exception(message)
class CloneNotSupportedException(message: String? = null) : Exception(message)
class SecurityException(message: String? = null, cause: Throwable? = null) : RuntimeException(message, cause)

class ThreadLocal<T> private constructor(private val make: () -> T) {
    private var held: T? = null
    fun get(): T = held ?: make().also { held = it }
    companion object { fun <T> withInitial(make: () -> T): ThreadLocal<T> = ThreadLocal(make) }
}

/** Only `javaClass.simpleName` and `javaClass.name` are ever asked for. */
class JavaClass(val simpleName: String) { val name: String get() = simpleName }
val Any.javaClass: JavaClass get() = JavaClass(this::class.simpleName ?: "Object")

internal fun CharSequence.cpAt(i: Int): Int {
    val c = this[i]
    if (c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) return Character.toCodePoint(c, this[i + 1])
    return c.code
}
internal fun CharSequence.cpBefore(i: Int): Int {
    val c = this[i - 1]
    if (c.isLowSurrogate() && i >= 2 && this[i - 2].isHighSurrogate()) return Character.toCodePoint(this[i - 2], c)
    return c.code
}

class JavaType<T : Any>(val simpleName: String) { val name: String get() = simpleName }
val <T : Any> kotlin.reflect.KClass<T>.java: JavaType<T> get() = JavaType(simpleName ?: "Object")
