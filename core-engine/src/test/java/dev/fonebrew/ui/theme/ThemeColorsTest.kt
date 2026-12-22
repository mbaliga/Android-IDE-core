// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.theme

import com.asystemofcells.hyle.theme.HyleColors
import com.asystemofcells.hyle.theme.contrastRatio
import com.asystemofcells.hyle.theme.darkHyleColors
import com.asystemofcells.hyle.theme.lightHyleColors
import com.asystemofcells.hyle.theme.parseHexColor
import dev.fonebrew.domain.extension.ThemeCheck
import dev.fonebrew.domain.extension.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The check is only worth something if it checks the colours that are really drawn. */
class ThemeColorsTest {
    private fun drawn(c: HyleColors) = listOf(c.ink, c.raised, c.inset, c.outline, c.textHigh, c.textMid)
    private fun checked(c: ThemeColors) = listOf(c.background, c.surface, c.field, c.outline, c.text, c.quiet).map(::parseHexColor)

    @Test fun `the check knows the design system's own grounds and words`() {
        assertEquals(drawn(darkHyleColors()), checked(ThemeCheck.DARK))
        assertEquals(drawn(lightHyleColors()), checked(ThemeCheck.LIGHT))
    }

    @Test fun `and the colors that say something`() {
        for ((mode, dark) in listOf("DARK" to true, "LIGHT" to false)) {
            val r = fonebrewRoles(dark)
            assertEquals(listOf(r.nativeText, r.cloudText, r.warningText, r.dangerText, r.successText), ThemeCheck.SAYS.getValue(mode).map { parseHexColor(it.second) })
            assertEquals(r.controlEdge, parseHexColor(ThemeCheck.CONTROL_EDGE.getValue(mode)))
        }
    }

    @Test fun `a theme's grounds are drawn, its accent stays visible and what says something stays`() {
        val sea = ThemeColors("#06131A", "#0D1E27", "#152A35", "#24404E", "#1B3440", "#EAF6FB", "#9DB8C4")
        val base = darkHyleColors(parseHexColor("#0A3040")!!)
        val c = withThemeColors(base, sea)
        assertEquals(checked(sea), drawn(c))
        assertTrue(contrastRatio(c.violet, c.ink) >= 3f && contrastRatio(c.onViolet, c.violet) >= 4.5f)
        assertEquals(listOf(base.success, base.warning, base.error), listOf(c.success, c.warning, c.error))
        assertEquals(fonebrewRoles(true).cloudText, withThemeColors(fonebrewRoles(true), sea).cloudText)
    }
}
