// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.project

import dev.fonebrew.domain.project.Draft
import dev.fonebrew.domain.project.ProjectPart
import dev.fonebrew.domain.project.ProjectPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProjectPlaceStoreTest {
    private val dir: File = Files.createTempDirectory("place").toFile()

    @Test fun `the place is found again by a new store and forgotten when told`() {
        val f = File(dir, "projects/place.json")
        assertNull(ProjectPlaceStore(f).load())
        val at = ProjectPlace("p", ProjectPart.BRANCHES, "a", "a/b.txt")
        ProjectPlaceStore(f).save(at)
        assertEquals(at, ProjectPlaceStore(f).load())
        ProjectPlaceStore(f).save(null)
        assertNull(ProjectPlaceStore(f).load())
    }

    @Test fun `two projects with a file of the same name keep two drafts`() {
        val one = FileDraftJournal(File(dir, "d/one"), File(dir, "d")); val two = FileDraftJournal(File(dir, "d/two"), File(dir, "d"))
        one.put(Draft("README.md", "r1", "first", 1)); two.put(Draft("README.md", "r2", "second", 2))
        assertEquals("first", one.get("README.md")!!.text)
        assertEquals("second", two.get("README.md")!!.text)
        assertEquals(setOf("README.md"), one.paths())
        one.clear("README.md")
        assertNull(one.get("README.md")); assertEquals("second", two.get("README.md")!!.text)
    }

    @Test fun `a draft from before projects had their own folders goes to the project it was written in`() {
        val shared = FileDraftJournal(File(dir, "d")); shared.put(Draft("a.txt", "r1", "old words", 1))
        val other = FileDraftJournal(File(dir, "d/two"), File(dir, "d")) { it.baseRevision == "r2" }
        assertNull(other.get("a.txt")); other.clear("a.txt")
        val mine = FileDraftJournal(File(dir, "d/one"), File(dir, "d")) { it.baseRevision == "r1" }
        assertEquals("old words", mine.get("a.txt")!!.text)
        assertNull("it has moved", shared.get("a.txt"))
        assertEquals("old words", mine.get("a.txt")!!.text)
        mine.clear("a.txt"); assertNull(mine.get("a.txt"))
    }
}
