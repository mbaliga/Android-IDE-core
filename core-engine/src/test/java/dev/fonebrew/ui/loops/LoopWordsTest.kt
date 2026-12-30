// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import dev.fonebrew.contracts.loops.SideEffectClass
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.ConditionSyntax
import dev.fonebrew.domain.loop.HttpRequestTool
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopCapabilityAuthority
import dev.fonebrew.domain.loop.LoopProvenance
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.ToolSideEffect
import dev.fonebrew.domain.loop.ToolWords
import dev.fonebrew.domain.loop.authoring.ConditionDraft
import dev.fonebrew.domain.loop.authoring.ConditionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopWordsTest {
    /** Nothing a person reads names a tool's id, a file, a class or uses a dash as punctuation. */
    private fun plain(s: String) {
        assertTrue(s, s.isNotBlank())
        listOf("http_request", "search_workspace", "run_command", "node", "edge", "gateway", "param", " \u2014 ", " - ", "null", "(v1)", "envelope").forEach { assertFalse("$it in: $s", s.contains(it, ignoreCase = true)) }
    }

    @Test fun `every way a run can end is said in plain words`() {
        val reasons = listOf(
            "reached end", "cancelled", "hit step cap (24)", "budget:tokens", "budget:steps", "budget:wall", "budget:spend",
            "cost unknown - cannot enforce the money budget", "no outgoing edge", "unsupported in this version: node \"a\" uses tool \"b\"",
            "egress not confirmed: host a.example", "missing params: topic", "off course: it repeats itself", "you said no to: Fetch", "kept on this phone: Fetch",
        )
        reasons.forEach { plain(LoopWords.ended(it)) }
        assertEquals("✓ Reached the end", LoopWords.ended("reached end"))
        assertEquals("You said no to Fetch", LoopWords.ended("you said no to: Fetch"))
        assertEquals("Not run. It still needs topic", LoopWords.ended("missing params: topic"))
        assertEquals("Only an end is ticked", 1, reasons.count { LoopWords.ended(it).startsWith("✓") })
    }

    @Test fun `every kind of change has words of its own`() {
        SideEffectClass.entries.forEach { k -> plain(LoopWords.mayChange(k.name)); assertFalse(k.name in LoopWords.mayChange(k.name)) }
        assertEquals("Not said", LoopWords.mayChange(null))
        assertEquals(LoopWords.MAY_CHANGE.size, LoopWords.MAY_CHANGE.map { it.second }.toSet().size)
    }

    @Test fun `limits name all of them, spending too`() {
        val money: (Long) -> String = { "$" + it / 100 }
        assertEquals("At most 1 step, 5 minutes, 5,000 tokens and $2 in the last run", LoopWords.limits(LoopBudget(5_000, 1, 300_000, 200), money))
        assertEquals("At most 30 seconds in the last run", LoopWords.limits(LoopBudget(maxWallMs = 30_000), money))
        assertEquals("The last run had none", LoopWords.limits(LoopBudget(), money))
    }

    @Test fun `every test on an answer finishes the word when`() {
        for (k in ConditionKind.entries) {
            val c = ConditionDraft(k, text = if (k.takesNumber) "5" else "yes").build()!!
            plain(LoopWords.test(c))
            assertEquals("when ${LoopWords.test(c)}", LoopWords.way("whatever", ConditionSyntax.format(c)))
        }
    }

    @Test fun `a way out says when it is taken, as the runner takes it`() {
        assertEquals("when the answer is approved", LoopWords.way("Approve", null))
        assertEquals("when the answer isn't approved", LoopWords.way("refine", null))
        assertEquals("when nothing else fits", LoopWords.way("else", null))
        assertEquals("when nothing else fits", LoopWords.way(null, ""))
        assertEquals("until it has gone round 3 times", LoopWords.way("another round", "round < 3"))
        assertEquals("when it has gone round as often as “layers” says", LoopWords.way("final", "layer == layers"))
        assertTrue(LoopWords.way("approve", "score > 0.8").contains("can't be checked"))
    }

    @Test fun `what a tool finds wrong is said without its own names`() {
        val bad = listOf(
            "search_workspace" to mapOf(), "search_workspace" to mapOf("query" to "x".repeat(300)), "search_workspace" to mapOf("query" to "x", "limit" to "40"),
            "http_request" to mapOf(), "http_request" to mapOf("url" to "http://a.example"), "http_request" to mapOf("url" to "https://a b"),
            "http_request" to mapOf("url" to "https://me:pw@a.example"), "http_request" to mapOf("url" to "https://a.example?token=1"), "http_request" to mapOf("url" to "https://"),
            "http_request" to mapOf("url" to "https://a.example", "body" to "x"), "http_request" to mapOf("url" to "https://a.example", "method" to "POST", "body" to "x", "contentType" to "y/z"),
            "http_request" to mapOf("url" to "https://a.example/" + "a".repeat(3_000)),
            "run_command" to mapOf(), "run_command" to mapOf("command" to "x".repeat(5_000)), "run_command" to mapOf("command" to "ls", "target" to "moon"),
        )
        for ((id, args) in bad) {
            val m = LoopTools.describeOnly.find(id)!!.validate(args)
            assertTrue("$id $args should be refused", m != null)
            val words = ToolWords.problem(m!!)
            plain(words)
            assertFalse(words, "url" in words)
        }
        assertEquals("Give it an address.", ToolWords.problem(LoopTools.describeOnly.find(HttpRequestTool.ID)!!.validate(emptyMap())!!))
    }

    @Test fun `every tool, and every blank it asks for, has a name a person would use`() {
        ToolSideEffect.entries.forEach { e -> LoopWords.reach(e).let { plain(it.first); plain(it.second); assertTrue(it.first.startsWith(e.glyph)) } }
        LoopTools.describeOnly.all.forEach { t ->
            plain(t.label)
            t.args.filter { it.name !in setOf("method", "contentType", "target") }.forEach { a -> assertTrue(LoopWords.blank(a.name).first.first().isUpperCase()) }
        }
    }

    @Test fun `everything a file can ask for has plain words, and a request nobody knows says so`() {
        LoopCapabilityAuthority.AUTHORITY_RUNG_BY_ID.forEach { (id, rung) ->
            plain(LoopWords.asks(id)); assertFalse(id, "fb." in LoopWords.asks(id))
            plain(LoopWords.atWorst(LoopCapabilityAuthority.bucketFor(rung)))
        }
        assertTrue("fb.new.thing" in LoopWords.asks("fb.new.thing"))
        assertEquals("It can delete or overwrite things.", LoopWords.atWorst("whatever comes next"))
    }

    @Test fun `why a file was refused never shows the check's own name`() {
        listOf(
            "Package document is 9 bytes, exceeding the local safety limit of 5 bytes.", "Not a valid Fonebrew loop package document: it is nested too deeply.",
            "Package manifest is malformed: x", "Package inventory failed adversarial safety checks.", "Package content failed the local safety scan (secret-like).", null,
        ).forEach { m -> plain(LoopWords.refused(m)); assertFalse("package" in LoopWords.refused(m).lowercase()) }
        assertEquals("Its signature can't be read.", LoopWords.refused("Its signature can't be read."))
        listOf("LOOP-PKG-001", "LOOP-PKG-002", "LOOP-PKG-003", "LOOP-PKG-006", "LOOP-PKG-008").forEach { plain(LoopWords.finding(it, "x")) }
        assertEquals("Too long.", LoopWords.finding("OTHER", "Too long (FB-RAT-PKG-010)."))
    }

    @Test fun `where a loop came from, and what its signature is worth now`() {
        val start = mapOf("importedLoopId" to "weekly", "importedSemanticVersion" to "1.2.0", "importedOn" to "2026-12-01T10:00:00Z")
        assertEquals("From a file, weekly, version 1.2.0, not signed, opened 2026-12-01.", LoopWords.fromFile(start, LoopProvenance.Signed.No) { it })
        assertEquals("From a file, weekly, signed by Ana.", LoopWords.fromFile(mapOf("importedLoopId" to "weekly"), LoopProvenance.Signed.By("k")) { "Ana" })
        assertEquals("Made from Site plan by Qwen on 2026-12-01. Read the steps before you run it.", LoopWords.madeFrom(mapOf("source" to "Site plan", "distilledBy" to "Qwen", "distilledOn" to "2026-12-01")))
        assertEquals(null, LoopWords.madeFrom(emptyMap()))
    }

    @Test fun `what is around a step, and what deleting it takes along`() {
        val edges = listOf(LoopEdge("a", "b"), LoopEdge("b", "c", "approve"), LoopEdge("b", "a", "shorter", "length<10"))
        assertEquals(listOf("After A", "Then C, when the answer is approved", "Then A, when the answer is shorter than 10 characters"), LoopWords.ways("b", edges, emptyMap(), { null }) { it.uppercase() }.map { it.words })
        assertEquals(listOf("Its 2 connections go with it.", "Nothing would lead to C any more.", "Undo brings it all back."), LoopWords.deleting(2, listOf("C")))
        assertEquals(listOf("Undo brings it all back."), LoopWords.deleting(0, emptyList()))
        assertEquals("Not approved", LoopWords.wayName("refine"))
        assertEquals("Otherwise", LoopWords.wayName(null))
    }

    @Test fun `names are joined the way they are said`() {
        assertEquals("", ToolWords.list(emptyList()))
        assertEquals("a", ToolWords.list(listOf("a")))
        assertEquals("a, b and c", ToolWords.list(listOf("a", "b", "c")))
    }

    @Test fun `only what a run counts by is worded as a count`() {
        fun words(vararg out: LoopEdge, given: Map<String, String> = emptyMap(), kind: BpmnNodeKind = BpmnNodeKind.EXCLUSIVE_GATEWAY) =
            LoopWords.ways("g", out.toList(), given, { if (it == "g") kind else BpmnNodeKind.TASK }) { it.uppercase() }
        // As older versions of the loops that come with the app were drawn.
        val old = words(LoopEdge("g", "end", "yes", "evaluation == success"), LoopEdge("g", "fix", "no", "evaluation == fail"))
        assertEquals(
            listOf("Then END, when the answer is approved. Its own test, “evaluation == success”, can't be checked", "Then FIX, when the answer isn't approved. Its own test, “evaluation == fail”, can't be checked"), old.map { it.words },
        )
        val layers = words(LoopEdge("g", "p", "another layer", "layer < layers"), LoopEdge("g", "end", "final", "layer == layers"))
        assertEquals(listOf("Then P, until it has gone round as often as “layers” says", "Then END, when it has gone round as often as “layers” says"), layers.map { it.words })
        val odd = arrayOf(LoopEdge("g", "p", null, "round < 3"), LoopEdge("g", "end", null, "round == most"))
        assertTrue("can't be checked" in words(*odd)[1].words); assertEquals("Then END, when it has gone round as often as “most” says", words(*odd, given = mapOf("most" to "4"))[1].words)
    }

    @Test fun `each way around a step says when, except out of a fork, and can be changed where something decides`() {
        val kinds = mapOf("f" to BpmnNodeKind.PARALLEL_GATEWAY, "g" to BpmnNodeKind.EXCLUSIVE_GATEWAY)
        fun ways(id: String, vararg e: LoopEdge) = LoopWords.ways(id, e.toList(), emptyMap(), kinds::get) { it.uppercase() }
        assertEquals(listOf("After A" to false, "Then B" to false, "Then C" to false), ways("f", LoopEdge("a", "f"), LoopEdge("f", "b"), LoopEdge("f", "c", "else")).map { it.words to it.canChange })
        assertEquals(listOf("After G, when the answer is approved" to true, "Then C" to false), ways("b", LoopEdge("g", "b", "approve"), LoopEdge("b", "c")).map { it.words to it.canChange })
        assertEquals("a plain step with two ways", listOf(true, true), ways("a", LoopEdge("a", "b"), LoopEdge("a", "c")).map { it.canChange })
        assertEquals("one back to itself is listed once", 1, ways("a", LoopEdge("a", "a", "refine")).size)
        plain(LoopWords.neverTaken("Write", "Check", listOf("Send")))
        assertEquals("Write leads to Check and Send, but a run only ever goes to Check. Open Write to remove a way, or to say when each of the two is taken.", LoopWords.neverTaken("Write", "Check", listOf("Send")))
    }
}
