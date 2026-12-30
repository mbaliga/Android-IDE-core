// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.TokenPrice
import dev.fonebrew.domain.cost.UsagePricing
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopTrialTest {
    private val graph = BpmnGraph(
        "g",
        nodes = listOf(
            BpmnNode("start", BpmnNodeKind.START_EVENT),
            BpmnNode("get", BpmnNodeKind.SERVICE_TASK, "Fetch", ext = ToolNodes.toExt("http_request", mapOf("url" to "https://example.org/\${page}", "method" to "GET"))),
            BpmnNode("write", BpmnNodeKind.TASK, "Write", ext = mapOf("systemPrompt" to "Write about \${page}", "model" to "big")),
            BpmnNode("ok", BpmnNodeKind.EXCLUSIVE_GATEWAY), BpmnNode("end", BpmnNodeKind.END_EVENT),
        ),
        edges = listOf(
            BpmnEdge("a", "start", "get"), BpmnEdge("b", "get", "write"), BpmnEdge("c", "write", "ok"),
            BpmnEdge("no", "ok", "write", condition = "!approved"), BpmnEdge("yes", "ok", "end", condition = "approved"),
        ),
    )
    private val book = PricingBook().with("cloud:big", UsagePricing.perThousand(100, 200))
    private suspend fun trial(prices: PricingBook = book, g: BpmnGraph = graph, params: Map<String, String> = mapOf("page" to "tea"), cap: Int? = null, model: TrialModel = TrialModel("Big", false, "cloud:big")) =
        LoopTrial.of(g, "Learn \${page}", params, LoopTools.describeOnly, { model }, prices, maxSteps = cap)

    @Test fun `it walks to the end, shows each step's words and calls nothing`() = runTest {
        // describeOnly throws if anything is sent.
        val t = trial()
        assertTrue(t.reachedEnd)
        assertEquals(listOf("Fetch", "Write"), t.steps.map { it.name })
        assertEquals(listOf("example.org"), t.steps[0].tool!!.hosts)
        assertNull(t.steps[0].model)
        assertEquals("Write about tea", t.steps[1].instructions)
        assertTrue(t.steps[1].given.startsWith("Objective:\nLearn tea") && "[what it finds]" in t.steps[1].given)
    }

    @Test fun `the worst case takes every way back up to the limit`() = runTest {
        val w = trial().worst
        assertEquals(24, w.steps); assertEquals(23, w.cloudSteps); assertTrue(w.endsOnlyAtLimit)
        // 23 answers of 1,000 tokens at 200 for each 1,000 are 4,600 before anything that was read.
        assertTrue("${w.costMinor}", w.costMinor!! > 4_600)
        assertEquals(6, trial(cap = 6).worst.steps)
    }

    @Test fun `a loop with no way back costs what its steps cost`() = runTest {
        val t = trial(g = graph.copy(edges = graph.edges.filter { it.id != "no" }))
        assertEquals(2, t.worst.steps); assertFalse(t.worst.endsOnlyAtLimit)
    }

    @Test fun `an unknown price stays unknown and this phone costs nothing`() = runTest {
        assertNull(trial(prices = PricingBook()).worst.costMinor)
        val here = trial(prices = PricingBook(), model = TrialModel("Small", true, "x")).worst
        assertEquals(0L, here.costMinor); assertEquals(0, here.cloudSteps)
    }

    @Test fun `what isn't filled in yet is shown by its name`() = runTest {
        assertEquals("Write about page", trial(params = emptyMap()).steps.last().instructions)
    }

    @Test fun `steps that each cost less than a cent add up`() = runTest {
        // $0.10 and $0.40 for a million: an answer of 1,000 tokens is 0.04 of a cent.
        val cheap = PricingBook().with("cloud:big", UsagePricing(TokenPrice(10_000_000), TokenPrice(40_000_000)))
        assertEquals(1L, trial(prices = cheap, cap = 2).worst.costMinor)
        assertTrue(trial(prices = cheap).worst.costMinor!! >= 2) // 23 answers, and what each was given
    }
}
