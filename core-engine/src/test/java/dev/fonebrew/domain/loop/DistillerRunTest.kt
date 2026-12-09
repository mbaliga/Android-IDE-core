package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.council.Generator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WP-08 (runtime-07, runtime-08): every Distiller template is something GraphRunner actually
 * runs end to end -- no fork/join it would refuse or run 1-of-N, no `layer < N` / `round == N`
 * conditions outside the closed grammar that silently fell to "first edge" until the step cap.
 */
class DistillerRunTest {

    private class Scripted(private val reply: String) : Generator {
        override suspend fun complete(system: String, user: String): String = reply
    }

    private suspend fun distil(kind: String, agents: Int = 3, rounds: Int = 2) =
        Distiller(Scripted(
            "TITLE: T\nPATTERN: $kind\nAGENTS: $agents\nROUNDS: $rounds\nSUMMARY: s\n" + when (kind) {
                "refine-loop" -> "ROLE: Actor | attempt\nROLE: Evaluator | score\nROLE: Reflector | feedback"
                "debate" -> "ROLE: Debater | argue\nROLE: Judge | decide"
                "fan-out-aggregate" -> "ROLE: Proposer | answer\nROLE: Aggregator | merge"
                "sample-vote" -> "ROLE: Solver | reason then answer"
                else -> "ROLE: A | step a\nROLE: B | step b"
            },
        )).distill("(method)", "src", "test", "2026-12-09", id = "loop_$kind") as DistillResult.Ok

    private val kinds = listOf("fan-out-aggregate", "sample-vote", "refine-loop", "debate", "pipeline")

    @Test fun `no template emits a fork-join gateway or a condition outside the closed grammar`() = runTest {
        for (k in kinds) for (rounds in listOf(1, 3)) {
            val g = BpmnArchive.read(distil(k, rounds = rounds).loop.bpmnXml!!)
            assertTrue("fork/join in $k", g.nodes.none { it.kind == BpmnNodeKind.PARALLEL_GATEWAY || it.kind == BpmnNodeKind.INCLUSIVE_GATEWAY })
            for (e in g.edges) e.condition?.let { assertNotNull("'$it' in $k is not closed-set", ConditionSyntax.parse(it)) }
        }
    }

    @Test fun `every template runs end to end within the default step cap`() = runTest {
        for (k in kinds) for (agents in listOf(1, 3, 6)) for (rounds in listOf(1, 5)) {
            val g = BpmnArchive.read(distil(k, agents, rounds).loop.bpmnXml!!)
            val r = GraphRunner({ Generator { _, _ -> "APPROVE: done" } }).run(g, "objective")
            assertTrue("$k agents=$agents rounds=$rounds stopped: ${r.stoppedBecause}", r.reachedEnd)
            assertTrue(r.steps.size <= 24)
        }
    }

    @Test fun `fan-out runs every proposer, not one of N`() = runTest {
        val g = BpmnArchive.read(distil("fan-out-aggregate", agents = 4, rounds = 1).loop.bpmnXml!!)
        val r = GraphRunner({ Generator { _, _ -> "APPROVE" } }).run(g, "o")
        assertEquals(listOf("p0", "p1", "p2", "p3", "agg"), r.steps.map { it.nodeId })
    }

    @Test fun `a multi-round template loops while not approved and exits when approved`() = runTest {
        val g = BpmnArchive.read(distil("debate", agents = 2, rounds = 3).loop.bpmnXml!!)
        var judged = 0
        val r = GraphRunner({ node ->
            Generator { _, _ -> if (node.id == "judge") { judged++; if (judged < 2) "REFINE: still contested" else "APPROVE: verdict" } else "argument" }
        }).run(g, "o")
        assertTrue(r.stoppedBecause, r.reachedEnd)
        assertEquals(listOf("d0", "d1", "judge", "d0", "d1", "judge"), r.steps.map { it.nodeId })
    }

    @Test fun `a refine loop that never approves is bounded by the step cap`() = runTest {
        val g = BpmnArchive.read(distil("refine-loop").loop.bpmnXml!!)
        val r = GraphRunner({ Generator { _, _ -> "REFINE" } }).run(g, "o", hardCap = 9)
        assertEquals("hit step cap (9)", r.stoppedBecause)
    }
}
