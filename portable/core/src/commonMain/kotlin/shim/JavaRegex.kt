// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.util.regex

class PatternSyntaxException(val description: String?, val pattern: String, val index: Int = -1) : IllegalArgumentException(description)
class Pattern private constructor(internal val r: Regex) {
    fun matcher(s: CharSequence) = Matcher(r, s)
    fun pattern() = r.pattern
    companion object {
        const val CASE_INSENSITIVE = 2; const val MULTILINE = 8; const val UNICODE_CASE = 64; const val DOTALL = 32
        fun compile(p: String, flags: Int = 0): Pattern {
            val o = HashSet<RegexOption>(); if (flags and CASE_INSENSITIVE != 0) o += RegexOption.IGNORE_CASE; if (flags and MULTILINE != 0) o += RegexOption.MULTILINE
            val src = if (flags and DOTALL != 0) dotAll(p) else p
            return try { Pattern(Regex(src, o)) } catch (e: Throwable) { throw PatternSyntaxException(e.message ?: "bad pattern", p) }
        }
        fun quote(s: String): String = Regex.escape(s)
        /** `.` outside a class or an escape becomes "any character at all". */
        fun dotAll(p: String): String = buildString { var i = 0; var set = false
            while (i < p.length) { val c = p[i]; when { c == '\\' && i + 1 < p.length -> { append(c).append(p[i + 1]); i++ }; c == '[' -> { set = true; append(c) }; c == ']' -> { set = false; append(c) }; c == '.' && !set -> append("[\\s\\S]"); else -> append(c) }; i++ } }
    }
}
/** Matches over the whole text, and skips hits outside the region, so look-around and anchors see past its edges. */
class Matcher internal constructor(private val r: Regex, private var s: CharSequence) {
    private var m: MatchResult? = null; private var from = 0; private var end = -1; private var app = 0
    fun region(a: Int, b: Int): Matcher { from = a; end = b; m = null; return this }
    fun useTransparentBounds(b: Boolean) = this
    fun useAnchoringBounds(b: Boolean) = this
    fun find(): Boolean {
        val stop = if (end < 0) s.length else end
        if (from > stop) { m = null; return false }
        m = r.find(s, from)?.takeIf { it.range.last + 1 <= stop }
        m?.let { from = if (it.range.isEmpty()) it.range.first + 1 else it.range.last + 1 }
        return m != null
    }
    fun find(at: Int): Boolean { from = at; return find() }
    fun matches(): Boolean {
        m = if (end < 0) r.matchEntire(s) else r.matchAt(s, from)?.takeIf { it.range.last + 1 == end }
        return m != null
    }
    fun reset(): Matcher { from = 0; m = null; app = 0; return this }
    fun reset(x: CharSequence): Matcher { s = x; return reset() }
    private fun now() = m ?: throw IllegalStateException("No match found")
    fun start() = now().range.first
    fun end() = now().range.last + 1
    fun start(i: Int): Int = if (i == 0) start() else throw UnsupportedOperationException()
    fun group() = now().value
    fun group(i: Int): String? = (if (i > groupCount()) throw IndexOutOfBoundsException("No group $i") else now().groups[i])?.value
    fun groupCount() = now().groups.size - 1
    fun appendReplacement(out: StringBuilder, with: String): Matcher { out.append(s, app, start()); out.append(expand(with)); app = end(); return this }
    fun appendTail(out: StringBuilder): StringBuilder = out.append(s, app, s.length)
    private fun expand(t: String): String = buildString { var i = 0
        while (i < t.length) { val c = t[i]
            if (c == '\\') { if (i + 1 >= t.length) throw IllegalArgumentException("character to be escaped is missing"); append(t[i + 1]); i += 2; continue }
            if (c != '$') { append(c); i++; continue }
            i++; if (i >= t.length) throw IllegalArgumentException("Illegal group reference: group index is missing")
            if (t[i] == '{') { val e = t.indexOf('}', i); if (e < 0) throw IllegalArgumentException("named capturing group is missing trailing '}'"); val n = t.substring(i + 1, e); append(named(n)); i = e + 1; continue }
            if (!t[i].isDigit()) throw IllegalArgumentException("Illegal group reference")
            var g = t[i++] - '0'; if (g > groupCount()) throw IndexOutOfBoundsException("No group $g")
            while (i < t.length && t[i].isDigit() && g * 10 + (t[i] - '0') <= groupCount()) g = g * 10 + (t[i++] - '0')
            append(group(g) ?: "") } }
    private fun named(n: String): String = try { (now().groups as MatchNamedGroupCollection)[n]?.value ?: "" } catch (e: IllegalArgumentException) { throw IllegalArgumentException("No group with name {$n}") }
}
