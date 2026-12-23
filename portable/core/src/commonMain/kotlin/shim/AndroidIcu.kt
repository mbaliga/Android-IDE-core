// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package android.icu.text

/** Android's own word breaker is not here; the shared Segmenter asks, is refused, and uses java.text's. */
class BreakIterator private constructor() {
    fun setText(s: String) {}
    fun first(): Int = DONE
    fun next(): Int = DONE
    val ruleStatus get() = 0
    companion object { const val DONE = -1; fun getWordInstance(l: java.util.Locale): BreakIterator = throw UnsupportedOperationException("not Android") }
}
