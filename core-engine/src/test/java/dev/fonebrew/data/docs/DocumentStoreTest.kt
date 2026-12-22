package dev.fonebrew.data.docs

import dev.fonebrew.domain.docs.DocumentReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DocumentStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private var clock = 1L

    private fun store() = DocumentStore(File(tmp.root, "docs"), File(tmp.root, "cache"), DocumentReader(), Dispatchers.Unconfined) { clock++ }
    private fun added(r: AddResult) = (r as AddResult.Added).record

    @Test fun `a document survives a restart with its text, its places and its original`() = runBlocking {
        val r = added(store().add("# Setup\nRun it.\n# Ports\n8080".byteInputStream(), "my_notes.md"))
        val again = store()
        assertEquals(listOf(r), again.documents.value)
        assertEquals("my notes", r.title)
        assertEquals(listOf("Setup", "Ports"), again.search(r.id)!!.document.sections.map { it.label })
        assertEquals("original.md", again.original(r.id)!!.name)
    }

    @Test fun `the same file twice is kept once and comes to the top`() = runBlocking {
        val s = store()
        val a = added(s.add("alpha beta".byteInputStream(), "a.txt"))
        added(s.add("gamma delta".byteInputStream(), "b.txt"))
        assertEquals(a.id, added(s.add("alpha beta".byteInputStream(), "renamed.txt")).id)
        assertEquals(listOf("a", "b"), s.documents.value.map { it.title })
    }

    @Test fun `a file that can't be read leaves nothing behind`() = runBlocking {
        val s = store()
        assertTrue(s.add(ByteArray(300) { (it % 7).toByte() }.inputStream(), "x.bin") is AddResult.Failed)
        assertTrue(s.documents.value.isEmpty())
        assertTrue(File(tmp.root, "cache").listFiles().orEmpty().isEmpty())
    }

    @Test fun `deleting takes the copy, the text and the entry`() = runBlocking {
        val s = store()
        val r = added(s.addText("Some pasted words", "Pasted"))
        assertNotNull(s.search(r.id))
        assertNull(s.original(r.id))
        s.remove(r.id)
        assertNull(s.search(r.id))
        assertEquals(0, store().documents.value.size)
    }

    @Test fun `a name from outside never becomes a path`() = runBlocking {
        val s = store()
        val r = added(s.add("hello there".byteInputStream(), "../../evil.t/x.txt"))
        assertEquals(File(File(tmp.root, "docs"), r.id), s.original(r.id)!!.parentFile)
    }
}
