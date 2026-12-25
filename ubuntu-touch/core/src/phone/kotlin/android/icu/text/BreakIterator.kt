// SPDX-License-Identifier: GPL-3.0-or-later
// Segmenter.kt asks Android's ICU first and Java's own word breaks when that isn't there. It isn't here.
package android.icu.text

import java.util.Locale

abstract class BreakIterator {
    abstract fun setText(text: String)
    abstract fun first(): Int
    abstract fun next(): Int

    companion object {
        const val DONE: Int = -1
        @JvmStatic fun getWordInstance(locale: Locale): BreakIterator = throw UnsupportedOperationException("no ICU outside Android")
    }
}
