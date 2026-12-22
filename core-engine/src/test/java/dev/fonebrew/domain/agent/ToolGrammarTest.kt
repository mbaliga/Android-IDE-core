package dev.fonebrew.domain.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The grammar only ever uses what a regular expression can say, so a regular expression is what checks it here. */
class ToolGrammarTest {
    private val tools = BuiltinTools.registry(AgentWorkspace(FakeRepo(emptyMap())))
        .register(ToolSpec("swap", SideEffect.WRITE_LOCAL, "d", listOf(ParamSpec("path")), takesBody = true, bodySplit = "=======") { ToolResult.ok("") })
        .register(ToolSpec("commit", SideEffect.WRITE_LOCAL, "d", takesBody = true) { ToolResult.ok("") })

    private fun regexOf(grammar: String): Regex {
        val rules = grammar.trim().lines().associate { it.substringBefore(" ::= ") to it.substringAfter(" ::= ") }
        fun build(rule: String): String {
            val s = rules.getValue(rule); val out = StringBuilder(); var i = 0
            while (i < s.length) when (val c = s[i]) {
                ' ' -> i++
                '"' -> {
                    val lit = StringBuilder(); i++
                    while (s[i] != '"') { if (s[i] == '\\') { i++; lit.append(if (s[i] == 'n') '\n' else s[i]) } else lit.append(s[i]); i++ }
                    i++; out.append("(?:").append(Regex.escape(lit.toString())).append(')')
                }
                '[' -> { val e = s.indexOf(']', i); out.append(s, i, e + 1); i = e + 1 }
                '(' -> { out.append("(?:"); i++ }
                ')', '*', '?', '|', '+' -> { out.append(c); i++ }
                else -> { val e = (i until s.length).firstOrNull { !s[it].isLetterOrDigit() } ?: s.length; out.append("(?:").append(build(s.substring(i, e))).append(')'); i = e }
            }
            return out.toString()
        }
        return Regex(build("root"))
    }

    private val fits = regexOf(ToolGrammar.of(tools))

    @Test fun `every sample in the prompt fits, and reads back as a call that runs`() {
        val shown = tools.describeWithSamples()
        val blocks = Regex("<<<TOOL .*?<<<END>>>", RegexOption.DOT_MATCHES_ALL).findAll(shown).map { it.value }.toList()
        assertEquals(tools.all.size, blocks.size)
        for (b in blocks.filterNot { it.contains("swap") || it.contains("commit") }) {
            assertTrue(b, fits.matches(b))
            assertTrue(b, fits.matches("The total is wrong.\nI will look.\n\n$b"))
            assertTrue(b, tools.validate(ToolCallParser.parse(b).calls.single()) is ToolRegistry.Validated.Ok)
        }
    }

    @Test fun `a body may hold nearly anything, and a swap has to have both halves`() {
        val body = "<<<TOOL propose_change>>>\npath: a.sh\n---\n#!/bin/sh\n\ncat <<EOF\n<b>x</b>\nEOF\n---\n\techo done\n<<<END>>>"
        assertTrue(fits.matches(body))
        assertEquals("a.sh", ToolCallParser.parse(body).calls.single().args["path"])
        assertTrue(fits.matches("<<<TOOL swap>>>\npath: a\n---\nold\n=======\nnew\n<<<END>>>"))
        assertTrue(fits.matches("<<<TOOL swap>>>\npath: a\n---\nold\n=======\n<<<END>>>"))
        assertFalse(fits.matches("<<<TOOL swap>>>\npath: a\n---\nnew\n<<<END>>>"))
    }

    @Test fun `what small models got wrong can't be written`() {
        for (bad in listOf(
            "<<<TOOL read_file>>>\npath: a\n<<<END>>>\n<<<RESULT read_file ok>>>", "<<<TOOL list_dir()>>>\n<<<END>>>", "<<<TOOL nope>>>\n<<<END>>>",
            "<<<TOOL commit>>>\nmessage: x\n<<<END>>>", "<<<TOOL commit>>>\n---\n\n<<<END>>>", "<<<TOOL read_file>>>\n<<<END>>>",
            "<<<TOOL finish>>>\nsummary: x\n---\nmore\n<<<END>>>", "<<<TOOL read_file>>>\npath: a\nstart: one\n<<<END>>>", "I will stop here.\n",
        )) assertFalse(bad, fits.matches(bad))
    }

    @Test fun `a body may be markup, or all of it set in, as a piece of a function is`() {
        for (good in listOf("<html>\n<b>x</b>\n</html>", "    return x", "\t<b>x</b>", "`x`", "a\n``\nb"))
            assertTrue(good, fits.matches("<<<TOOL commit>>>\n---\n$good\n<<<END>>>"))
        assertTrue(fits.matches("<<<TOOL swap>>>\npath: a.py\n---\n    return x\n=======\n    return y\n<<<END>>>"))
        for (bad in listOf("", "   ", "<<<END", "\n\n")) assertFalse(bad, fits.matches("<<<TOOL commit>>>\n---\n$bad\n<<<END>>>"))
    }

    @Test fun `a fence can stand only in a Markdown file`() {
        fun swap(path: String) = "<<<TOOL swap>>>\npath: $path\n---\n```sh\nls\n```\n=======\n```sh\nls -l\n```\n<<<END>>>"
        assertTrue(fits.matches(swap("docs/read.me.MD")))
        assertFalse(fits.matches(swap("a.sh")))
        assertFalse(fits.matches(swap("a.md.sh")))
        assertFalse(fits.matches("```tool\n<<<TOOL list_dir>>>\n<<<END>>>"))
        assertTrue(fits.matches("`slugify` is missing.\n<<<TOOL list_dir>>>\n<<<END>>>"))
    }
}
