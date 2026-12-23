// SPDX-License-Identifier: GPL-3.0-or-later
package android.util

object Log {
    fun d(t: String, m: String, e: Throwable? = null): Int = 0
    fun i(t: String, m: String, e: Throwable? = null): Int = 0
    fun w(t: String, m: String, e: Throwable? = null): Int { println("$t: $m"); return 0 }
    fun e(t: String, m: String, e: Throwable? = null): Int { println("$t: $m"); return 0 }
}

object Base64 {
    const val DEFAULT = 0; const val NO_PADDING = 1; const val NO_WRAP = 2; const val URL_SAFE = 8
    fun encodeToString(b: ByteArray, flags: Int): String {
        val e = if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()
        val s = e.encodeToString(b).let { if (flags and NO_PADDING != 0) it.trimEnd('=') else it }
        return if (flags and NO_WRAP != 0) s else s.chunked(76).joinToString("") { it + "\n" }
    }
    fun decode(s: String, flags: Int): ByteArray { val c = s.filterNot { it.isWhitespace() }.trimEnd('='); require(c.length % 4 != 1) { "bad base-64" }; val p = c + "=".repeat((4 - c.length % 4) % 4); return (if (flags and URL_SAFE != 0) java.util.Base64.getUrlDecoder() else java.util.Base64.getDecoder()).decode(p) }
}
