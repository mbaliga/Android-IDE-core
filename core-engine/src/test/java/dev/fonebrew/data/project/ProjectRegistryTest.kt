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

    @Test fun `a corrupt registry file is an empty list not a crash and credentials in a url are refused`() {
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
}
