// SPDX-License-Identifier: GPL-3.0-or-later
package android.util

object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2

    fun encodeToString(bytes: ByteArray, flags: Int): String =
        java.util.Base64.getEncoder().let { if (flags and NO_PADDING != 0) it.withoutPadding() else it }.encodeToString(bytes)
    fun decode(text: String, flags: Int): ByteArray = java.util.Base64.getMimeDecoder().decode(text)
}

/** The journal of the app's own log: standard error, which Ubuntu Touch keeps on the phone. */
object Log {
    fun d(tag: String, message: String): Int = 0
    fun i(tag: String, message: String): Int = say(tag, message, null)
    fun w(tag: String, message: String): Int = say(tag, message, null)
    fun w(tag: String, message: String, t: Throwable?): Int = say(tag, message, t)
    fun e(tag: String, message: String): Int = say(tag, message, null)
    fun e(tag: String, message: String, t: Throwable?): Int = say(tag, message, t)
    private fun say(tag: String, message: String, t: Throwable?): Int { System.err.println("$tag: $message" + (t?.let { " (${it.javaClass.simpleName})" } ?: "")); return 0 }
}
