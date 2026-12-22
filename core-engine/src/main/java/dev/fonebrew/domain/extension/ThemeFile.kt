// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.extension

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/**
 * A theme file from outside (docs/format/theme.md). It is data and never code, and it is looked at as
 * something a stranger wrote: its size and depth before it is parsed, its words before they are shown,
 * and its colours before they are used.
 */
object ThemeFile {
    const val SUFFIX = ".theme.json"
    const val MOST_BYTES = 64 * 1024
    private const val MOST_DEPTH = 8
    /** Names that belong to the themes the app ships with. */
    const val OWN = "dev.fonebrew."

    sealed interface Outcome {
        data class Good(val pack: ThemePack, val text: String) : Outcome
        /** Plain reasons, one a line. */
        data class Refused(val reasons: List<String>) : Outcome
    }

    fun open(bytes: ByteArray): Outcome {
        if (bytes.size > MOST_BYTES) return refused("The file is too large for a theme.")
        val text = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (e: CharacterCodingException) {
            return refused("This isn't a theme file.")
        }
        if (!text.trimStart().startsWith("{")) return refused("This isn't a theme file.")
        if (depth(text) > MOST_DEPTH) return refused("This isn't a theme file.")
        val pack = when (val r = ThemePack.parse(text)) {
            is ThemePack.Result.Failure -> return Outcome.Refused(r.errors.map(::plain))
            is ThemePack.Result.Success -> r.pack
        }
        val m = pack.manifest
        val reasons = mutableListOf<String>()
        if (m.id.startsWith(OWN)) reasons += "Its id starts with $OWN, which is kept for the themes that come with Fonebrew."
        if (m.id.length > 120) reasons += "Its id is too long."
        if (m.author.length > 80 || m.license.length > 60 || m.version.length > 40 || m.description.length > 400) reasons += "Its name, author, licence or description is too long."
        if (listOf(m.name, m.author, m.license, m.description).any(::hides)) reasons += "Its words hold characters that don't show or that turn text around."
        reasons += ThemeCheck.problems(pack)
        return if (reasons.isEmpty()) Outcome.Good(pack, text) else Outcome.Refused(reasons)
    }

    /** The look that is on now, as a file anyone can add. */
    fun write(name: String, author: String, mode: String, accent: String, texture: Float, gradient: String, colors: ThemeColors?): String {
        val theme = JSONObject().put("mode", mode).put("accent", accent.uppercase()).put("texture", Math.round(texture * 100) / 100.0)
        if (gradient.isNotBlank()) theme.put("gradient", gradient.uppercase())
        if (colors != null) theme.put("colors", JSONObject().also { o -> colors.all().forEach { (k, v) -> o.put(k, v.uppercase()) } })
        return JSONObject().put("format", ExtensionManifest.FORMAT).put("formatVersion", ExtensionManifest.FORMAT_VERSION)
            .put("id", "theme.mine." + slug(name)).put("name", name.trim().take(60)).put("version", "1.0.0").put("kind", ExtensionKind.THEME.wire)
            .put("author", author.trim().take(80).ifEmpty { "Not stated" }).put("license", "NOASSERTION").put("description", "")
            .put("capabilities", JSONArray().put(ExtensionCapability.APPEARANCE_WRITE.wire)).put("theme", theme).toString(2) + "\n"
    }

    fun slug(name: String): String {
        val s = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trim('-')
        return if (s.isEmpty()) "theme" else if (s[0].isLetter()) s else "t-$s"
    }

    private fun refused(why: String) = Outcome.Refused(listOf(why))

    /** The reader's own words name the field, which whoever made the theme needs; this makes them a sentence. */
    private fun plain(error: String): String = when {
        error.startsWith("not valid JSON") -> "The file is damaged or isn't a theme."
        else -> "In the file, " + error.trimEnd('.') + "."
    }

    /** How deep the brackets go, without parsing, so a file made to exhaust the parser never reaches it. */
    private fun depth(text: String): Int {
        var now = 0
        var most = 0
        var quoted = false
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '\\' -> if (quoted) i++
                '"' -> quoted = !quoted
                '{', '[' -> if (!quoted) most = maxOf(most, ++now)
                '}', ']' -> if (!quoted) now--
            }
            i++
        }
        return most
    }

    private fun hides(s: String): Boolean = s.any { it.isISOControl() || it.category == CharCategory.FORMAT || it.category == CharCategory.LINE_SEPARATOR || it.category == CharCategory.PARAGRAPH_SEPARATOR }
}
