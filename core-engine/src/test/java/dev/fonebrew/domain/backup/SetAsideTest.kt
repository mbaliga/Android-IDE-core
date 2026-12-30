// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.backup

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SetAsideTest {
    private val data = Files.createTempDirectory("aside").toFile()
    @After fun done() { data.deleteRecursively() }

    private fun put(path: String, text: String) = File(data, path).apply { parentFile.mkdirs(); writeText(text) }
    private fun read(path: String) = File(data, path).takeIf { it.isFile }?.readText()
    private fun kept(stamp: String, vararg files: Pair<String, String>) {
        for ((p, t) in files) put("cr_quarantine/$stamp/$p", t)
        put("cr_quarantine/$stamp/.cr_manifest", files.map { it.first.substringBefore('/') }.distinct().joinToString("\n"))
    }

    @Test fun `what was set aside comes back at the next start, and what was there since is set aside instead`() {
        kept("100", "databases/chats.db" to "years", "files/a" to "a")
        put("databases/chats.db", "today"); put("files/new", "n"); put("cache/x", "c")
        val s = SetAside(data)
        assertTrue(s.theLibraryHoldsOne())
        s.atStart()
        assertFalse("its Restore would delete what was made since", s.theLibraryHoldsOne())
        assertFalse(s.all().single().told); s.told("100"); assertTrue(s.all().single().told)
        assertEquals("nothing moves unasked", "today", read("databases/chats.db"))
        assertTrue(s.ask("100"))
        s.atStart()
        assertEquals("years", read("databases/chats.db")); assertEquals("a", read("files/a")); assertEquals(null, read("files/new")); assertEquals("c", read("cache/x"))
        val since = s.all().single()
        assertTrue("nobody is told of what they put there themselves", since.told)
        s.atStart()
        assertEquals("only once", "years", read("databases/chats.db"))
        assertTrue(s.ask(since.name)); s.atStart()
        assertEquals("and back again", "today", read("databases/chats.db")); assertEquals("n", read("files/new"))
        assertEquals("years", File(data, "set_aside/${s.all().single().name}/databases/chats.db").readText())
    }

    @Test fun `each is kept away from the library's own clearing up`() {
        kept("100", "files/old" to "years"); kept("200", "files/newer" to "days")
        val s = SetAside(data); s.atStart()
        assertEquals(listOf("200", "100"), s.all().map { it.name })
        File(data, "cr_quarantine").deleteRecursively()
        assertTrue(s.ask("100")); s.atStart()
        assertEquals("years", read("files/old"))
    }

    @Test fun `a second reset takes the older one along, and it is found again`() {
        put("set_aside/100/files/old", "years")
        // The library moves everything, and with it what was set aside before.
        put("files/mid", "days"); kept("200", "files/mid" to "days", "set_aside/100/files/old" to "years")
        File(data, "set_aside").deleteRecursively(); File(data, "files").deleteRecursively()
        val s = SetAside(data); s.atStart()
        assertEquals(listOf("200", "100"), s.all().map { it.name })
        assertTrue(s.delete("200"))
        assertEquals("deleting the newer one leaves the older", listOf("100"), s.all().map { it.name })
        assertTrue(s.ask("100")); s.atStart()
        assertEquals("years", read("files/old"))
    }

    @Test fun `it goes on where the phone went out, and deleting is only on request`() {
        kept("100", "files/a" to "a", "databases/d" to "d")
        // Half way: what was there is aside, one of the two is back.
        put("set_aside/300/files/new", "n"); put("set_aside/300/.cr_manifest", "files"); put("set_aside/wanted", "100\t300")
        File(data, "cr_quarantine/100/files").renameTo(File(data, "files"))
        val s = SetAside(data); s.atStart()
        assertEquals("a", read("files/a")); assertEquals("d", read("databases/d"))
        assertEquals(listOf("300"), s.all().map { it.name })
        assertTrue(s.bytes("300") > 0)
        assertTrue(s.delete("300")); assertTrue(s.all().isEmpty())
    }

    @Test fun `its size leaves out what a link points to`() {
        kept("100", "files/a" to "abc")
        java.nio.file.Files.createSymbolicLink(File(data, "cr_quarantine/100/files/l").toPath(), data.toPath())
        assertEquals(("abc" + "files").length.toLong(), SetAside(data).bytes("100")) // and its list
    }
}
