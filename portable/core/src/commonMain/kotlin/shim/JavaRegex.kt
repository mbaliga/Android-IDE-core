// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.util.regex

import dev.fonebrew.portable.Host

/** Characters one try may read past its start. Each takes under 3 KB of the 256 MB that Host.onDeepStack has. */
private const val DEEPEST = 60_000

class PatternSyntaxException(val description: String?, val pattern: String, val index: Int = -1) : IllegalArgumentException(description)
class Pattern private constructor(internal val r: Regex, private val deep: Boolean) {
    fun matcher(s: CharSequence) = Matcher(r, s, deep)
    fun pattern() = r.pattern
    companion object {
        const val CASE_INSENSITIVE = 2; const val MULTILINE = 8; const val UNICODE_CASE = 64; const val DOTALL = 32
        fun compile(p: String, flags: Int = 0): Pattern {
            val o = HashSet<RegexOption>(); if (flags and CASE_INSENSITIVE != 0) o += RegexOption.IGNORE_CASE; if (flags and MULTILINE != 0) o += RegexOption.MULTILINE
            val src = here(if (flags and DOTALL != 0) dotAll(p) else p)
            return try { Pattern(Regex(src, o), REPEATS_A_GROUP.containsMatchIn(p)) } catch (e: Throwable) { throw PatternSyntaxException(e.message ?: "bad pattern", p) }
        }
        /**
         * Kotlin's engine on an iPhone has no name for "any number", no code points past FFFF by number, and reads
         * the whole text again for each look behind it. The same questions, asked in a way it answers quickly.
         */
        internal fun here(p: String): String {
            if ('\\' !in p) return p
            val q = if (p.startsWith(NOT_IN_A_WORD)) "(?:\\b(?=[\\p{L}\\p{N}_])|\\B(?![\\p{L}\\p{N}_]))" + p.substring(NOT_IN_A_WORD.length) else p
            return buildString { var i = 0
                while (i < q.length) {
                    if (q[i] != '\\' || i + 1 >= q.length) { append(q[i++]); continue }
                    val end = q.indexOf('}', i)
                    if (q.startsWith("\\p{N}", i)) append("[\\p{Nd}\\p{Nl}\\p{No}]") else if (q.startsWith("\\P{N}", i)) append("[^\\p{Nd}\\p{Nl}\\p{No}]")
                    else if (q.startsWith("\\x{", i) && end > 0) { val cp = q.substring(i + 3, end).toIntOrNull(16); if (cp == null || cp !in 0..0x10FFFF) append(q, i, end + 1) else appendCodePoint(cp) }
                    else { append(q[i]).append(q[i + 1]); i += 2; continue }
                    i = end + 1
                } }
        }
        private const val NOT_IN_A_WORD = "(?<![\\p{L}\\p{N}_])"
        /** Kotlin's engine goes one call deeper for each time around such a group, and an iPhone ends an app whose stack runs out. */
        private val REPEATS_A_GROUP = Regex("\\)[*+{]")
        fun quote(s: String): String = Regex.escape(s)
        /** `.` outside a class or an escape becomes "any character at all". */
        fun dotAll(p: String): String = buildString { var i = 0; var set = false
            while (i < p.length) { val c = p[i]; when { c == '\\' && i + 1 < p.length -> { append(c).append(p[i + 1]); i++ }; c == '[' -> { set = true; append(c) }; c == ']' -> { set = false; append(c) }; c == '.' && !set -> append("[\\s\\S]"); else -> append(c) }; i++ } }
    }
}
/** Matches over the whole text, and skips hits outside the region, so look-around and anchors see past its edges. */
class Matcher internal constructor(private val r: Regex, private var s: CharSequence, private val deep: Boolean = false) {
    private var m: MatchResult? = null; private var from = 0; private var end = -1; private var app = 0
    fun region(a: Int, b: Int): Matcher { from = a; end = b; m = null; return this }
    fun useTransparentBounds(b: Boolean) = this
    fun useAnchoringBounds(b: Boolean) = this
    fun find(): Boolean {
        val stop = if (end < 0) s.length else end
        if (from > stop) { m = null; return false }
        m = (if (deep) Host.onDeepStack { findDeep(stop) } else r.find(s, from))?.takeIf { it.range.last + 1 <= stop }
        m?.let { from = if (it.range.isEmpty()) it.range.first + 1 else it.range.last + 1 }
        return m != null
    }
    /** Tries each place itself, so it knows how far one try has gone, and gives up like a full stack on the JVM. */
    private fun findDeep(stop: Int): MatchResult? {
        var start = 0
        val seen = object : CharSequence {
            override val length get() = s.length
            override fun get(index: Int): Char { if (index - start > DEEPEST) throw StackOverflowError("This pattern goes too deep."); return s[index] }
            override fun subSequence(startIndex: Int, endIndex: Int) = s.subSequence(startIndex, endIndex)
            override fun toString() = s.toString()
        }
        for (at in from..stop) { start = at; r.matchAt(seen, at)?.let { return it } }
        return null
    }
    fun find(at: Int): Boolean { from = at; return find() }
    fun matches(): Boolean {
        m = if (deep) Host.onDeepStack { if (s.length > DEEPEST) throw StackOverflowError("This pattern goes too deep."); if (end < 0) r.matchEntire(s) else r.matchAt(s, from)?.takeIf { it.range.last + 1 == end } } else if (end < 0) r.matchEntire(s) else r.matchAt(s, from)?.takeIf { it.range.last + 1 == end }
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
