package dev.fonebrew.domain.sync

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.git.mirrorOf
import dev.fonebrew.domain.gitcore.GitTestSupport
import dev.fonebrew.domain.gitcore.transport.GitHttpFixture
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class TreeSyncTest {
    private lateinit var server: GitHttpFixture

    @Before fun up() { assumeTrue(GitTestSupport.gitAvailable()); server = GitHttpFixture(); server.createBare("chats.git") }
    @After fun down() { if (::server.isInitialized) server.close() }

    /** A phone. Refuses what the real table refuses: the same id twice, or a child before its parent. */
    private class Phone(start: List<MessageNode> = emptyList()) : NodePages {
        val rows = LinkedHashMap<String, MessageNode>().apply { start.forEach { put(it.id, it) } }
        var largestAsk = 0
        var stopAfterInserts = Int.MAX_VALUE
        override suspend fun ids() = rows.keys.toSet()
        override suspend fun page(after: NodePages.Cursor?, limit: Int): List<MessageNode> {
            largestAsk = maxOf(largestAsk, limit)
            return rows.values.sortedWith(compareBy({ it.createdAt }, { it.id }))
                .filter { after == null || it.createdAt > after.createdAt || (it.createdAt == after.createdAt && it.id > after.id) }.take(limit)
        }
        override suspend fun insert(nodes: List<MessageNode>) {
            if (--stopAfterInserts < 0) error("the app was closed")
            for (n in nodes) {
                check(n.id !in rows) { "twice: ${n.id}" }
                check(n.parentId == null || n.parentId in rows) { "child first: ${n.id}" }
                rows[n.id] = n
            }
        }
    }

    /** Long chats side by side, with answers tried again, several messages in the same instant, and other scripts. */
    private fun history(n: Int): List<MessageNode> = (0 until n).map { i ->
        val parent = when { i % 97 == 0 -> null; i % 11 == 0 && i % 97 > 3 -> "m${i - 3}"; else -> "m${i - 1}" }
        MessageNode("m$i", parent, if (i % 2 == 0) Role.USER else Role.ASSISTANT, "Message $i, नमस्ते \"quoted\"\nline two", if (i % 2 == 0) null else "some-model", createdAt = 1_000L + i / 3, metadata = mapOf("k" to "$i"))
    }

    private fun sync(phone: Phone, page: Int = 500) = TreeSync(mirrorOf(server, "chats.git", "main", GitTestSupport.tempDir("sync")), phone, page)
    private fun git(vararg a: String) = GitTestSupport.git(server.bare("chats.git"), *a).trim()

    @Test fun `thousands of messages go out in pages and come back whole on a new phone`() = runBlocking {
        val old = Phone(history(3_000))
        assertEquals(TreeSync.Sent(3_000, 0), sync(old).send())
        assertEquals("one commit a page", "6", git("rev-list", "--count", "main"))
        assertEquals(500, old.largestAsk)
        assertEquals(TreeSync.Sent(0, 3_000), sync(old).send())
        assertEquals("nothing new, nothing pushed", "6", git("rev-list", "--count", "main"))

        val fresh = Phone()
        assertEquals(TreeSync.Received(3_000, 0, 0, 0), sync(fresh).receive())
        assertEquals(old.rows.toSortedMap(), fresh.rows.toSortedMap())
        assertEquals("again adds nothing", TreeSync.Received(0, 3_000, 0, 0), sync(fresh).receive())
    }

    @Test fun `what stopped halfway carries on, both ways`() = runBlocking {
        val old = Phone(history(900))
        val seen = ArrayList<Int>()
        runCatching { sync(old, 200).send { seen += it; if (it >= 400) error("the train went into a tunnel") } }
        assertEquals("2", git("rev-list", "--count", "main"))
        assertEquals(TreeSync.Sent(500, 400), sync(old, 200).send())

        val fresh = Phone().apply { stopAfterInserts = 2 }
        assertTrue(runCatching { sync(fresh, 200).receive() }.isFailure)
        assertEquals(400, fresh.rows.size)
        fresh.stopAfterInserts = Int.MAX_VALUE
        assertEquals(TreeSync.Received(500, 400, 0, 0), sync(fresh, 200).receive())
        assertEquals(900, fresh.rows.size)
    }

    @Test fun `two phones into one repository end up with everything from both`() = runBlocking {
        val a = Phone(history(50))
        val b = Phone(listOf(MessageNode("b1", null, Role.USER, "from b", createdAt = 5), MessageNode("b2", "b1", Role.ASSISTANT, "yes", createdAt = 6)))
        val behind = sync(b).also { it.receive() } // its copy is from before a wrote anything
        sync(a).send()
        assertEquals(TreeSync.Sent(2, 0), behind.send())
        sync(a).receive()
        behind.receive()
        assertEquals(a.rows.keys.sorted(), b.rows.keys.sorted())
        assertEquals(52, a.rows.size)
    }

    @Test fun `older folders are read, a broken file or a missing parent is counted and left`() = runBlocking {
        val m = mirrorOf(server, "chats.git", "main", GitTestSupport.tempDir("by-hand")).also { it.refresh() }
        fun file(n: MessageNode) = TreeArchive.nodeFile(n).second.toByteArray()
        m.commit(
            mapOf(
                "aarso/nodes/r.json" to file(MessageNode("r", null, Role.USER, "old", createdAt = 1)),
                "fonebrew/nodes/c.json" to file(MessageNode("c", "r", Role.USER, "child", createdAt = 2)),
                "fonebrew/nodes/lost.json" to file(MessageNode("lost", "gone", Role.USER, "?", createdAt = 3)),
                "fonebrew/nodes/bad.json" to "{".toByteArray(),
                "fonebrew/nodes/readme.txt" to "hello".toByteArray(),
            ),
            "By hand",
        )
        val p = Phone()
        assertEquals(TreeSync.Received(2, 0, 1, 1), sync(p).receive())
        assertEquals(listOf("r", "c"), p.rows.keys.toList())
    }

    @Test fun `the zip holds one readable file for each message`() = runBlocking {
        val phone = Phone(history(1_100))
        val out = java.io.ByteArrayOutputStream()
        assertEquals(1_100, TreeZip.write(phone, out))
        val files = HashMap<String, String>()
        java.util.zip.ZipInputStream(out.toByteArray().inputStream()).use { z -> generateSequence { z.nextEntry }.forEach { files[it.name] = String(z.readBytes()) } }
        assertEquals(phone.rows.values.toSet(), TreeArchive.read(files).toSet())
        assertTrue(TreeArchive.MANIFEST_PATH in files)
    }

    @Test fun `what happened is said in a sentence`() {
        assertEquals("Saved. 1 new message, 3 already there, 2 loops.", GitSyncWords.sent(TreeSync.Sent(1, 3), 2))
        assertEquals("Done. Nothing new, 4 you already had. 1 file couldn't be read.", GitSyncWords.received(TreeSync.Received(0, 4, 0, 1), 0))
        assertEquals("It stopped. No network. Try again to carry on from there.", GitSyncWords.stopped(java.io.IOException("No network.")))
    }

    @Test fun `the order holds for one very long chat without walking it again and again`() {
        val n = 200_000
        val parents = LinkedHashMap<String, String?>()
        for (i in n - 1 downTo 0) parents["m$i"] = if (i == 0) null else "m${i - 1}" // children first in the list
        val order = TreeBackup.order(parents, emptySet())
        assertEquals(n, order.size)
        assertEquals("m0", order.first()); assertEquals("m${n - 1}", order.last())
        assertEquals(listOf("x"), TreeBackup.order(mapOf("x" to "here", "y" to "nowhere", "here" to null), setOf("here")))
    }
}
