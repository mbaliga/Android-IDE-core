// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.model

import java.net.URLDecoder

/** A model a person brings: the address or the file they have in hand, and why it can't be used when it can't. Pure. */
object OwnModel {
    sealed interface Address {
        /** [url] is where the file itself is, [fileName] what it is kept as. */
        data class Found(val url: String, val fileName: String) : Address
        data class No(val why: String) : Address
    }

    /**
     * What was typed, made into the address of a file. Copied addresses come with a query behind the name
     * (`?download=true`), or lead to the page Hugging Face shows about a file, which has `blob` where the file
     * itself has `resolve`.
     */
    fun address(text: String): Address {
        val typed = text.trim()
        if (typed.isEmpty()) return Address.No("Paste the address of a .gguf file.")
        if (typed.any { it.isWhitespace() }) return Address.No("There is a space in that address. Check that it is written right.")
        if (typed.startsWith("http://", ignoreCase = true)) return Address.No("Use an address that starts with https://.")
        val m = SHAPE.matchEntire(typed) ?: return Address.No("That isn't an address. It should look like https://huggingface.co/…/file.gguf.")
        val host = m.groupValues[1].lowercase()
        var path = m.groupValues[2]
        val query = m.groupValues[3]
        val huggingFace = host.substringBefore(':').let { it == "huggingface.co" || it == "www.huggingface.co" || it == "hf.co" }
        if (huggingFace) path = path.replaceFirst(BLOB, "$1/resolve/")
        val name = listOf(path.substringAfterLast('/')) + query.removePrefix("?").split('&').map { it.substringAfter('=').substringAfterLast("filename=") }
        val file = name.map(::decoded).firstOrNull { it.trimEnd('"', ';').endsWith(GGUF, ignoreCase = true) }?.trimEnd('"', ';')
            ?: return Address.No(
                if (huggingFace) "That leads to a page and not to a file. Open Files there, pick a file that ends in .gguf and copy its address."
                else "That doesn't lead to a file that ends in .gguf.",
            )
        val kept = fileName(file)
        split(kept)?.let { return Address.No(it) }
        return Address.Found("https://$host$path$query", kept)
    }

    /** A name a file can have here: no way out of its folder, and .gguf at the end. */
    fun fileName(given: String?): String {
        val last = given.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val stem = last.replace(NOT_IN_NAMES, "_").trim().let { if (it.endsWith(GGUF, ignoreCase = true)) it.dropLast(GGUF.length) else it }
        return stem.trimStart('.').trim().take(120).ifBlank { "model" } + GGUF
    }

    /** [name], or with a number behind it when there is one like it already. */
    fun unused(name: String, taken: Collection<String>): String {
        val has = taken.mapTo(HashSet()) { it.lowercase() }
        if (name.lowercase() !in has) return name
        val stem = name.removeSuffix(GGUF)
        return generateSequence(2) { it + 1 }.map { "$stem $it$GGUF" }.first { it.lowercase() !in has }
    }

    /** Why [name] can't be used on its own, or null. The parts of a split model are only of use together. */
    fun split(name: String): String? = SPLIT.find(name)?.takeIf { it.groupValues[2].toInt() > 1 }?.let {
        "This is part ${it.groupValues[1].toInt()} of ${it.groupValues[2].toInt()} of a model. Fonebrew needs one that comes in a single file."
    }

    /** How much of a file [header] has to see. */
    const val HEADER_BYTES = 16

    /** Why a file that begins with [first] is no model, or null when it can be one. */
    fun header(first: ByteArray): String? {
        if (first.size < HEADER_BYTES || String(first, 0, 4, Charsets.ISO_8859_1) != "GGUF") return "That isn't a model file. Fonebrew uses files of the kind GGUF."
        fun number(at: Int, bytes: Int) = (bytes - 1 downTo 0).fold(0L) { n, i -> (n shl 8) or (first[at + i].toLong() and 0xff) }
        return when {
            number(4, 4) == 1L -> "This model file is of an old kind that can't be used any more. Look for a newer one."
            number(4, 4) !in 2L..3L -> "This model file is of a kind Fonebrew can't use."
            number(8, 8) == 0L -> "There is no model in this file, only what belongs to one."
            else -> null
        }
    }

    /** Why there is no room for [size] more bytes, or null when there is, or when the size isn't known. */
    fun room(size: Long, free: Long): String? =
        if (size <= 0 || size + SPARE <= free) null
        else "It is ${gb(size)}, and this phone has ${gb(free)} free. Make some room and try again."

    private fun gb(bytes: Long) = if (bytes < 1_000_000_000) "%.0f MB".format(bytes / 1e6) else "%.1f GB".format(bytes / 1e9)

    private fun decoded(s: String) = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    private const val GGUF = ".gguf"
    /** Left free, so that a phone filled to the brim doesn't stop working. */
    private const val SPARE = 200_000_000L
    private val SHAPE = Regex("""(?i)(?:https://)?([a-z0-9-]+(?:\.[a-z0-9-]+)+(?::\d{1,5})?)(/[^?#]*)(\?[^#]*)?(?:#.*)?""")
    private val BLOB = Regex("^(/[^/]+/[^/]+)/blob/")
    private val SPLIT = Regex("""-(\d{5})-of-(\d{5})\.gguf$""", RegexOption.IGNORE_CASE)
    private val NOT_IN_NAMES = Regex("""[\\/:*?"<>|\p{Cntrl}]""")
}
