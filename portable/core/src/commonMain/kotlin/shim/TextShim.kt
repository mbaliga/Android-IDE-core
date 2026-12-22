// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER", "EXTENSION_SHADOWED_BY_MEMBER")

package kotlin.text

import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

object Charsets {
    val UTF_8 = Charset("UTF-8")
    val US_ASCII = Charset("US-ASCII")
    val ISO_8859_1 = Charset("ISO-8859-1")
    val UTF_16LE = Charset("UTF-16LE")
    val UTF_16BE = Charset("UTF-16BE")
    val UTF_16 = Charset("UTF-16")
}

fun String.toByteArray(charset: Charset = Charsets.UTF_8): ByteArray = charset.encode(this)
fun String(bytes: ByteArray, charset: Charset = Charsets.UTF_8): String = charset.decode(bytes, 0, bytes.size)
fun String(bytes: ByteArray, off: Int, len: Int, charset: Charset = Charsets.UTF_8): String = charset.decode(bytes, off, len)
fun String(chars: CharArray): String = chars.concatToString()
fun String(chars: CharArray, off: Int, len: Int): String = chars.concatToString(off, off + len)
fun String(codePoints: IntArray, off: Int, len: Int): String = buildString { for (i in off until off + len) appendCodePoint(codePoints[i]) }
fun ByteArray.toString(charset: Charset): String = String(this, charset)

fun String.lowercase(locale: Locale): String = lowercase()
fun String.uppercase(locale: Locale): String = uppercase()
fun Char.lowercase(locale: Locale): String = lowercase()
fun Char.uppercase(locale: Locale): String = uppercase()
fun Char.titlecase(locale: Locale): String = titlecase()

fun String.codePointAt(i: Int): Int = cpAt(i)
fun String.codePointBefore(i: Int): Int = cpBefore(i)
fun String.codePointCount(from: Int, to: Int): Int {
    var n = 0; var i = from
    while (i < to) { i += if (this[i].isHighSurrogate() && i + 1 < to && this[i + 1].isLowSurrogate()) 2 else 1; n++ }
    return n
}
fun String.offsetByCodePoints(index: Int, by: Int): Int {
    var i = index
    if (by >= 0) repeat(by) { if (i >= length) throw IndexOutOfBoundsException(); i += Character.charCount(cpAt(i)) }
    else repeat(-by) { if (i <= 0) throw IndexOutOfBoundsException(); i -= Character.charCount(cpBefore(i)) }
    return i
}
fun CharSequence.codePoints(): java.util.stream.IntStream {
    val out = ArrayList<Int>(length); var i = 0
    while (i < length) { val cp = cpAt(i); out += cp; i += Character.charCount(cp) }
    return java.util.stream.IntStream(out.toIntArray())
}
fun Char.isJavaIdentifierStart() = isLetter() || this == '_' || this == '$'
fun Char.isJavaIdentifierPart() = isLetterOrDigit() || this == '_' || this == '$'
fun StringBuilder.append(c: CharArray, off: Int, len: Int): StringBuilder = appendRange(c, off, off + len)
fun StringBuilder.delete(from: Int, to: Int): StringBuilder = deleteRange(from, minOf(to, length))
fun StringBuilder.appendCodePoint(cp: Int): StringBuilder { for (c in Character.toChars(cp)) append(c); return this }

fun String.format(vararg args: Any?): String = Printf.format(this, args)
fun String.format(locale: Locale?, vararg args: Any?): String = Printf.format(this, args)
fun String.Companion.format(format: String, vararg args: Any?): String = Printf.format(format, args)
fun String.Companion.format(locale: Locale?, format: String, vararg args: Any?): String = Printf.format(format, args)

fun String.toBigDecimalOrNull(): java.math.BigDecimal? = java.math.BigDecimal.parse(this)

/** The part of java.util.Formatter the shared code uses: `%[flags][width][.precision]` with d s f x X c b % n o e. */
internal object Printf {
    fun format(f: String, args: Array<out Any?>): String {
        val out = StringBuilder(); var i = 0; var next = 0
        while (i < f.length) {
            val c = f[i]
            if (c != '%') { out.append(c); i++; continue }
            i++
            var flags = ""; var width = 0; var precision = -1; var index = -1
            val numStart = i; var j = i
            while (j < f.length && f[j].isDigit()) j++
            if (j < f.length && f[j] == '$' && j > numStart) { index = f.substring(numStart, j).toInt() - 1; i = j + 1 }
            while (i < f.length && f[i] in "-+ 0,#(") { flags += f[i]; i++ }
            while (i < f.length && f[i].isDigit()) { width = width * 10 + (f[i] - '0'); i++ }
            if (i < f.length && f[i] == '.') { i++; precision = 0; while (f[i].isDigit()) { precision = precision * 10 + (f[i] - '0'); i++ } }
            val conv = f[i++]
            if (conv == '%') { out.append('%'); continue }
            if (conv == 'n') { out.append('\n'); continue }
            val arg = args[if (index >= 0) index else next++]
            var s = when (conv) {
                'd' -> { val v = (arg as Number).toLong(); val a = abs(v).toString(); sign(v < 0, flags) + if (',' in flags) group(a) else a }
                'x', 'X' -> when (arg) {
                    is Byte -> (if (arg.toInt() in -128..127) arg.toInt() and 0xff else arg.toInt()).toString(16); is Int -> arg.toUInt().toString(16); is Short -> arg.toUShort().toString(16)
                    else -> (arg as Number).toLong().toULong().toString(16)
                }.let { if (conv == 'X') it.uppercase() else it }
                'o' -> (arg as Number).toLong().toULong().toString(8)
                'f' -> { val d = (arg as? java.math.BigDecimal)?.toDouble() ?: (arg as Number).toDouble()
                    if (d.isNaN()) "NaN" else if (d.isInfinite()) (if (d < 0) "-Infinity" else "Infinity") else {
                        val t = fixed(abs(d), if (precision < 0) 6 else precision)
                        val dot = t.indexOf('.'); val whole = if (dot < 0) t else t.substring(0, dot)
                        sign(d < 0 || (d == 0.0 && 1.0 / d < 0), flags) + (if (',' in flags) group(whole) else whole) + (if (dot < 0) "" else t.substring(dot))
                    } }
                'c' -> if (arg is Int) Character.toString(arg) else arg.toString()
                'b' -> (arg as? Boolean ?: (arg != null)).toString()
                's', 'S' -> arg.toString().let { if (precision in 0 until it.length) it.substring(0, precision) else it }.let { if (conv == 'S') it.uppercase() else it }
                else -> throw IllegalArgumentException("unsupported format %$conv")
            }
            if (s.length < width) s = when {
                '-' in flags -> s.padEnd(width)
                '0' in flags -> if (s.startsWith('-') || s.startsWith('+')) s[0] + s.substring(1).padStart(width - 1, '0') else s.padStart(width, '0')
                else -> s.padStart(width)
            }
            out.append(s)
        }
        return out.toString()
    }
    private fun sign(neg: Boolean, flags: String) = if (neg) "-" else if ('+' in flags) "+" else if (' ' in flags) " " else ""
    private fun group(s: String): String = buildString { s.forEachIndexed { i, c -> if (i > 0 && (s.length - i) % 3 == 0) append(','); append(c) } }

    /** [d] (not negative) with [places] decimals, halves rounded up as Java does, from its shortest decimal form. */
    fun fixed(d: Double, places: Int): String {
        val (digits, point) = decimal(d)
        val keep = point + places
        var kept = if (keep <= 0) "0" else digits.padEnd(keep, '0').substring(0, keep)
        val up = when { keep < 0 -> false; keep < digits.length -> digits[keep] >= '5'; else -> false }
        if (up) kept = bump(if (keep <= 0) "0" else kept)
        var whole = kept.length - places
        if (keep <= 0) whole = kept.length - places
        if (whole <= 0) { kept = kept.padStart(places + 1, '0'); whole = kept.length - places }
        val w = kept.substring(0, whole).trimStart('0').ifEmpty { "0" }
        return if (places == 0) w else w + "." + kept.substring(whole)
    }
    private fun bump(s: String): String {
        val c = s.toCharArray(); var i = c.size - 1
        while (i >= 0) { if (c[i] == '9') { c[i] = '0'; i-- } else { c[i]++; return c.concatToString() } }
        return "1" + c.concatToString()
    }
    /** The digits of [d] and where the decimal point sits after them. */
    fun decimal(d: Double): Pair<String, Int> {
        val s = d.toString().lowercase(); val e = s.indexOf('e')
        val mant = if (e < 0) s else s.substring(0, e); val exp = if (e < 0) 0 else s.substring(e + 1).toInt()
        val dot = mant.indexOf('.'); val whole = if (dot < 0) mant else mant.substring(0, dot); val frac = if (dot < 0) "" else mant.substring(dot + 1)
        val raw = whole + frac; val lead = raw.length - raw.trimStart('0').length
        val digits = raw.trimStart('0').trimEnd('0')
        return if (digits.isEmpty()) "0" to 1 else digits to (whole.length + exp - lead)
    }
}

fun String.byteInputStream(charset: Charset = Charsets.UTF_8): java.io.ByteArrayInputStream = java.io.ByteArrayInputStream(charset.encode(this))
