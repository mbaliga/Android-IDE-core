// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.thread

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphWordsTest {
    private val at = Instant.parse("2026-08-12T09:30:00Z")
    private fun node(kind: ThreadNodeKind, label: String? = null) = ThreadGraphNode(id = "msg-42", kind = kind, rootId = "r", at = at, label = label)

    @Test
    fun `a message is called by how it begins`() {
        assertEquals("\u201CWhere does the rain go?\u201D", GraphWords.name(node(ThreadNodeKind.MESSAGE), "Where does\n the rain go?"))
        val long = GraphWords.name(node(ThreadNodeKind.MESSAGE), "word ".repeat(40))
        assertTrue(long, long.endsWith("\u2026\u201D") && long.length < 60)
    }

    @Test
    fun `without its words it is called by kind and time, never by id`() {
        val name = GraphWords.name(node(ThreadNodeKind.MESSAGE), null, ZoneOffset.UTC)
        assertTrue(name, name.startsWith("the message of 12 ") && name.endsWith("2026, 09:30"))
        assertFalse("msg-42" in name)
        assertEquals("something no longer here", GraphWords.name(null))
    }

    @Test
    fun `a choice left to the app loses its code name`() {
        assertEquals("Which way a loop goes", GraphWords.says(node(ThreadNodeKind.DELEGATION, "GATEWAY_AUTO")))
        assertNull(GraphWords.says(node(ThreadNodeKind.DELEGATION, "SOMETHING_NEW")))
        DelegationKind.entries.forEach { assertFalse(it.name, GraphWords.says(node(ThreadNodeKind.DELEGATION, it.name)).orEmpty().contains('_')) }
    }

    @Test
    fun `every link is a sentence naming both ends, with a capital`() {
        ThreadEdgeKind.entries.forEach {
            val s = GraphWords.link(it, "the message of noon", "the commit of one")
            assertTrue(s, s.contains("he message of noon") && s.contains("he commit of one"))
            assertTrue(s, s.first().isUpperCase())
        }
    }

    @Test
    fun `counts of nothing are left out`() {
        assertEquals(emptyList<String>(), GraphWords.numbers(ThreadGraphAnalytics.EMPTY_ROLLUP, 0, 0))
        assertEquals(
            listOf("1 choice left to the app: 1 kept, 0 undone, 0 not settled.", "2 messages went on in more than one way.", "1 branch ended with no answer and no decision marked."),
            GraphWords.numbers(ThreadGraphAnalytics.DecisionOutcomeRollup(1, 1, 0, 0), 2, 1),
        )
    }
}
