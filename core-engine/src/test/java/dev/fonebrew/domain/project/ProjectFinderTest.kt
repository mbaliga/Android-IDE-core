package dev.fonebrew.domain.project

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectFinderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(rel: String, text: String = "") = File(tmp.root, rel).also { it.parentFile!!.mkdirs(); it.writeText(text) }
    private fun finder() = ProjectFinder(tmp.root).also { assertTrue(it.refresh()) }

    @Test fun `a few letters find the file, and what git ignores stays out`() {
        file("src/ui/ChatScreen.kt"); file("src/ui/ChatSheet.kt"); file("out/ChatScreen.class"); file(".gitignore", "out/\n")
        assertEquals("src/ui/ChatScreen.kt", finder().byName("chscr", 0).first().path)
        assertFalse(finder().byName("chat", 0).any { it.path.startsWith("out/") })
    }

    @Test fun `nothing typed offers what was opened here`() {
        file("a.kt"); file("b.kt")
        val f = finder()
        assertTrue(f.byName("", 0).isEmpty())
        f.opened("b.kt", 1)
        assertEquals(listOf("b.kt"), f.byName("", 2).map { it.path })
    }

    @Test fun `words are found with their line, and the last word says it is done`(): Unit = runBlocking {
        file("notes.md", "one\nthe scaffold tag\n"); file("other.md", "nothing here\n")
        val last = finder().byWords("scaffold").toList().last()
        assertTrue(last.done); assertNull(last.cut)
        val hit = last.files.single()
        assertEquals("notes.md", hit.path)
        assertEquals(2, hit.matches.single().line)
        assertEquals("scaffold", hit.matches.single().run { lineText.substring(startCol, endCol) })
    }

    @Test fun `one letter is not searched for`(): Unit = runBlocking {
        file("a.md", "a a a")
        assertTrue(finder().byWords("a").toList().isEmpty())
    }

    @Test fun `too many hits say so`(): Unit = runBlocking {
        repeat(30) { file("f$it.txt", "word\n".repeat(20)) }
        assertTrue(finder().byWords("word").toList().last().cut!!.contains("400"))
    }
}
