// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.ui.chatharness.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KvCacheStoreTest {
    private val context = FakeContext()
    private fun KvCacheStore.wrote(id: String, at: Long) = File(pathFor(id)).apply { writeText("x"); setLastModified(at) }

    @Test fun `only the newest few stay, and the one about to be read is spared`() {
        val store = KvCacheStore(context) { Long.MAX_VALUE }
        (1..5).forEach { store.wrote("n$it", it * 10_000L) }
        File(store.pathFor("n9") + ".tmp").writeText("half")
        assertNotNull(store.pathToSave("new", reading = store.pathFor("n1")))
        assertEquals(listOf("n1", "n5"), (1..5).map { "n$it" }.filter(store::exists))
        assertFalse(File(store.pathFor("n9") + ".tmp").exists())
        store.wrote("new", 90_000)
        (6..8).forEach { store.wrote("n$it", it * 100_000L) }
        val again = KvCacheStore(context) { Long.MAX_VALUE }
        assertEquals("what an earlier version piled up goes at the start", listOf("n6", "n7", "n8"), (1..8).map { "n$it" }.filter(again::exists))
    }

    @Test fun `a phone short of room isn't filled with them`() {
        assertNull(KvCacheStore(context) { KvCacheStore.LEAST_ROOM - 1 }.pathToSave("n"))
        assertTrue(KvCacheStore(context) { KvCacheStore.LEAST_ROOM }.pathToSave("n")!!.endsWith("n.session"))
    }
}
