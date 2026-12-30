// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.workspace.files.Trash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProjectFilesTest {
    private class Drafts : DraftJournal {
        val kept = LinkedHashMap<String, Draft>()
        override fun put(draft: Draft): Boolean { kept[draft.path] = draft; return true }
        override fun get(path: String) = kept[path]
        override fun clear(path: String) { kept.remove(path) }
        override fun paths() = kept.keys.toSet()
        fun words(path: String, text: String) = put(Draft(path, "r", text, 1))
    }

    private val base = Files.createTempDirectory("files").toFile()
    private val root = File(base, "p").apply { mkdirs() }
    private val drafts = Drafts()
    private var now = 1_000L
    private fun files(most: Long = 1_000) = ProjectFiles("p", "Project", root, Trash(File(base, "trash"), { now }, maxBytes = most), drafts)
    private fun put(path: String, text: String) = File(root, path).apply { parentFile.mkdirs(); writeText(text) }
    private fun FileAnswer.done() = this as FileAnswer.Done
    private fun FileAnswer.words() = (this as FileAnswer.No).words

    @Test fun `a new file and a new folder are made and never replace anything`() {
        val f = files()
        assertEquals("a.txt", f.newFile("", " a.txt ").done().path)
        assertTrue(File(root, "a.txt").isFile)
        assertEquals("src/main", f.newFolder("src", "main").done().path)
        assertEquals("src/main/B.kt", f.newFile("src/main", "B.kt").done().path)
        put("a.txt", "mine"); drafts.words("a.txt", "not saved")
        assertTrue(f.newFile("", "a.txt") is FileAnswer.No)
        assertEquals("not saved", drafts.get("a.txt")!!.text)
        assertTrue(f.newFolder("", "a.txt") is FileAnswer.No)
        assertEquals("mine", File(root, "a.txt").readText())
        for (bad in listOf("", "  ", "../x", "/etc/x", "x/")) assertTrue(bad, f.newFile("", bad) is FileAnswer.No)
    }

    @Test fun `renaming keeps the text and takes unsaved words along`() {
        put("a/one.txt", "1"); drafts.words("a/one.txt", "not saved")
        val f = files()
        assertEquals("a/two.txt", f.rename("a/one.txt", "two.txt").done().path)
        assertEquals("1", File(root, "a/two.txt").readText())
        assertEquals("not saved", drafts.get("a/two.txt")!!.text); assertNull(drafts.get("a/one.txt"))
        assertEquals("b", f.rename("a", "b").done().path)
        assertEquals("not saved", drafts.get("b/two.txt")!!.text); assertEquals(setOf("b/two.txt"), drafts.paths())
        put("b/three.txt", "3")
        assertTrue(f.rename("b/two.txt", "three.txt") is FileAnswer.No)
        assertEquals("not saved", drafts.get("b/two.txt")!!.text)
        assertTrue(f.rename("b/two.txt", "c/two.txt") is FileAnswer.No)
    }

    @Test fun `a folder with a name that begins like another leaves the other's words alone`() {
        put("a/x.txt", "x"); put("ab/x.txt", "x"); drafts.words("ab/x.txt", "theirs")
        files().rename("a", "c")
        assertEquals(setOf("ab/x.txt"), drafts.paths())
    }

    @Test fun `deleting goes to the trash and comes back whole with its unsaved words`() {
        put("src/a.txt", "a"); put("src/deep/b.txt", "b"); drafts.words("src/a.txt", "not saved")
        val f = files()
        assertTrue(f.hasUnsaved("src"))
        val token = f.delete("src").done().token!!
        assertFalse(File(root, "src").exists())
        assertEquals("not saved", drafts.get("src/a.txt")!!.text)
        assertEquals(listOf("src"), f.trashed().map { it.path })
        assertTrue(f.trashed().single().isFolder)
        assertEquals("src", f.putBack(token).done().path)
        assertEquals("b", File(root, "src/deep/b.txt").readText())
        assertEquals("not saved", drafts.get("src/a.txt")!!.text)
        assertTrue(f.trashed().isEmpty())
        assertTrue(f.putBack(token) is FileAnswer.No)
    }

    @Test fun `putting back never writes over what stands there now`() {
        put("a.txt", "old")
        val f = files()
        val token = f.delete("a.txt").done().token!!
        put("a.txt", "new")
        assertTrue(f.putBack(token) is FileAnswer.No)
        assertEquals("new", File(root, "a.txt").readText()); assertEquals(1, f.trashed().size)
    }

    @Test fun `emptying the trash is the end of it and of its unsaved words only`() {
        put("a.txt", "a"); put("b.txt", "b"); put("keep.txt", "k")
        drafts.words("a.txt", "x"); drafts.words("b.txt", "y"); drafts.words("keep.txt", "z")
        val f = files()
        f.delete("a.txt"); f.delete("b.txt")
        put("b.txt", "new"); drafts.words("b.txt", "of the new one")
        f.emptyTrash()
        assertTrue(f.trashed().isEmpty())
        assertEquals(setOf("b.txt", "keep.txt"), drafts.paths())
        assertEquals("new", File(root, "b.txt").readText())
    }

    @Test fun `the newest is first and what is a week old goes by itself`() {
        put("a.txt", "a"); put("b.txt", "b")
        val f = files()
        f.delete("a.txt"); now += 10; f.delete("b.txt")
        assertEquals(listOf("b.txt", "a.txt"), f.trashed().map { it.path })
        now += 7L * 24 * 3600 * 1000
        assertEquals(listOf("b.txt"), f.trashed().map { it.path })
    }

    @Test fun `something too big for the trash stays until it is deleted for good`() {
        put("big.bin", "x".repeat(50)); drafts.words("big.bin", "w")
        val f = files(most = 10)
        assertTrue((f.delete("big.bin") as FileAnswer.No).tooBig)
        assertTrue(File(root, "big.bin").exists())
        assertTrue(f.deleteForGood("big.bin") is FileAnswer.Done)
        assertFalse(File(root, "big.bin").exists()); assertTrue(drafts.paths().isEmpty())
    }

    @Test fun `git's own folder can't be touched by name or through a link`() {
        put(".git/config", "c"); put("sub/.git/config", "c"); put("a.txt", "a")
        Files.createSymbolicLink(File(root, "door").toPath(), File(root, ".git").toPath())
        val f = files()
        for (p in listOf(".git", ".git/config", ".GIT/config", "sub/.git", "door/config")) {
            assertTrue(p, f.delete(p) is FileAnswer.No); assertTrue(p, f.deleteForGood(p) is FileAnswer.No); assertTrue(p, f.rename(p, "x") is FileAnswer.No)
        }
        assertTrue(f.rename("a.txt", ".git") is FileAnswer.No)
        assertTrue(f.newFile("door", "hook") is FileAnswer.No)
        assertTrue(File(root, ".git/config").isFile && File(root, "sub/.git/config").isFile)
        // The link itself is only a link.
        assertTrue(f.delete("door") is FileAnswer.Done); assertTrue(File(root, ".git/config").isFile)
    }

    @Test fun `emptying the trash leaves what a link in it leads to`() {
        val out = File(base, "out").apply { mkdirs() }; File(out, "work").writeText("w")
        put("lib/a.txt", "a"); Files.createSymbolicLink(File(root, "lib/there").toPath(), out.toPath())
        val f = files(); f.delete("lib").done()
        Trash(File(base, "trash"), { now }, maxBytes = 1_000).let { t -> t.empty() }
        assertEquals("w", File(out, "work").readText())
        // The same for a whole folder that goes, as when a download is stopped.
        put("clone/a.txt", "a"); Files.createSymbolicLink(File(root, "clone/there").toPath(), out.toPath())
        assertTrue(Trash.gone(File(root, "clone"))); assertFalse(File(root, "clone").exists())
        assertEquals("w", File(out, "work").readText())
        assertTrue("nothing there is fine too", Trash.gone(File(root, "clone")))
    }

    @Test fun `a name the editor or Git couldn't have is refused`() {
        put("a.txt", "a"); val f = files()
        for (n in listOf("a\\b.txt", "a\nb", "tab\there")) { assertTrue(f.newFile("", n) is FileAnswer.No); assertTrue(f.newFolder("", n) is FileAnswer.No); assertTrue(f.rename("a.txt", n) is FileAnswer.No) }
        assertEquals(listOf("a.txt"), root.list()!!.toList())
    }

    @Test fun `a link that leads out of the project is not followed`() {
        val out = File(base, "out").apply { mkdirs() }; File(out, "secret").writeText("s")
        Files.createSymbolicLink(File(root, "away").toPath(), out.toPath())
        val f = files()
        assertTrue(f.delete("away/secret") is FileAnswer.No); assertTrue(f.newFile("away", "x") is FileAnswer.No)
        assertEquals(listOf("secret"), out.list()!!.toList())
        assertTrue(f.delete("away").let { it is FileAnswer.Done }); assertTrue(File(out, "secret").isFile)
        assertTrue(f.delete("nothing").words().contains("nothing"))
    }
}
