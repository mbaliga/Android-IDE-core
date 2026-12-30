package dev.fonebrew.data.project

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProjectRegistryTest {
    private fun root() = Files.createTempDirectory("reg").toFile().also { it.deleteOnExit() }

    @Test fun `reserved directory names are generated slugs never paths and survive hostile names`() {
        val r = ProjectRegistry(root())
        for (n in listOf("../../etc", "a/b", "Ünï cödé", "   ", "x".repeat(500), ".git")) {
            val p = r.reserve(n, null)
            assertFalse(p.dirName, p.dirName.contains('/') || p.dirName.contains(".."))
            assertTrue(r.directoryOf(p).canonicalPath.startsWith(File(r.directoryOf(p).parentFile.parentFile, "trees").canonicalPath))
        }
    }

    @Test fun `commit persists across instances and remove deletes the tree`() {
        val dir = root()
        val r = ProjectRegistry(dir)
        val p = r.reserve("My App", "https://h.test/o/app.git")
        r.directoryOf(p).also { it.mkdirs(); File(it, "f").writeText("x") }
        r.commit(p)
        val again = ProjectRegistry(dir)
        assertEquals(listOf("My App"), again.projects.value.map { it.name })
        assertEquals("https://h.test/o/app.git", again.find(p.id)!!.remoteUrl)
        again.remove(p.id)
        assertFalse(again.directoryOf(p).exists())
        assertNull(ProjectRegistry(dir).find(p.id))
    }

    private fun ProjectRegistry.add(name: String, url: String? = null) = reserve(name, url).also { File(directoryOf(it), ".git").mkdirs(); File(directoryOf(it), "f").writeText("x"); commit(it) }
    private fun File.damaged() = list()!!.filter { it.startsWith("projects.damaged") }

    @Test fun `a list that cannot be read is put aside and made again from the one before and the folders`() {
        val dir = root()
        val r = ProjectRegistry(dir)
        val one = r.add("My App"); val gone = r.add("Gone"); r.remove(gone.id); val last = r.add("The last", "https://h.test/o/shop.git")
        File(r.directoryOf(last), ".git/config").writeText("[remote \"origin\"]\n\turl = https://h.test/o/shop.git\n")
        File(dir, "drafts/${last.id}").mkdirs()
        File(dir, "projects.json").writeText("")
        // What was being saved when the phone died. The one before doesn't know the last project yet.
        val again = ProjectRegistry(dir)
        assertEquals(one, again.find(one.id))
        assertEquals(setOf("My App", "shop"), again.projects.value.map { it.name }.toSet())
        assertEquals("its drafts are still its own", last.dirName, again.find(last.id)!!.dirName)
        assertEquals(1, dir.damaged().size)
        assertEquals(again.projects.value, ProjectRegistry(dir).projects.value)
        again.add("Another")
        assertEquals(3, ProjectRegistry(dir).projects.value.size)
    }

    @Test fun `with no list left at all the folders still say which projects there are`() {
        val dir = root()
        ProjectRegistry(dir).add("Garden bot")
        File(dir, "projects.before.json").delete(); File(dir, "projects.json").writeText("[{\"name\":")
        assertEquals(listOf("garden-bot"), ProjectRegistry(dir).projects.value.map { it.name })
        assertEquals("[{\"name\":", File(dir, dir.damaged().single()).readText())
    }

    @Test fun `one damaged entry costs nothing and a phone that died between two files is fine`() {
        val dir = root()
        val r = ProjectRegistry(dir); val a = r.add("A"); val b = r.add("B")
        File(dir, "projects.json").writeText(File(dir, "projects.json").readText().replace(b.id, ""))
        assertEquals(setOf(a.dirName, b.dirName), ProjectRegistry(dir).projects.value.map { it.dirName }.toSet())
        File(dir, "projects.json").delete()
        assertEquals(setOf(a.dirName, b.dirName), ProjectRegistry(dir).projects.value.map { it.dirName }.toSet())
        assertEquals(1, dir.damaged().size)
    }

    @Test fun `a folder nobody listed is left alone while the list is fine`() {
        val dir = root()
        val r = ProjectRegistry(dir); r.add("A"); File(dir, "trees/half-a-clone").mkdirs(); File(dir, "trees/half-a-clone/x").writeText("x")
        assertEquals(1, ProjectRegistry(dir).projects.value.size)
    }

    @Test fun `half a clone is found again, and nothing else is taken for one`() {
        val dir = root(); val r = ProjectRegistry(dir); val a = r.add("A")
        File(dir, "trees/b-123456.fonebrew-clone-1f/.git").mkdirs()
        assertEquals(listOf("b-123456.fonebrew-clone-1f"), r.leftovers().map { it.name })
        r.clear(r.leftovers())
        assertEquals(listOf(a.dirName), File(dir, "trees").list()!!.toList())
    }

    @Test fun `a project counts as half made until all of it is there, and a whole one is never cleaned away`() {
        val dir = root(); val r = ProjectRegistry(dir)
        val p = r.reserve("Shop", "https://h.test/o/shop.git"); val half = r.makingOf(p)
        File(half, ".git").mkdirs(); File(half, "f").writeText("x")
        // The app is closed here, while the projects inside it are still on their way.
        val again = ProjectRegistry(dir)
        assertEquals(listOf(half), again.leftovers()); assertTrue(again.projects.value.isEmpty())
        r.finish(p)
        val whole = ProjectRegistry(dir)
        assertEquals(p, whole.find(p.id)); assertEquals("x", File(whole.directoryOf(p), "f").readText())
        assertTrue(whole.leftovers().isEmpty()); assertFalse(half.exists())
    }

    @Test fun `a list made again from the folders takes no half of one, and what is listed is no leftover`() {
        val dir = root(); val r = ProjectRegistry(dir); val a = r.add("A"); val half = r.makingOf(r.reserve("B", null))
        half.mkdirs(); File(half, "f").writeText("x"); File(dir, "projects.json").writeText("")
        val again = ProjectRegistry(dir)
        assertEquals(listOf(a.dirName), again.projects.value.map { it.dirName }); assertEquals(listOf(half), again.leftovers())
        // One that got on the list in an earlier version of the app stays a project.
        again.commit(a.copy(id = "old", dirName = half.name))
        assertTrue(again.leftovers().isEmpty())
    }

    @Test fun `a project that cannot be finished stays half made and nothing else is touched`() {
        val dir = root(); val r = ProjectRegistry(dir); val p = r.reserve("Shop", null)
        r.makingOf(p).mkdirs(); File(r.directoryOf(p), "mine").mkdirs()
        try { r.finish(p); fail() } catch (_: java.io.IOException) {}
        assertTrue(File(r.directoryOf(p), "mine").isDirectory && r.makingOf(p).isDirectory && r.projects.value.isEmpty())
        // The list can't be written, so the folder goes back to where it is found again.
        r.directoryOf(p).deleteRecursively(); File(dir, "projects.json.tmp").mkdirs()
        try { r.finish(p); fail() } catch (_: java.io.IOException) {}
        assertEquals(listOf(r.makingOf(p)), r.leftovers()); assertFalse(r.directoryOf(p).exists())
    }

    @Test fun `a corrupt registry file with no project is an empty list not a crash and credentials in a url are refused`() {
        val dir = root(); File(dir, "projects.json").writeText("{not json")
        val r = ProjectRegistry(dir)
        assertTrue(r.projects.value.isEmpty())
        try { r.reserve("x", "https://user:tok@h.test/o/r.git"); fail() } catch (_: IllegalArgumentException) {}
        r.reserve("ok", "ssh://git@h.test/o/r.git")
        assertEquals("r", ProjectRegistry.nameFromUrl("https://h.test/o/r.git/"))
        assertEquals("r", ProjectRegistry.nameFromUrl("git@h.test:o/r.git"))
    }

    @Test fun `entries with a path like dirName in the file are ignored on load`() {
        val dir = root()
        File(dir, "projects.json").writeText("""[{"id":"1","name":"evil","dir":"../../x"},{"id":"2","name":"good","dir":"good-abc123"}]""")
        assertEquals(listOf("good"), ProjectRegistry(dir).projects.value.map { it.name })
    }

    @Test fun `the address a Git host gives for SSH is taken and one that holds a sign-in isn't`() {
        for (ok in listOf("git@github.com:you/repo.git", "ssh://git@h.test/o/r.git", "git@h.test:r.git", "https://h.test/o/r.git", "https://h.test/@you/r", null)) ProjectRegistry.checkAddress(ok)
        for (no in listOf("https://tok@h.test/o/r.git", "HTTPS://user:tok@h.test/o/r", "ssh://git:pw@h.test/o/r.git", "user:tok@h.test/o/r.git", "tok@h.test/o/r.git"))
            try { ProjectRegistry.checkAddress(no); fail(no) } catch (_: IllegalArgumentException) {}
    }
}
