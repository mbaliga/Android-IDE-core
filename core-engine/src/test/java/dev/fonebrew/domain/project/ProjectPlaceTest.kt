// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProjectPlaceTest {
    /** Only [ProjectWorkspace.stat] is asked here. */
    private class Tree(private val folders: Set<String>, private val files: Set<String>) : ProjectWorkspace {
        override val projectId = "p"
        override fun stat(path: String): WsEntry? = when (path) {
            in folders -> WsEntry(path, true, 0, 0)
            in files -> WsEntry(path, false, 1, 0)
            else -> null
        }
        override fun list(dir: String, includeGit: Boolean) = emptyList<WsEntry>()
        override fun read(path: String, maxBytes: Long): WsFile = error("not read")
        override fun revisionOf(path: String): String? = null
        override fun write(path: String, bytes: ByteArray, expectedRevision: String?, createOnly: Boolean): WsWrite = error("not written")
        override fun mkdirs(path: String) = Unit
        override fun rename(from: String, to: String, overwrite: Boolean) = Unit
        override fun delete(path: String, recursive: Boolean) = Unit
    }

    private val at = ProjectPlace("p", ProjectPart.CHANGES, "src/main", "src/main/App.kt")

    @Test fun `a place comes back as it was written`() {
        assertEquals(at, ProjectPlace.decode(at.encode()))
        assertEquals(ProjectPlace("p"), ProjectPlace.decode(ProjectPlace("p").encode()))
    }

    @Test fun `nothing outside a project is returned to and a damaged note is no place`() {
        for (bad in listOf("", "{", "[]", "{\"project\":\"\"}", "{\"project\":\"p\",\"folder\":\"../x\"}", "{\"project\":\"p\",\"file\":\"/etc/hosts\"}")) assertNull(bad, ProjectPlace.decode(bad))
        assertEquals(ProjectPart.FILES, ProjectPlace.decode("{\"project\":\"p\",\"part\":\"GONE\"}")!!.part)
    }

    @Test fun `what is still there is kept`() {
        val tree = Tree(setOf("src", "src/main"), setOf("src/main/App.kt"))
        assertEquals(at, at.stillThere(tree) { false })
    }

    @Test fun `a folder that has gone gives way to the nearest one above`() {
        assertEquals("src", at.stillThere(Tree(setOf("src"), emptySet())) { false }.folder)
        assertEquals("", at.stillThere(Tree(emptySet(), emptySet())) { false }.folder)
    }

    @Test fun `a file that has gone is let go unless words written in it were kept`() {
        val empty = Tree(emptySet(), emptySet())
        assertNull(at.stillThere(empty) { false }.file)
        assertEquals("src/main/App.kt", at.stillThere(empty) { it == "src/main/App.kt" }.file)
        assertNull("a folder now has that name", at.stillThere(Tree(setOf("src/main/App.kt"), emptySet())) { true }.file)
    }
}
