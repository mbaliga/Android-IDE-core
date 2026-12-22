package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunPlanTest {
    private val registry = LoopTools.describeOnly

    private fun httpNode(id: String, url: String) =
        BpmnNode(id, BpmnNodeKind.SERVICE_TASK, id, ext = ToolNodes.toExt("http_request", mapOf("url" to url)))

    private fun graph(vararg nodes: BpmnNode) = BpmnGraph(
        "g", nodes = listOf(BpmnNode("s", BpmnNodeKind.START_EVENT)) + nodes + BpmnNode("e", BpmnNodeKind.END_EVENT),
        edges = emptyList(),
    )

    @Test fun `the plan lists every host once and every tool`() {
        val g = graph(httpNode("a", "https://one.example/x"), httpNode("b", "https://two.example/y"), httpNode("c", "https://one.example/z"),
            BpmnNode("s1", BpmnNodeKind.SERVICE_TASK, ext = ToolNodes.toExt("search_workspace", mapOf("query" to "cats"))))
        val plan = RunPlan.of(g, registry, emptyMap())
        assertEquals(setOf("one.example", "two.example"), plan.hosts)
        assertEquals(setOf("http_request", "search_workspace"), plan.toolIds)
        assertTrue(plan.usesNetwork)
    }

    @Test fun `hosts resolve through params`() {
        val g = graph(httpNode("a", "https://\${h}/x"))
        assertEquals(setOf("api.example.org"), RunPlan.of(g, registry, mapOf("h" to "api.example.org")).hosts)
        // Unresolved placeholder is invalid, not a silently-empty host.
        assertTrue(RunPlan.of(g, registry, emptyMap()).invalid.isNotEmpty())
    }

    @Test fun `a plan is covered only by a confirmation naming every tool and host`() {
        val g = graph(httpNode("a", "https://one.example/x"))
        val plan = RunPlan.of(g, registry, emptyMap())
        assertEquals(listOf("tool http_request", "host one.example"), plan.uncovered(null))
        assertEquals(listOf("host one.example"), plan.uncovered(RunConfirmation(setOf("http_request"), emptySet())))
        assertTrue(plan.uncovered(RunConfirmation.accepting(plan)).isEmpty())
    }

    @Test fun `a loop with no tools needs no confirmation`() {
        val plan = RunPlan.of(graph(BpmnNode("t", BpmnNodeKind.TASK)), registry, emptyMap())
        assertTrue(plan.isEmpty)
        assertFalse(RunConfirmationPresenter.present(plan, null, imported = false, hasCloudSteps = true).needed)
    }

    // ── the sheet ────────────────────────────────────────────────────────────────

    @Test fun `the sheet lists every host with a glyph and its name`() {
        val g = graph(httpNode("a", "https://one.example/x"), httpNode("b", "https://two.example/y"))
        val sheet = RunConfirmationPresenter.present(RunPlan.of(g, registry, emptyMap()), setOf("one.example", "two.example"), false, false)
        assertTrue(sheet.needed)
        assertEquals(2, sheet.hostLines.size)
        assertTrue(sheet.hostLines.all { it.startsWith("⇄ ") && it.endsWith(".example") })
        assertTrue(sheet.headline, sheet.headline == "This run reaches 2 addresses.")
        assertEquals("⇄ Ask a web address, in a and b", sheet.toolLines.single())
    }

    @Test fun `a host not in the last confirmed set is called new`() {
        val g = graph(httpNode("a", "https://one.example/x"), httpNode("b", "https://two.example/y"))
        val sheet = RunConfirmationPresenter.present(RunPlan.of(g, registry, emptyMap()), setOf("one.example"), false, false)
        assertFalse(sheet.hostLines.first { it.contains("one.example") }.contains("new"))
        assertTrue(sheet.hostLines.first { it.contains("two.example") }.endsWith("new since last time"))
    }

    @Test fun `a loop never confirmed before says so`() {
        val g = graph(httpNode("a", "https://one.example/x"))
        val sheet = RunConfirmationPresenter.present(RunPlan.of(g, registry, emptyMap()), null, false, false)
        assertTrue(sheet.hostLines.single().contains("first time"))
    }

    @Test fun `an imported loop is called out prominently`() {
        val g = graph(httpNode("a", "https://one.example/x"))
        val sheet = RunConfirmationPresenter.present(RunPlan.of(g, registry, emptyMap()), null, imported = true, hasCloudSteps = false)
        assertTrue(sheet.warnings.first().startsWith("⚠ This loop came from a file"))
    }

    @Test fun `cloud steps get the flow-into-cloud warning`() {
        val g = graph(httpNode("a", "https://one.example/x"))
        val sheet = RunConfirmationPresenter.present(RunPlan.of(g, registry, emptyMap()), null, false, hasCloudSteps = true)
        assertTrue(sheet.warnings.any { it.contains("the cloud model") })
    }

    @Test fun `unsupported and invalid nodes block the sheet`() {
        val g = graph(BpmnNode("u", BpmnNodeKind.SERVICE_TASK, ext = ToolNodes.toExt("teleport", emptyMap())), httpNode("a", "http://insecure.example"))
        val sheet = RunConfirmationPresenter.present(RunPlan.of(g, registry, emptyMap()), null, false, false)
        assertTrue(sheet.blocked)
        assertTrue(sheet.warnings.any { it == "⚠ u needs “teleport”, which this version doesn't have. The loop can't run." })
        assertTrue(sheet.warnings.any { it == "⚠ a isn't filled in right. The address has to start with https." })
    }

    // ── the import notice ────────────────────────────────────────────────────────

    @Test fun `import notice lists hosts from the graph, including param-driven ones`() {
        val g = graph(httpNode("a", "https://one.example/x"), httpNode("b", "https://\${h}/y"))
        val notice = EgressNotice.of(g, registry)
        assertTrue(notice.present)
        assertEquals(listOf("one.example", "an address you fill in"), notice.hosts)
        assertTrue(notice.lines().first().startsWith("⇄ Reaches one.example and an address you fill in."))
    }

    @Test fun `import notice is absent for a model-only loop`() {
        val n = EgressNotice.of(graph(BpmnNode("t", BpmnNodeKind.TASK)), registry)
        assertFalse(n.present)
        assertTrue(n.lines().isEmpty())
        assertNull(null)
    }

    @Test fun `import notice shows tools this build does not know`() {
        val n = EgressNotice.of(graph(BpmnNode("u", BpmnNodeKind.SERVICE_TASK, ext = ToolNodes.toExt("teleport", mapOf("url" to "https://x.example")))), registry)
        assertTrue(n.present)
        assertEquals(listOf("teleport"), n.toolIds)
    }
}
