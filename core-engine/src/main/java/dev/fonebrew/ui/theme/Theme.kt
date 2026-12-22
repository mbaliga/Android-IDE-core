package dev.fonebrew.ui.theme

import com.asystemofcells.hyle.theme.*
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import dev.fonebrew.domain.extension.ThemeColors

/** Owner-chosen theme mode. SYSTEM follows the OS dark/light setting. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** The dark/light resolution [FonebrewTheme] uses internally, exposed so a call site
 *  that needs the boolean before/alongside composing the themed tree — the splash
 *  screen picks its asset pair from this — doesn't restate the when-branch and risk
 *  drifting from it. */
@Composable
fun ThemeMode.resolveDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** M3 scheme built FROM the resolved [HyleColors], so MaterialTheme.colorScheme.*
 *  usages switch in lock-step with the raw Aeon palette. */
private fun schemeFrom(c: HyleColors, dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = c.violet, onPrimary = c.onViolet, primaryContainer = c.violetDim, onPrimaryContainer = c.textHigh,
        secondary = c.textMid, onSecondary = c.ink, secondaryContainer = c.inset, onSecondaryContainer = c.textHigh,
        tertiary = c.warning, tertiaryContainer = WarningDim, onTertiaryContainer = c.textHigh,
        background = c.ink, onBackground = c.textHigh, surface = c.ink, onSurface = c.textHigh,
        surfaceVariant = c.raised, onSurfaceVariant = c.textMid, surfaceContainerHighest = c.inset,
        outline = c.outline, outlineVariant = c.outline, error = c.error,
    )
} else {
    lightColorScheme(
        primary = c.violet, onPrimary = c.onViolet, primaryContainer = c.violetDim, onPrimaryContainer = c.textHigh,
        secondary = c.textMid, onSecondary = c.raised, secondaryContainer = c.inset, onSecondaryContainer = c.textHigh,
        tertiary = c.warning, tertiaryContainer = WarningDim, onTertiaryContainer = c.textHigh,
        background = c.ink, onBackground = c.textHigh, surface = c.ink, onSurface = c.textHigh,
        surfaceVariant = c.raised, onSurfaceVariant = c.textMid, surfaceContainerHighest = c.inset,
        outline = c.outline, outlineVariant = c.outline, error = c.error,
    )
}

/**
 * Fonebrew theme — Hyle structure, now runtime-switchable. [mode] picks dark/light/
 * system; [accent] re-tints the violet ramp (sovereignty of appearance). The full
 * palette is published via [LocalHyleColors]; the matching M3 scheme is published
 * via MaterialTheme so both styles of colour lookup stay in sync.
 */
@Composable
fun FonebrewTheme(
    mode: ThemeMode = ThemeMode.DARK,
    accent: Color = DefaultAccent,
    texture: Float = 0f,
    gradient: Color? = null,
    /** A theme's own grounds and words; null for the app's. */
    colors: ThemeColors? = null,
    content: @Composable () -> Unit,
) {
    ThemeValues(mode, accent, colors) {
            val aeon = LocalHyleColors.current
            // The root Surface is load-bearing: it sets LocalContentColor. Without
            // it, any Text without an explicit color renders BLACK (Compose's
            // default) — invisible on the dark register.
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = aeon.ink,
                contentColor = aeon.textHigh,
            ) {
                // Ambient layer ONLY (controls keep solid fills, so contrast is never
                // at the gradient's/grain's mercy): a soft accent→2nd-stop gradient
                // blended heavily toward ink, then the capped grain on top.
                val base = Modifier.fillMaxSize()
                val tinted = if (gradient != null) {
                    base.background(
                        Brush.linearGradient(
                            listOf(lerp(aeon.ink, accent, 0.16f), lerp(aeon.ink, gradient, 0.16f)),
                        ),
                    )
                } else {
                    base
                }
                Box(tinted.hyleTexture(texture, aeon.raised)) { content() }
            }
    }
}

/** Everything a look sets, without the full-screen ground, so a theme can also be shown in a corner of another. */
@Composable
fun ThemeValues(mode: ThemeMode, accent: Color, colors: ThemeColors?, content: @Composable () -> Unit) {
    val dark = mode.resolveDark()
    val aeon = withThemeColors(if (dark) darkHyleColors(accent) else lightHyleColors(accent), colors)
    CompositionLocalProvider(LocalHyleColors provides aeon, LocalHyleRoles provides withThemeColors(fonebrewRoles(dark), colors)) {
        MaterialTheme(colorScheme = schemeFrom(aeon, dark), typography = HyleTypography, content = content)
    }
}

/** [colors] over the app's own. The accent is held to 3 to 1 on the ground it will be on. What says something stays. */
internal fun withThemeColors(base: HyleColors, colors: ThemeColors?): HyleColors {
    fun of(hex: String) = parseHexColor(hex)!!
    if (colors == null) return base
    val ground = of(colors.background)
    val tint = clampForContrast(base.violet, ground)
    return base.copy(
        ink = ground, raised = of(colors.surface), inset = of(colors.field), outline = of(colors.outline), hairline = of(colors.line),
        textHigh = of(colors.text), textMid = of(colors.quiet), violet = tint, onViolet = onColorFor(tint),
    )
}

internal fun withThemeColors(roles: HyleRoles, colors: ThemeColors?): HyleRoles =
    if (colors == null) roles else roles.copy(inkMid = parseHexColor(colors.quiet)!!, surface3 = parseHexColor(colors.field)!!)
