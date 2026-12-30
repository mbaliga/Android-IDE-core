// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.net

import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * What went wrong, for a person: what happened and what they can do. The number a server answered with stays,
 * in brackets, because it is what help pages and support ask for.
 */
object Trouble {
    /** [who] answered with [code] where it should have done what was asked. [said] is its own reason, if it gave one. */
    fun answered(who: String, code: Int, said: String? = null): String {
        val what = when (code) {
            400, 422 -> "$who couldn't use what it was sent ($code)."
            401 -> "$who didn't accept the key or token ($code). Check it in Settings."
            402 -> "$who wants to be paid first ($code). Look at your account there."
            403 -> "$who doesn't allow this ($code). Check what your key or token may do."
            404, 410 -> "$who has nothing there ($code). Check the name and the address."
            408, 504 -> "$who took too long to answer ($code). Try again."
            409, 412 -> "Something changed at $who in the meantime ($code). Look at it and try again."
            413 -> "That is more than $who takes at once ($code). Try with less."
            429 -> "$who says that is too much for now ($code). Wait a little, or look at your allowance there."
            in 300..399 -> "$who sent Fonebrew somewhere else ($code). Check the address."
            in 500..599 -> "$who has a problem of its own ($code). Try again later."
            else -> "$who gave an answer Fonebrew can't use ($code)."
        }
        val reason = said?.trim()?.takeIf { it.isNotEmpty() } ?: return what
        return "$what It said: ${ended(reason)}"
    }

    /** The reason out of a server's answer: the message in its JSON, or nothing when the answer isn't meant to be read. */
    fun reasonIn(body: String?): String? {
        val t = body?.trim().orEmpty()
        val o = runCatching { if (t.startsWith("[")) JSONArray(t).optJSONObject(0) else JSONObject(t) }.getOrNull() ?: return null
        val inside = o.optJSONObject("error")
        val found = listOf(inside to "message", o to "message", o to "error_description", o to "detail", o to "error").firstNotNullOfOrNull { (at, key) -> (at?.opt(key) as? String)?.takeIf { it.isNotBlank() } }
        val errors = (o.optJSONArray("errors")?.opt(0) as? String)
        return (found ?: errors)?.replace(Regex("\\s+"), " ")?.trim()?.take(300)
    }

    /** What [t] means. Its own words are kept where they are already a sentence, and [otherwise] stands in where they aren't. */
    fun of(t: Throwable?, otherwise: String): String {
        val chain = generateSequence(t) { it.cause }.take(6).toList()
        for (e in chain) when (e) {
            is OutOfMemoryError -> return NO_MEMORY
            is UnknownHostException, is NoRouteToHostException -> return "It couldn't be reached. Check the connection and the address."
            is ConnectException -> return "Nothing answered at that address. Check that it is right and switched on."
            is SocketTimeoutException -> return TOO_LONG
            is SSLException -> return "The connection wasn't safe, so it was stopped. Check the address, and this phone's date and time."
            is FileNotFoundException -> return "That file couldn't be opened."
            is ProtocolException, is EOFException, is SocketException -> return CUT
            else -> sentence(e.message)?.let { return it }
        }
        return words(chain.firstNotNullOfOrNull { it.message?.takeIf(String::isNotBlank) }, otherwise)
    }

    /** Whether [t] means that this phone has no room left, for a file or for the database. */
    fun isFull(t: Throwable?): Boolean = generateSequence(t) { it.cause }.take(6).any { e -> FULL.any { it in e.message.orEmpty() } }

    /** The same for a message that has lost what threw it. */
    fun words(message: String?, otherwise: String = "That didn't work. Try again."): String {
        sentence(message)?.let { return it }
        val m = message.orEmpty()
        fun has(vararg parts: String) = parts.any { m.contains(it, ignoreCase = true) }
        return when {
            has("Unable to resolve host", "No address associated", "Network is unreachable") -> "It couldn't be reached. Check the connection and the address."
            has("Failed to connect", "Connection refused") -> "Nothing answered at that address. Check that it is right and switched on."
            has("CLEARTEXT") -> "That address isn't a safe one. It has to start with https."
            FULL.any { it in m } -> "This phone is full. Make some room and try again."
            has("out of memory", "ENOMEM") -> NO_MEMORY
            has("timeout", "timed out") -> TOO_LONG
            has("unexpected end of stream", "connection abort", "Connection reset", "stream was reset", "Broken pipe", "Socket closed") -> CUT
            else -> otherwise
        }
    }

    /** Words somebody wrote to be read end like a sentence. A class name, a piece of code or what a library throws doesn't. */
    private fun sentence(message: String?): String? = message?.trim()?.takeIf {
        it.isNotEmpty() && it.last() in ".!?\u201d" && it.count { c -> c == ' ' } >= 2 && NOT_WORDS.none { n -> n in it }
    }

    private fun ended(s: String) = if (s.last() in ".!?") s else "$s."

    private val NOT_WORDS = listOf("Exception", "CLEARTEXT", "{", "</", "null object", "()")

    private val FULL = listOf("ENOSPC", "No space left", "disk is full", "SQLITE_FULL")

    private const val NO_MEMORY = "This phone ran out of memory for that. Close other apps, or use a smaller model."
    private const val TOO_LONG = "No answer came in time. Check the connection and try again."
    private const val CUT = "The connection was lost part of the way. Try again."
}

/** Does [work] on the network, and gives what goes wrong with it a sentence a person can read. */
internal inline fun <T> reaching(work: () -> T): T = try {
    work()
} catch (e: IOException) {
    throw IOException(Trouble.of(e, "The connection was lost part of the way. Try again."), e)
}

/** Does [work] at a service that is paid for each time. Once the question may have got there, asking again may cost twice, so that is said. */
internal inline fun <T> paidFor(name: String, work: () -> T): T = try {
    work()
} catch (e: IOException) {
    if (generateSequence<Throwable>(e) { it.cause }.any { it is java.net.UnknownHostException || it is java.net.ConnectException || it is java.net.NoRouteToHostException }) throw e
    error("The connection dropped before $name answered. It may still have charged you, so look there before you try again.")
}
