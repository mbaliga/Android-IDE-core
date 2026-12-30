// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.search.query

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The MATCH strings themselves. Each was run against SQLite's FTS5 when it was written down here, because a string it
 * can't read stops the search with an error. `SearchQueryTest` runs the same searches against a real index.
 */
class QueryCompilerTest {
    private fun match(typed: String) = QueryCompiler.compileFts(QueryParser.parse(typed).root, prefixBareTerms = true)

    @Test fun `what is searched for, as FTS5 is asked for it`() {
        val expected = linkedMapOf(
            // Words are stemmed as the index stems them, so "bus" is looked for as "bu".
            "trains" to "\"train\"*",
            "trains bus" to "\"train\"* AND \"bu\"*",
            "trains AND bus" to "\"train\"* AND \"bu\"*",
            "bus or taxi" to "(\"bu\"* OR \"taxi\"*)",
            "trains (bus or taxi)" to "\"train\"* AND (\"bu\"* OR \"taxi\"*)",
            "(bus or taxi) trains" to "(\"bu\"* OR \"taxi\"*) AND \"train\"*",
            "(bus or taxi) (red or blue)" to "(\"bu\"* OR \"taxi\"*) AND (\"red\"* OR \"blue\"*)",
            "(red bus) or taxi" to "((\"red\"* AND \"bu\"*) OR \"taxi\"*)",
            "\"red bus\" taxi" to "\"red bu\" AND \"taxi\"*",
            "\"red bus\" (taxi or tram)" to "\"red bu\" AND (\"taxi\"* OR \"tram\"*)",
            "trai* bus" to "\"trai\"* AND \"bu\"*",
            "trains -bus" to "\"train\"* NOT (\"bu\"*)",
            "red trains -bus" to "(\"red\"* AND \"train\"*) NOT (\"bu\"*)",
            "trains (bus or taxi) -tram" to "(\"train\"* AND (\"bu\"* OR \"taxi\"*)) NOT (\"tram\"*)",
            "trains -(bus or taxi)" to "\"train\"* NOT ((\"bu\"* OR \"taxi\"*))",
            "is:starred trains (bus or taxi)" to "\"train\"* AND (\"bu\"* OR \"taxi\"*)",
            "bus & taxi" to "\"bu\"* AND \"taxi\"*",
            "& (bus or taxi)" to "(\"bu\"* OR \"taxi\"*)",
            "&" to "\"&\"*",
        )
        for ((typed, compiled) in expected) assertEquals(typed, compiled, match(typed))
        for (typed in listOf("", "is:starred", "-bus")) assertEquals(typed, null, match(typed))
    }

    @Test fun `a bracket never stands beside a word with only a space between`() {
        val parts = listOf("red", "\"red bus\"", "bus*", "?tram", "(bus or taxi)", "(red (bus or taxi))", "-taxi", "-(bus or taxi)", "is:starred", "/a.*b/", "&")
        for (a in parts) for (b in parts) for (c in parts) {
            val out = match("$a $b $c") ?: continue
            // Phrases may hold anything, so they are looked past.
            val bare = out.replace(Regex("\"[^\"]*\""), "w")
            assertFalse("$a $b $c gave $out", Regex("[w*)] [(w]").containsMatchIn(bare))
            assertTrue(out, bare.count { it == '(' } == bare.count { it == ')' })
        }
    }
}
