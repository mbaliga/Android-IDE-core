// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.curation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CopiedRunTest {
    private val mark = """{"receiptObjectId":"r1"}"""

    @Test fun `the copy's mark says which of its messages the receipt means, a copy of a copy too`() {
        assertEquals(emptyMap<String, String>(), CopiedRun.idsIn(mark))
        val copy = CopiedRun.payload(mark, mapOf("a" to "a2", "b" to "b2"))!!
        assertTrue(copy.contains("r1"))
        assertEquals("a2", CopiedRun.idsIn(copy)["a"]); assertEquals("voices-b2", CopiedRun.idsIn(copy)["voices-b"])
        val again = CopiedRun.idsIn(CopiedRun.payload(copy, mapOf("a2" to "a3")))
        assertEquals("a3", again["a"]); assertNull("not part of the second copy", again["b"])
    }

    @Test fun `a mark that can't be read isn't copied`() { assertNull(CopiedRun.payload("{", mapOf("a" to "b"))) }
}
