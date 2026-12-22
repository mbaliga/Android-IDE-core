// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android reads regular expressions with another library than the JVM these tests run on, and that one refuses
 * a brace that is neither escaped nor a count. Such a pattern passes every test here and fails on every phone:
 * one of them kept loops from running at all.
 */
class RegexOnAndroidTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "core-engine").isDirectory }
    private val written = Regex("(?:Regex|Pattern\\.compile)\\(\\s*(?:\"\"\"(.*?)\"\"\"|\"((?:\\\\.|[^\"\\\\])*)\")", RegexOption.DOT_MATCHES_ALL)

    /** A brace Android would refuse, going by its rules: outside a set, not escaped, not part of `{2,5}` or `\p{L}`. */
    private fun bareBrace(pattern: String): Boolean {
        var i = 0
        var inSet = false
        while (i < pattern.length) {
            val rest = pattern.substring(i)
            val skip = Regex("^\\\\[pPxN]\\{[^}]*\\}").find(rest) ?: Regex("^\\\\.", RegexOption.DOT_MATCHES_ALL).find(rest) ?: if (inSet) null else Regex("^\\{\\d+(,\\d*)?\\}").find(rest)
            if (skip != null) { i += skip.value.length; continue }
            when (pattern[i]) {
                '[' -> if (!inSet) { inSet = true; if (pattern.getOrNull(i + 1) == '^') i++; if (pattern.getOrNull(i + 1) == ']') i++ }
                ']' -> inSet = false
                '{', '}' -> if (!inSet) return true
            }
            i++
        }
        return false
    }

    @Test fun `no pattern has a brace that Android refuses`() {
        assertTrue(bareBrace("""\$\{([^}]+)}""")); assertTrue(bareBrace("a{b"))
        listOf("""\$\{([^}]+)\}""", """x{2,}[}{]\p{L}{3}""").forEach { assertTrue(it, !bareBrace(it)) }
        val files = listOf("core-engine/src", "app/src/main", "textengine/src/main/java", "hyle-design-system/hyle/src/main").map { File(root, it) }.filter { it.isDirectory }
            .flatMap { d -> d.walkTopDown().filter { it.extension == "kt" && "/test/" !in it.invariantSeparatorsPath } }
        assertTrue(files.size > 600)
        val bad = files.flatMap { f ->
            written.findAll(f.readText()).mapNotNull { m ->
                // What Kotlin puts in for ${...} isn't part of the pattern as written.
                val raw = m.groups[1]?.value ?: m.groupValues[2].replace(Regex("(?<!\\\\)\\$\\{[^}]*\\}"), "x").replace("\\\\", "\u0000").replace("\\$", "$").replace("\\\"", "\"").replace("\u0000", "\\")
                "${f.name}: $raw".takeIf { bareBrace(raw) }
            }
        }
        assertEquals(emptyList<String>(), bad)
    }
}
