package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.council.PatternLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopCatalogTest {

    @Test fun `fromPattern seeds an Unused loop whose bpmn carries the pattern + provenance`() {
        val moa = PatternLibrary.mixtureOfAgents
        val loop = LoopCatalog.fromPattern(moa)
        assertEquals(LoopState.UNUSED, loop.state)
        assertEquals(moa.title, loop.name)
        assertNotNull(loop.bpmnXml)
        val g = BpmnArchive.read(loop.bpmnXml!!)
        assertEquals(moa.graph, g)                          // bpmn round-trips to the pattern graph
        val start = g.nodes.first { it.kind == BpmnNodeKind.START_EVENT }
        assertEquals(moa.source, start.ext["source"])       // provenance rides in the bpmn
    }

    @Test fun `reference surfaces the whole curated library as Unused loops`() {
        val cat = LoopCatalog.reference()
        assertEquals(PatternLibrary.all.size, cat.size)
        assertEquals(cat.size, cat.map { it.id }.toSet().size)   // ids unique
        for (loop in cat) {
            assertEquals(LoopState.UNUSED, loop.state)
            assertNotNull(loop.bpmnXml)
            // model-agnostic: no node pre-commits a watched cloud (CLAUDE.md #2)
            for (n in BpmnArchive.read(loop.bpmnXml!!).nodes) {
                assertFalse(n.ext["watched"] == "true")
                assertFalse(n.ext.containsKey("model"))
            }
        }
    }

    /** The debate as an earlier version of the app brought it, byte for byte. */
    private fun oldDebate(): Loop {
        val res = javaClass.getResource("/loops/debate-2026-12.bpmn")!!.readText()
        return Loop("loop_debate", "Multi-Agent Debate", res, LoopState.RETIRED, createdAt = 3, updatedAt = 4, lastRunAt = 5)
    }

    @Test fun `one from an older version that nobody changed is put right and keeps the rest`() {
        val old = oldDebate()
        assertTrue(LoopCatalog.asItCame(old)); assertTrue(LoopCatalog.isOutdated(old.id, old.bpmnXml))
        val now = LoopCatalog.reference().first { it.id == old.id }
        assertEquals(old.copy(bpmnXml = now.bpmnXml), LoopCatalog.corrected(old))
        val saved = ArrayList<Loop>()
        LoopCatalogSeeder.correct(listOf(old, now.copy(id = "loop_moa"))) { saved += it }
        assertEquals(listOf(old.copy(bpmnXml = now.bpmnXml)), saved)
    }

    @Test fun `one that was changed, renamed or copied is left alone`() {
        val old = oldDebate()
        val mine = listOf(old.copy(bpmnXml = old.bpmnXml!!.replace("Debater A", "Ann")), old.copy(name = "My debate"), old.copy(id = "3f2c"), old.copy(bpmnXml = null))
        for (l in mine) { assertFalse(LoopCatalog.asItCame(l)); assertSame(l, LoopCatalog.corrected(l)) }
        LoopCatalogSeeder.correct(mine) { throw AssertionError("saved ${it.name}") }
    }

    @Test fun `what comes with the app now isn't taken for an old one`() {
        for (l in LoopCatalog.reference()) { assertTrue(LoopCatalog.asItCame(l)); assertFalse(LoopCatalog.isOutdated(l.id, l.bpmnXml)); assertSame(l, LoopCatalog.corrected(l)) }
    }

    /** When this fails, a loop that ships with the app was changed: put its print from here in `LoopCatalog.before`, so phones that hold it get the new one. */
    @Test fun `the prints of what comes with the app now are written down`() = assertEquals(
        PRINTS,
        LoopCatalog.reference().associate { it.id to printOf(it.bpmnXml) },
    )

    private companion object {
        val PRINTS = mapOf<String, String?>(
            "loop_moa" to "c7ea751487122966e76a11243499d14b26d43ccf9614a1a548e1f447063044e5",
            "loop_self-consistency" to "d71d0f070546516418a14dd87b78eddf51ac1d95a92da56b55473bf074e70fc4",
            "loop_reflexion" to "e5ea018c8476bfff3dc1b5482a5dad51cee5b10ce44e1b492d5de6f41257466c",
            "loop_debate" to "2261a588b8d95997651e486cd9d6fba0db59fb3a75ce92c8122f4ce7b533d5b2",
        )
    }
}
