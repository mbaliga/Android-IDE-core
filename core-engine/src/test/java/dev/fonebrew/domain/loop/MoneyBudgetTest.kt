package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.Till
import dev.fonebrew.domain.cost.TokenPrice
import dev.fonebrew.domain.cost.UsagePricing
import dev.fonebrew.domain.cost.UsageReport
import dev.fonebrew.domain.council.Generator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyBudgetTest {

    private fun seq(n: Int) = BpmnGraph(
        "seq",
        nodes = listOf(BpmnNode("s", BpmnNodeKind.START_EVENT)) +
            (1..n).map { BpmnNode("t$it", BpmnNodeKind.TASK, "T$it") } + BpmnNode("e", BpmnNodeKind.END_EVENT),
        edges = (listOf("s") + (1..n).map { "t$it" } + "e").zipWithNext().mapIndexed { i, (a, b) -> BpmnEdge("e$i", a, b) },
    )

    private val gen: (BpmnNode) -> Generator = { Generator { _, _ -> "out" } }
    private val tokens: suspend (String, String, String) -> StepTokens? = { _, _, _ -> StepTokens(100, 50, estimated = false) }

    private fun runner(costs: List<StepCost>): GraphRunner {
        var i = 0
        return GraphRunner(gen, tokenCounter = tokens, stepCost = StepCostResolver { _, _ -> costs.getOrElse(i++) { StepCost.Free } })
    }

    // ── pricing: the existing path, only with an explicit price ──────────────────

    private val book = PricingBook().with("cloud:m", UsagePricing.perThousand(10, 30))

    @Test fun `on-device costs exactly zero`() {
        assertEquals(StepCost.Free, StepPricing.price(false, UsageReport(5000, 5000), "local", book, Till()))
        assertEquals(StepCost.Free, StepPricing.price(false, null, null, book, Till()))
    }

    @Test fun `cloud is priced from provider usage through UsageReport toAdviceCost`() {
        val usage = UsageReport(2000, 1000)
        val expected = usage.toAdviceCost(UsagePricing.perThousand(10, 30)).moneyMinor   // the ledger's own path
        assertEquals(StepCost.Priced(expected), StepPricing.price(true, usage, "cloud:m", book, Till()))
        assertEquals(50L, expected)
    }

    @Test fun `cloud with no explicit price is unknown - the fallback placeholder is not a quote`() {
        val c = StepPricing.price(true, UsageReport(1000, 1000), "cloud:other", book, Till())
        assertTrue(c is StepCost.Unknown)
        assertTrue((c as StepCost.Unknown).reason.contains("no price"))
    }

    @Test fun `cloud with no or zero usage is unknown`() {
        assertTrue(StepPricing.price(true, null, "cloud:m", book, Till()) is StepCost.Unknown)
        assertTrue(StepPricing.price(true, UsageReport(0, 0), "cloud:m", book, Till()) is StepCost.Unknown)
        assertTrue(StepPricing.price(true, UsageReport(1, 1), null, book, Till()) is StepCost.Unknown)
    }

    // ── enforcement ──────────────────────────────────────────────────────────────

    @Test fun `on-device steps never trip a money cap`() = runTest {
        val r = runner(emptyList()).run(seq(4), "x", budget = LoopBudget(maxSpendMinor = 1))
        assertTrue(r.reachedEnd)
        assertEquals(0L, r.totalSpendMinor)
    }

    @Test fun `the run stops BEFORE the next step once spend reaches the cap`() = runTest {
        val r = runner(listOf(StepCost.Priced(40), StepCost.Priced(40), StepCost.Priced(40)))
            .run(seq(5), "x", budget = LoopBudget(maxSpendMinor = 70))
        assertEquals("budget:spend", r.stoppedBecause)
        assertEquals(2, r.steps.size)          // 40 -> 80: step 3 never starts
        assertEquals(80L, r.totalSpendMinor)
    }

    @Test fun `a single step can overshoot the cap - stated behaviour`() = runTest {
        val r = runner(listOf(StepCost.Priced(500)))
            .run(seq(3), "x", budget = LoopBudget(maxSpendMinor = 100))
        assertEquals(1, r.steps.size)          // the first step ran in full: 500 > 100
        assertEquals("budget:spend", r.stoppedBecause)
        assertEquals(500L, r.totalSpendMinor)
    }

    @Test fun `an unknown cloud price stops the run before the next step - never unenforced`() = runTest {
        val r = runner(listOf(StepCost.Unknown("no price is set for this model")))
            .run(seq(4), "x", budget = LoopBudget(maxSpendMinor = 1000))
        assertEquals("cost unknown - cannot enforce the money budget", r.stoppedBecause)
        assertEquals(1, r.steps.size)
        assertFalse(r.reachedEnd)
    }

    @Test fun `with no resolver wired a money budget cannot be enforced and stops`() = runTest {
        val r = GraphRunner(gen, tokenCounter = tokens).run(seq(3), "x", budget = LoopBudget(maxSpendMinor = 1000))
        assertEquals("cost unknown - cannot enforce the money budget", r.stoppedBecause)
        assertEquals(1, r.steps.size)
    }

    @Test fun `an unknown price does not stop a run that has no money budget`() = runTest {
        val r = runner(listOf(StepCost.Unknown("x"), StepCost.Unknown("x"))).run(seq(2), "x", budget = LoopBudget(maxSteps = 10))
        assertTrue(r.reachedEnd)
        assertEquals(2, r.unpricedSteps)
        assertNull(r.totalSpendMinor)          // nothing priced, nothing free: unknown stays unknown
    }

    @Test fun `a zero cap allows free steps and stops after any spend`() = runTest {
        val free = runner(emptyList()).run(seq(2), "x", budget = LoopBudget(maxSpendMinor = 0))
        assertTrue(free.reachedEnd)
        val spent = runner(listOf(StepCost.Priced(1))).run(seq(3), "x", budget = LoopBudget(maxSpendMinor = 0))
        assertEquals("budget:spend", spent.stoppedBecause)
    }

    @Test fun `known overspend is reported ahead of an unknown price`() = runTest {
        val r = runner(listOf(StepCost.Priced(200), StepCost.Unknown("u"))).run(seq(5), "x", budget = LoopBudget(maxSpendMinor = 100))
        assertEquals("budget:spend", r.stoppedBecause)
    }

    @Test fun `tool steps cost zero and do not disturb the money budget`() = runTest {
        val tool = object : LoopTool {
            override val id = "t"; override val label = "t"; override val sideEffect = ToolSideEffect.READ_LOCAL
            override val args = emptyList<ToolArg>(); override val maxResultChars = 100
            override fun validate(args: Map<String, String>): String? = null
            override fun hosts(args: Map<String, String>) = emptyList<String>()
            override fun summarize(args: Map<String, String>) = ""
            override suspend fun invoke(args: Map<String, String>) = ToolOutcome.Ok("r")
        }
        val g = BpmnGraph(
            "g",
            nodes = listOf(BpmnNode("s", BpmnNodeKind.START_EVENT), BpmnNode("x", BpmnNodeKind.SERVICE_TASK, ext = ToolNodes.toExt("t", emptyMap())), BpmnNode("e", BpmnNodeKind.END_EVENT)),
            edges = listOf(BpmnEdge("1", "s", "x"), BpmnEdge("2", "x", "e")),
        )
        val r = GraphRunner(gen, tools = LoopToolRegistry(listOf(tool)))
            .run(g, "o", budget = LoopBudget(maxSpendMinor = 5), confirmation = RunConfirmation(setOf("t"), emptySet()))
        assertTrue(r.reachedEnd)
        assertEquals(0L, r.totalSpendMinor)
    }

    // ── what the editor and summary say ──────────────────────────────────────────

    @Test fun `the budget editor says plainly what is and is not enforced`() {
        val lines = BudgetEnforcementPresenter.lines(LoopBudget(maxSpendMinor = 100)).joinToString("\n")
        assertTrue(lines.contains("A single step can overshoot"))
        assertTrue(lines.contains("On-device steps cost zero"))
        assertTrue(lines.contains("STOPS rather than run unenforced"))
        assertTrue(BudgetEnforcementPresenter.lines(null).joinToString("\n").contains("Money cap: not set"))
        assertTrue(BudgetEnforcementPresenter.lines(LoopBudget(maxTokensTotal = 10)).joinToString("\n").contains("est."))
    }

    @Test fun `the summary never shows an unknown or unmeasured spend as exact`() = runTest {
        val fmt = { m: Long -> "$m¢" }
        val exact = GraphRunResult(listOf(step(StepCost.Priced(30)), step(StepCost.Free)), "reached end", true)
        assertTrue(RunSummaryPresenter.lines(exact, null, fmt).first() == "30¢, at the prices you set.")
        val partial = GraphRunResult(listOf(step(StepCost.Priced(30)), step(StepCost.Unknown("x"))), "x", false)
        assertTrue(RunSummaryPresenter.lines(partial, null, fmt).first() == "At least 30¢. What 1 step cost isn't known.")
        val none = GraphRunResult(listOf(step(StepCost.NotMeasured)), "x", false)
        assertTrue(RunSummaryPresenter.lines(none, null, fmt).first() == "What it cost isn't known.")
    }

    @Test fun `the summary lists hosts contacted`() {
        val http = step(StepCost.Free).copy(toolId = "http_request", hosts = listOf("a.example"), sideEffect = ToolSideEffect.NETWORK, argsSummary = "GET https://a.example/", resultChars = 12)
        val r = GraphRunResult(listOf(http, http.copy(index = 1, hosts = listOf("b.example", "a.example"))), "reached end", true)
        val lines = RunSummaryPresenter.lines(r, null, { "$it" })
        assertTrue(lines.any { it == "⇄ Reached a.example and b.example." })
    }

    @Test fun `why a choice went the way it did is said without the runner's own words`() {
        val r = GraphRunResult(emptyList(), "reached end", true, gatewayDecisions = listOf(RecordedGatewayDecision("gate-1", "e", "no condition matched - default branch")))
        assertEquals("At Good enough?: nothing fitted the answer, so it took the way for that.", RunSummaryPresenter.lines(r, null, { "$it" }, { "Good enough?" }).last())
        for (g in listOf("only one outgoing edge", "no outgoing edge", "branch label \"approve\" matched")) assertTrue("edge" !in RunSummaryPresenter.because(g) && "branch" !in RunSummaryPresenter.because(g))
    }

    private fun step(cost: StepCost) = GraphStep(0, "n", "r", null, "o", cost = cost)
    private fun assertFalse(b: Boolean) = org.junit.Assert.assertFalse(b)

    @Test fun `a run of steps that each cost less than a cent stops at its limit`() = runTest {
        val cheap = PricingBook().with("cloud:m", UsagePricing(TokenPrice(300_000_000), TokenPrice(1_500_000_000))) // $3 and $15 a million
        val till = Till()
        val steps = (1..60).map { StepPricing.price(true, UsageReport(500, 100), "cloud:m", cheap, till) } // 0.3 of a cent each
        val r = runner(steps).run(seq(60), "x", hardCap = 100, budget = LoopBudget(maxSpendMinor = 3))
        assertEquals("budget:spend", r.stoppedBecause)
        assertEquals(10, r.steps.size)
    }

    @Test fun `a bare zero is no price, so a limit can't pretend to be kept`() {
        val usage = UsageReport(1000, 1000)
        assertTrue(StepPricing.price(true, usage, "cloud:z", PricingBook().with("cloud:z", UsagePricing.perThousand(0, 0)), Till()) is StepCost.Unknown)
        assertEquals(StepCost.Priced(0), StepPricing.price(true, usage, "cloud:z", PricingBook().with("cloud:z", UsagePricing.FREE), Till()))
    }
}
