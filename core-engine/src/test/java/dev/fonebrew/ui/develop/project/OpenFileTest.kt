// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop.project

import dev.fonebrew.data.project.FileDraftJournal
import dev.fonebrew.data.project.PrivateProjectWorkspace
import dev.fonebrew.domain.project.DocumentSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OpenFileTest {
    private val base = Files.createTempDirectory("open").toFile()
    private val root = File(base, "p").apply { mkdirs() }
    private val ws = PrivateProjectWorkspace("p", root)
    private val drafts = FileDraftJournal(File(base, "d"))
    private fun open() = OpenFile(FileSpot("a.txt", 0, 0, 0), DocumentSession.open(ws, "a.txt", drafts))
    private val OpenFile.session get() = (opened as DocumentSession.Companion.Opened.Ok).session

    /** Someone writes and Android closes the app before they save. */
    private fun leaveWords() {
        File(root, "a.txt").writeText("one")
        open().let { it.session.setText("one two"); it.keep(1) }
    }

    @Test fun `coming back to a file finds it as it was left, and undo takes the words out`() {
        leaveWords()
        val f = open().apply { resume() }
        assertEquals("one two", f.session.text)
        assertNull(f.recovered); assertTrue(f.unsaved); assertTrue(f.wordsPutBack)
        assertTrue(f.session.undo()); assertEquals("one", f.session.text)
    }

    @Test fun `words that belong to another version of the file wait for an answer`() {
        leaveWords()
        File(root, "a.txt").writeText("changed since")
        val f = open().apply { resume() }
        assertEquals("changed since", f.session.text)
        assertNotNull(f.recovered); assertTrue(f.unsaved)
    }

    @Test fun `looking at a file without answering does not clear the words that wait`() {
        leaveWords()
        open().keep(2)
        assertEquals("one two", drafts.get("a.txt")!!.text)
        open().let { it.recovered = null; it.keep(3) }
        assertNull(drafts.get("a.txt"))
        assertFalse(open().unsaved)
    }

    @Test fun `old words put back on a file that has changed don't write over what is there now`() {
        leaveWords()
        File(root, "a.txt").writeText("changed since")
        val s = open().let { it.session.adoptDraft(it.recovered!!); it.session }
        assertTrue(s.save() is dev.fonebrew.domain.project.SaveOutcome.Conflict)
        assertEquals("changed since", File(root, "a.txt").readText())
        assertTrue(s.saveOverExternal() is dev.fonebrew.domain.project.SaveOutcome.Saved); assertEquals("one two", File(root, "a.txt").readText())
    }

    @Test fun `it says so when there was no room to keep the words`() {
        File(root, "a.txt").writeText("one")
        val full = FileDraftJournal(File(base, "nowhere").apply { writeText("a file stands where the folder should be") })
        val f = OpenFile(FileSpot("a.txt", 0, 0, 0), DocumentSession.open(ws, "a.txt", full))
        f.session.setText("one two"); f.keep(1)
        assertTrue(f.notKept); assertTrue(f.unsaved)
    }
}
