// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    private fun kinds(s: String) = Words.blocks(s).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("k") } }

    @Test fun `an answer becomes the blocks a person sees`() {
        assertEquals(listOf("head", "p", "item", "item", "code", "table", "quote", "rule"), kinds("# Plan\nFirst this.\n\n1. One\n- [x] Two\n```py\nx = 1\n# not a heading\n```\n| a | b |\n|---|---|\n| 1 | 2 |\n\n> said\n\n---"))
    }

    @Test fun `a code block still being written is code already`() = assertEquals(listOf("p", "code"), kinds("Here:\n```\nx = 1"))

    @Test fun `marks and numbers of a list stay what they were`() {
        val a = Words.blocks("3. third\n   carried on\n  - below\n- [ ] open")
        assertEquals(listOf("3.", "•", "○"), (0 until a.length()).map { a.getJSONObject(it).getString("mark") })
        assertEquals("third<br>carried on", a.getJSONObject(0).getString("h"))
        assertEquals(1, a.getJSONObject(1).getInt("deep"))
    }

    @Test fun `nothing a model writes brings its own tags`() {
        for (evil in listOf("<img src=x>", "**<script>**", "[a](https://e.org/\"><img>)", "`<b>`", "[<img src=x>](https://e.org)", "https://e.org/<img>")) {
            val h = Words.rich(evil)
            assertFalse("$evil gave $h", Regex("<(?!/?(b|i|s|a|font|br)\\b)").containsMatchIn(h))
            assertFalse("$evil gave $h", "<img" in h || "<script" in h)
        }
    }

    @Test fun `only web addresses become links`() {
        assertTrue("<a href=\"https://e.org/a_b_c\">" in Words.rich("[here](https://e.org/a_b_c)"))
        assertFalse("<a" in Words.rich("[here](javascript:alert(1))"))
        assertFalse("<a" in Words.rich("[here](file:///etc/passwd)"))
        assertEquals("<a href=\"https://e.org\">https://e.org</a>.", Words.rich("https://e.org."))
    }

    @Test fun `stars and lines inside words and code are left alone`() {
        assertEquals("snake_case_name and 2 * 3 * 4", Words.rich("snake_case_name and 2 * 3 * 4"))
        assertEquals("<font face=\"monospace\">**a**</font> <b>b</b> <i>c</i>", Words.rich("`**a**` **b** *c*"))
    }
}
