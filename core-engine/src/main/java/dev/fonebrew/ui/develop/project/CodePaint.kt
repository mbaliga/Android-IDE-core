// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop.project

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.hyle.theme.LocalHyleRoles
import com.asystemofcells.hyle.theme.clampForContrast
import dev.fonebrew.domain.editor.lex.Coloured
import dev.fonebrew.domain.editor.lex.Colouring
import dev.fonebrew.domain.editor.lex.Language
import dev.fonebrew.domain.editor.lex.StyleHint
import dev.fonebrew.domain.editor.lex.TokenCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The theme's colors for code, each at least 4.5 to 1 against the page, whatever accent was picked. */
private data class CodeColors(val keyword: Color, val string: Color, val number: Color, val comment: Color, val type: Color, val wrong: Color) {
    fun of(c: TokenCategory): Color = when (c) {
        TokenCategory.KEYWORD -> keyword
        TokenCategory.STRING -> string
        TokenCategory.NUMBER, TokenCategory.ESCAPE -> number
        TokenCategory.COMMENT -> comment
        TokenCategory.INVALID -> wrong
        else -> type
    }
}

/** Colors laid over the text as it is typed. It never changes a character, so every place in it stays the same. */
private class CodePaint(private val coloured: Coloured, private val colors: CodeColors) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val now = coloured.carriedTo(text.text)
        return TransformedText(
            buildAnnotatedString {
                append(text.text)
                now.runs.forEach { r -> addStyle(spanFor(colors.of(r.category), r.style), r.start, r.end) }
            },
            OffsetMapping.Identity,
        )
    }
}

/** Weight, slant and underline carry the meaning on their own; the color only helps. */
private fun spanFor(color: Color, style: StyleHint) = SpanStyle(
    color = color,
    fontWeight = if (style.has(StyleHint.BOLD)) FontWeight.Bold else null,
    fontStyle = if (style.has(StyleHint.ITALIC)) FontStyle.Italic else null,
    textDecoration = if (style.has(StyleHint.UNDERLINE)) TextDecoration.Underline else if (style.has(StyleHint.STRIKE)) TextDecoration.LineThrough else null,
)

/** Paint for [text] and whether the file is one the editor knows but leaves plain because of its length. */
@Composable
internal fun rememberCodePaint(text: String, language: Language): Pair<VisualTransformation, Boolean> {
    val c = LocalHyleColors.current
    val roles = LocalHyleRoles.current
    val colors = remember(c, roles) {
        fun ink(color: Color) = clampForContrast(color, c.ink, 4.5f)
        CodeColors(ink(c.violet), ink(roles.syntaxString), ink(c.cyan), ink(c.textMid), c.textHigh, ink(roles.dangerText))
    }
    var coloured by remember(language) { mutableStateOf<Coloured?>(null) }
    var plain by remember(language) { mutableStateOf(false) }
    LaunchedEffect(text, language) {
        // While someone types, the last paint is carried along; the file is read again when the keys rest.
        if (coloured != null) delay(80)
        coloured = withContext(Dispatchers.Default) { Colouring.of(text, language) }
        plain = coloured == null && Colouring.knows(language)
    }
    return remember(coloured, colors) { coloured?.let { CodePaint(it, colors) } ?: VisualTransformation.None } to plain
}
