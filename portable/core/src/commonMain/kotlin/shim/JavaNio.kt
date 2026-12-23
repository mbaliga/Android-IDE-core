// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.nio.charset

import java.nio.ByteBuffer

open class CharacterCodingException : java.io.IOException("Input could not be decoded")
class UnsupportedCharsetException(n: String) : IllegalArgumentException(n)
enum class CodingErrorAction { REPORT, REPLACE, IGNORE }

class Charset internal constructor(private val n: String) {
    fun name() = n
    override fun equals(other: Any?) = other is Charset && other.n == n
    override fun hashCode() = n.hashCode()
    override fun toString() = n
    fun newDecoder() = CharsetDecoder(this)
    internal fun encode(s: String): ByteArray = when (n) {
        "UTF-8" -> s.encodeToByteArray()
        "UTF-16LE", "UTF-16BE", "UTF-16" -> ByteArray(s.length * 2) { i -> val c = s[i / 2].code; ((if ((i % 2 == 0) == (n == "UTF-16LE")) c else c shr 8) and 0xff).toByte() }
        else -> ByteArray(s.length) { i -> val c = s[i].code; (if (c <= limit) c else CP1252.indexOf(s[i]).let { if (n == "windows-1252" && it >= 0) it + 0x80 else 63 }).toByte() }
    }
    private val limit get() = if (n == "US-ASCII") 0x7f else 0xff
    internal fun decode(b: ByteArray, off: Int = 0, len: Int = b.size, strict: Boolean = false): String = when (n) {
        "UTF-8" -> try { b.decodeToString(off, off + len, strict) } catch (e: kotlin.text.CharacterCodingException) { throw CharacterCodingException() }
        "UTF-16LE", "UTF-16BE", "UTF-16" -> {
            if (strict && len % 2 != 0) throw CharacterCodingException()
            val o = StringBuilder(len / 2)
            for (i in 0 until len / 2) { val x = b[off + 2 * i].toInt() and 0xff; val y = b[off + 2 * i + 1].toInt() and 0xff; o.append((if (n == "UTF-16LE") (y shl 8) or x else (x shl 8) or y).toChar()) }
            if (strict) for (i in o.indices) { val c = o[i]
                if (c.isHighSurrogate() && !(i + 1 < o.length && o[i + 1].isLowSurrogate()) || c.isLowSurrogate() && !(i > 0 && o[i - 1].isHighSurrogate())) throw CharacterCodingException() }
            o.toString()
        }
        else -> buildString(len) { for (i in off until off + len) { val c = b[i].toInt() and 0xff
            append(if (c in 0x80..0x9f && n == "windows-1252") CP1252[c - 0x80] else if (c > limit) '\uFFFD' else c.toChar()) } }
    }
    companion object {
        private const val CP1252 = "\u20AC\uFFFD\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152\uFFFD\u017D\uFFFD\uFFFD\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\uFFFD\u017E\u0178"
        fun forName(n: String): Charset = when (n.uppercase()) {
            "UTF-8", "UTF8" -> Charsets.UTF_8; "US-ASCII", "ASCII" -> Charsets.US_ASCII; "ISO-8859-1", "LATIN1" -> Charsets.ISO_8859_1
            "WINDOWS-1252", "CP1252" -> Charset("windows-1252"); "UTF-16LE" -> Charsets.UTF_16LE; "UTF-16BE" -> Charsets.UTF_16BE; "UTF-16" -> Charsets.UTF_16
            else -> throw UnsupportedCharsetException(n)
        }
    }
}
class CharsetDecoder(private val cs: Charset) {
    fun onMalformedInput(a: CodingErrorAction) = this
    fun onUnmappableCharacter(a: CodingErrorAction) = this
    fun decode(b: ByteBuffer): CharSequence = cs.decode(b.array(), b.position(), b.remaining(), strict = true)
}
object StandardCharsets {
    val UTF_8 get() = Charsets.UTF_8
    val US_ASCII get() = Charsets.US_ASCII
    val ISO_8859_1 get() = Charsets.ISO_8859_1
    val UTF_16LE get() = Charsets.UTF_16LE
    val UTF_16BE get() = Charsets.UTF_16BE
}
