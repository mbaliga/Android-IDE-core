// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.extension

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The grounds and words a theme may set, as #RRGGBB. All seven or none, so what is checked is what is shown. */
data class ThemeColors(
    val background: String, val surface: String, val field: String,
    val outline: String, val line: String, val text: String, val quiet: String,
) {
    fun all(): List<Pair<String, String>> = NAMES.zip(listOf(background, surface, field, outline, line, text, quiet))

    /** One line for the settings store. */
    fun encode(): String = all().joinToString(",") { it.second.uppercase() }

    companion object {
        val NAMES = listOf("background", "surface", "field", "outline", "line", "text", "quiet")

        fun of(v: List<String>): ThemeColors? = if (v.size == 7) ThemeColors(v[0], v[1], v[2], v[3], v[4], v[5], v[6]) else null

        fun decode(line: String): ThemeColors? = line.split(",").takeIf { v -> v.size == 7 && v.all(ThemePack.HEX::matches) }?.let(::of)
    }
}

/**
 * Whether a look can be read, by the WCAG 2 AA ratios: 4.5 to 1 for words, 3 to 1 for the edges of
 * controls. A theme can't set the colours that say something (this phone, the cloud, a warning, an
 * error), so those are checked against its grounds instead. They always come with a shape or a word as
 * well, so no look can make a state depend on its hue.
 */
object ThemeCheck {
    private const val WORDS = 4.5
    private const val EDGES = 3.0
    /** How strongly the accent and second colour tint the page (Theme.kt). */
    private const val TINT = 0.16

    /** The app's own grounds and words. ThemeColorsTest holds these to the design system's. */
    val DARK = ThemeColors("#0E0F12", "#16181D", "#20242B", "#262A31", "#2D2E31", "#ECEDEF", "#9CA3AF")
    val LIGHT = ThemeColors("#F9F9F9", "#FFFFFF", "#EEF0F4", "#D5D7DB", "#E0E1E2", "#1A1C1F", "#5A5E66")

    /** What the app says with colour in each mode, in words the person would use. */
    val SAYS = mapOf(
        "DARK" to listOf("“on this phone”" to "#CCEC75", "“in the cloud”" to "#3ED4FF", "a warning" to "#E0941A", "a mistake" to "#F0786E", "“done”" to "#5BBF7A"),
        "LIGHT" to listOf("“on this phone”" to "#35600F", "“in the cloud”" to "#00786A", "a warning" to "#7D5200", "a mistake" to "#B3261E", "“done”" to "#17652F"),
    )
    val CONTROL_EDGE = mapOf("DARK" to "#6F737B", "LIGHT" to "#80848C")

    /** Why this look can't be read, in plain words. Empty when it can. */
    fun problems(pack: ThemePack): List<String> =
        (if (pack.mode == "SYSTEM") listOf("DARK", "LIGHT") else listOf(pack.mode)).flatMap { mode -> inMode(mode, pack) }.distinct()

    private fun inMode(mode: String, pack: ThemePack): List<String> {
        val c = pack.colors ?: if (mode == "DARK") DARK else LIGHT
        val out = mutableListOf<String>()
        fun need(what: String, ink: String, where: String, ground: String, least: Double) {
            val r = ratio(ink, ground)
            // Cut, not rounded, so 4.49 never reads as the 4.5 it misses.
            if (r < least) out += "$what is too faint on $where: ${(r * 10).toInt() / 10.0} to 1, and it needs ${if (least == WORDS) "4.5" else "3"}."
        }
        val grounds = listOf("the background" to c.background, "a raised surface" to c.surface, "a field" to c.field)
        val tinted = if (pack.gradient == null) emptyList() else listOf(
            "the background where it takes the accent" to mix(c.background, pack.accent), "the background where it takes the second color" to mix(c.background, pack.gradient),
        )
        for ((where, ground) in grounds + tinted) {
            need("Text", c.text, where, ground, WORDS)
            need("Quiet text", c.quiet, where, ground, WORDS)
        }
        if (pack.colors != null) for ((where, ground) in grounds) {
            for ((what, ink) in SAYS.getValue(mode)) need("The color for $what", ink, where, ground, WORDS)
            need("The edge of a control", CONTROL_EDGE.getValue(mode), where, ground, EDGES)
            if (ground != c.field) need("The accent", pack.accent, where, ground, EDGES)
        }
        for ((where, ground) in tinted) for ((what, ink) in SAYS.getValue(mode)) need("The color for $what", ink, where, ground, EDGES)
        return out
    }

    fun ratio(a: String, b: String): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    private fun rgb(hex: String) = listOf(1, 3, 5).map { hex.substring(it, it + 2).toInt(16) }

    private fun luminance(hex: String): Double {
        val (r, g, b) = rgb(hex).map { val v = it / 255.0; if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    internal fun mix(ground: String, tint: String): String =
        "#" + rgb(ground).zip(rgb(tint)).joinToString("") { (g, t) -> (g * (1 - TINT) + t * TINT).roundToInt().toString(16).padStart(2, '0') }.uppercase()
}
