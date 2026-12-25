// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ubuntu

import org.junit.Assert.assertEquals
import org.junit.Test

class TreeLinesTest {
    @Test fun `the open branch goes straight on and the others step aside`() {
        val below = mapOf("a" to listOf("b", "c"), "b" to listOf("d"), "c" to listOf("e"))
        val rows = TreeLines.of("a", { below[it].orEmpty() }, setOf("a", "b", "d"))
        assertEquals(listOf("a" to 0, "c" to 1, "e" to 1, "b" to 0, "d" to 0), rows.map { it.id to it.deep })
        assertEquals(listOf(listOf(3), listOf(1, 3), listOf(1, 2), listOf(1), listOf(2)), rows.map { it.lanes })
    }

    @Test fun `a chat of many thousand messages does not run out of room`() {
        assertEquals(50_000, TreeLines.of("0", { i -> i.toInt().let { if (it < 49_999) listOf("${it + 1}") else emptyList() } }, emptySet()).size)
    }
}
