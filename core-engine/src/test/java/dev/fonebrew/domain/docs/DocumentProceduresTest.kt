// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentProceduresTest {
    private fun doc(vararg s: Pair<String, String>, kind: DocKind = DocKind.WEB) = ReadDocument("Handbook", kind, s.map { DocSection(it.first, it.second) })

    @Test fun `each numbered run is its own procedure, named by what stands over it`() {
        val found = DocumentProcedures.find(
            doc(
                "Opening the shop" to "Come early.\n1. Switch off the alarm.\n2. Turn on the lights in\nthe front room.\n3) Count the till.",
                "Closing" to "Refunds after hours:\n\nStep 1: Ask for the receipt\nStep 2: Check the date\nStep 3: Call the owner\nStep 4: Write it down\n\nThat is all.",
            ),
        )
        assertEquals(listOf("Opening the shop", "Refunds after hours"), found.map { it.name })
        assertEquals(listOf("Switch off the alarm.", "Turn on the lights in the front room.", "Count the till."), found[0].steps.map { it.text }.let { listOf(it[0], it[1], it[2]) })
        assertEquals(listOf(1), found[1].sections)
    }

    @Test fun `a procedure can run over a page`() {
        val found = DocumentProcedures.find(doc("Page 1" to "Cleaning the press\n1. Drain the tank fully\n2. Rinse it with water", "Page 2" to "3. Dry every part well\n4. Oil the hinges lightly", kind = DocKind.PDF))
        assertEquals("Cleaning the press", found.single().name)
        assertEquals(listOf(0, 1), found.single().sections)
        assertEquals(4, found.single().steps.size)
    }

    @Test fun `contents, names and short lists are left alone`() {
        assertTrue(DocumentProcedures.find(doc("" to "1. Introduction to work ..... 3\n2. Rules of the house ..... 8\n3. Who to ask first ..... 12")).isEmpty())
        assertTrue(DocumentProcedures.find(doc("" to "1. Ana\n2. Ravi\n3. Lee")).isEmpty())
        assertTrue(DocumentProcedures.find(doc("" to "1. Open the front door\n2. Go in quietly please")).isEmpty())
        // Numbered headings with prose between them.
        assertTrue(DocumentProcedures.find(doc("" to "1. About this long guide\n\nSome words here.\n\n2. How it is used\n\nMore.\n\n3. Where to look next\n\nEnd.")).isEmpty())
    }

    @Test fun `the loop keeps the document's words and has no more steps than a loop may`() {
        val p = Procedure("Big one", (1..16).map { Procedure.Step("Do thing number $it now.", it / 4) })
        val l = DocumentProcedures.loop(p)
        assertTrue(l.steps.size <= DocumentLoopPlanner.MAX_STEPS)
        assertEquals("Do steps 1 to 3 of “Big one”: Do thing number 1 now. Do thing number 2 now. Do thing number 3 now.", l.steps[0].instruction)
        assertEquals("Do thing number 1", l.steps[0].name)
        assertTrue((1..16).all { n -> l.steps.any { "number $n now" in it.instruction } })
        assertEquals((0..4).toList(), l.sections)
    }
}
