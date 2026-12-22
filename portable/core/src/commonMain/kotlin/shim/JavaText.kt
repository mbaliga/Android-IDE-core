// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.text

import dev.fonebrew.portable.Host
import java.util.Locale

object Normalizer {
    enum class Form { NFC, NFD, NFKC, NFKD }
    fun normalize(s: CharSequence, f: Form): String { val t = s.toString(); return if (t.all { it.code < 0x80 }) t else Host.normalize(t, f.name) }
}
class Collator private constructor(private val lang: String) : Comparator<Any> {
    var strength = 2; var decomposition = 0
    override fun compare(a: Any, b: Any): Int = Host.compare(a.toString(), b.toString(), lang)
    companion object { const val PRIMARY = 0; const val SECONDARY = 1; const val TERTIARY = 2; const val CANONICAL_DECOMPOSITION = 1; fun getInstance(l: Locale) = Collator(l.toLanguageTag()) }
}
class BreakIterator private constructor(private val lang: String) {
    private var at: List<Int> = listOf(0); private var i = 0
    fun setText(s: String) { at = Host.wordBoundaries(s, lang); i = 0 }
    fun first(): Int { i = 0; return at[0] }
    fun next(): Int = if (i + 1 < at.size) at[++i] else DONE
    companion object { const val DONE = -1; fun getWordInstance(l: Locale) = BreakIterator(l.toLanguageTag()) }
}
