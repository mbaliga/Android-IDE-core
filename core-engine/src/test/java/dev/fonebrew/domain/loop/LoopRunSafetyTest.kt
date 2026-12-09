package dev.fonebrew.domain.loop

import dev.fonebrew.contracts.loops.BaseRevisionRef
import dev.fonebrew.contracts.loops.DurableObjectRef
import dev.fonebrew.contracts.loops.RunEvent
import dev.fonebrew.contracts.loops.RunState
import dev.fonebrew.contracts.loops.TerminalReasonCategory
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.council.Generator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WP-08 (runtime-07, runtime-09, parity-10, parity-12): a throwing generator or hook never loses
 * the run, fork/join gateways are refused before any step, and the legacy `prompt` key is read.
 */
class LoopRunSafetyTest {

    private fun linear(ext: Map<String, String> = emptyMap()) = BpmnGraph(
        id = "lin",
        nodes = listOf(
            BpmnNode("start", BpmnNodeKind.START_EVENT),
            BpmnNode("a", BpmnNodeKind.TASK, "A", ext = ext),
            BpmnNode("b", BpmnNodeKind.TASK, "B"),
            BpmnNode("end", BpmnNodeKind.END_EVENT),
        ),
        edges = listOf(BpmnEdge("e0", "start", "a"), BpmnEdge("e1", "a", "b"), BpmnEdge("e2", "b", "end")),
    )

    private fun forked(kind: BpmnNodeKind) = BpmnGraph(
        id = "fork",
        nodes = listOf(
            BpmnNode("start", BpmnNodeKind.START_EVENT),
            BpmnNode("fork", kind, "Fan out"),
            BpmnNode("p0", BpmnNodeKind.TASK, "P0"),
            BpmnNode("p1", BpmnNodeKind.TASK, "P1"),
            BpmnNode("join", kind, "Join"),
            BpmnNode("end", BpmnNodeKind.END_EVENT),
        ),
        edges = listOf(
            BpmnEdge("e0", "start", "fork"),
            BpmnEdge("f0", "fork", "p0"), BpmnEdge("f1", "fork", "p1"),
            BpmnEdge("j0", "p0", "join"), BpmnEdge("j1", "p1", "join"),
            BpmnEdge("e9", "join", "end"),
        ),
    )

    private val sourceRef = BaseRevisionRef.DraftBase("draft-1", 1)
    private val bindingRef = DurableObjectRef("binding-1")

    private fun assertLegal(events: List<RunEvent>) {
        assertNull(events.first().fromState)
        for (i in 1 until events.size) {
            assertEquals(events[i - 1].toState, events[i].fromState)
            assertTrue("illegal ${events[i].fromState} -> ${events[i].toState}", RunState.isValidTransition(events[i].fromState!!, events[i].toState))
        }
    }

    // ── GraphRunner ─────────────────────────────────────────────────────────

    @Test fun `a parallel gateway is refused before any step runs`() = runTest {
        var calls = 0
        val r = GraphRunner({ Generator { _, _ -> calls++; "x" } }).run(forked(BpmnNodeKind.PARALLEL_GATEWAY), "o")
        assertEquals(0, calls)
        assertTrue(r.steps.isEmpty())
        assertFalse(r.reachedEnd)
        assertTrue(r.stoppedBecause, r.stoppedBecause.startsWith("unsupported in this version: node \"fork\" is a parallel gateway"))
    }

    @Test fun `an inclusive gateway is refused before any step runs`() = runTest {
        var calls = 0
        val r = GraphRunner({ Generator { _, _ -> calls++; "x" } }).run(forked(BpmnNodeKind.INCLUSIVE_GATEWAY), "o")
        assertEquals(0, calls)
        assertTrue(r.stoppedBecause, r.stoppedBecause.contains("inclusive gateway"))
    }

    @Test fun `the parallel refusal is a policy stop on the LoopRun`() = runTest {
        val run = LoopRunDriver(GraphRunner({ Generator { _, _ -> "x" } })).run(forked(BpmnNodeKind.PARALLEL_GATEWAY), "o", sourceRef, bindingRef)
        assertEquals(RunState.STOPPED_POLICY, run.runState)
        assertEquals(TerminalReasonCategory.POLICY_BOUNDARY, run.terminalReason?.category)
        assertTrue(run.nodeAttempts.isEmpty())
        assertLegal(run.eventLog)
    }

    @Test fun `a generator throw is returned as an error stop with the steps that ran`() = runTest {
        val r = GraphRunner({ node -> Generator { _, _ -> if (node.id == "b") throw IllegalStateException("provider 500") else "fine" } })
            .run(linear(), "o")
        assertEquals("error: provider 500", r.stoppedBecause)
        assertEquals(listOf("a"), r.steps.map { it.nodeId })
    }

    @Test fun `a throwing token counter is an error stop, not an exception`() = runTest {
        val r = GraphRunner({ Generator { _, _ -> "x" } }, tokenCounter = { _, _, _ -> error("counter bug") }).run(linear(), "o")
        assertTrue(r.stoppedBecause, r.stoppedBecause.startsWith("error: token counter failed"))
    }

    @Test fun `a legacy prompt key is the system prompt when systemPrompt is absent`() = runTest {
        val systems = ArrayList<String>()
        GraphRunner({ Generator { system, _ -> systems += system; "x" } }).run(linear(mapOf("prompt" to "Be terse, \${tone}.")), "o", params = mapOf("tone" to "dry"))
        assertEquals("Be terse, dry.", systems.first())
        assertEquals("B", systems[1]) // no prompt at all still falls back to the node name
    }

    @Test fun `a param used only in the legacy prompt key is required before start`() = runTest {
        val r = GraphRunner({ Generator { _, _ -> "x" } }).run(linear(mapOf("prompt" to "Use \${tone}.")), "o")
        assertEquals("missing params: tone", r.stoppedBecause)
    }

    @Test fun `systemPrompt still wins over the legacy key`() = runTest {
        val systems = ArrayList<String>()
        GraphRunner({ Generator { system, _ -> systems += system; "x" } }).run(linear(mapOf("prompt" to "old", "systemPrompt" to "new")), "o")
        assertEquals("new", systems.first())
    }

    // ── LoopRunDriver ───────────────────────────────────────────────────────

    @Test fun `a generator throw yields a FAILED_SAFE LoopRun, never an exception`() = runTest {
        val run = LoopRunDriver(GraphRunner({ node -> Generator { _, _ -> if (node.id == "b") error("boom") else "fine" } }))
            .run(linear(), "o", sourceRef, bindingRef)
        assertEquals(RunState.FAILED_SAFE, run.runState)
        assertEquals(TerminalReasonCategory.NODE_FAILURE_NO_SIDE_EFFECTS, run.terminalReason?.category)
        assertEquals("error: boom", run.terminalReason?.detail)
        assertEquals(listOf("a"), run.nodeAttempts.map { it.nodeId })
        assertLegal(run.eventLog)
    }

    @Test fun `a throwing onStep observer still produces a terminal LoopRun`() = runTest {
        val run = LoopRunDriver(GraphRunner({ Generator { _, _ -> "x" } }))
            .run(linear(), "o", sourceRef, bindingRef, onStep = { error("ui bug") })
        assertTrue(run.runState.isTerminal)
        assertEquals(RunState.FAILED_SAFE, run.runState)
        assertEquals("error: ui bug", run.terminalReason?.detail)
        assertLegal(run.eventLog)
    }

    @Test fun `a throwing binding seam cancels through legal transitions`() = runTest {
        val run = LoopRunDriver(GraphRunner({ Generator { _, _ -> "x" } }))
            .run(linear(), "o", sourceRef, bindingRef, resolveBinding = { error("broker down") })
        assertEquals(RunState.CANCELLED, run.runState)
        assertEquals("error: broker down", run.terminalReason?.detail)
        assertLegal(run.eventLog)
    }

    @Test fun `a throwing authority seam cancels through legal transitions`() = runTest {
        val run = LoopRunDriver(GraphRunner({ Generator { _, _ -> "x" } }))
            .run(linear(), "o", sourceRef, bindingRef, resolveAuthority = { throw RuntimeException("engine down") })
        assertEquals(RunState.CANCELLED, run.runState)
        assertLegal(run.eventLog)
    }
}
