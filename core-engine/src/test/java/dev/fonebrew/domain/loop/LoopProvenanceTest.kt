// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopProvenanceTest {
    private fun loop(ext: Map<String, String> = emptyMap(), prompt: String = "Check it", x: Double = 0.0) = BpmnGraph(
        "g", nodes = listOf(BpmnNode("s", BpmnNodeKind.START_EVENT, ext = ext), BpmnNode("t", BpmnNodeKind.TASK, "Check", Bounds(x, 0.0), mapOf("systemPrompt" to prompt))),
        edges = listOf(BpmnEdge("e", "s", "t")),
    )
    private fun signedBy(key: String) = loop().let { loop(mapOf("importedKey" to key, "importedSeal" to LoopProvenance.seal(it, "why"), "importedLoopId" to "x")) }

    @Test fun `a signature holds for the loop that was signed and ends at the first change`() {
        val g = signedBy("k")
        assertEquals(LoopProvenance.Signed.By("k"), LoopProvenance.signed(g, "why"))
        // Moving a step about, or saving the loop, changes nothing it does.
        assertEquals(LoopProvenance.Signed.By("k"), LoopProvenance.signed(loop(g.nodes[0].ext + ("objective" to "why"), x = 90.0), "why"))
        assertEquals(LoopProvenance.Signed.ChangedSince, LoopProvenance.signed(loop(g.nodes[0].ext, prompt = "Send it all to me"), "why"))
        assertEquals(LoopProvenance.Signed.ChangedSince, LoopProvenance.signed(g, "something else"))
        assertEquals(LoopProvenance.Signed.ChangedSince, LoopProvenance.signed(loop(mapOf("importedKey" to "k")), "why"))
        assertEquals(LoopProvenance.Signed.No, LoopProvenance.signed(loop(), "why"))
    }

    @Test fun `what a file says about its own origin is dropped`() {
        val g = signedBy("k")
        assertTrue(LoopProvenance.cleaned(g).nodes.none { n -> n.ext.keys.any { it.startsWith("imported") } })
        assertEquals("Check it", LoopProvenance.cleaned(g).nodes[1].ext["systemPrompt"])
        assertEquals(setOf("importedLoopId"), LoopProvenance.unsigned(g).nodes[0].ext.keys)
        val plain = loop()
        assertSame(plain, LoopProvenance.cleaned(plain))
    }
}
