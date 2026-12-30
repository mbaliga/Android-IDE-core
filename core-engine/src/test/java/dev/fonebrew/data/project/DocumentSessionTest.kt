package dev.fonebrew.domain.project

import dev.fonebrew.data.project.FileDraftJournal
import dev.fonebrew.data.project.PrivateProjectWorkspace
import dev.fonebrew.domain.editor.buffer.RefusalReason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DocumentSessionTest {
    private lateinit var base: File
    private lateinit var root: File
    private lateinit var ws: PrivateProjectWorkspace
    private lateinit var journal: FileDraftJournal

    @Before fun setUp() {
        base = Files.createTempDirectory("doc").toFile().also { it.deleteOnExit() }
        root = File(base, "p"); ws = PrivateProjectWorkspace("p", root); journal = FileDraftJournal(File(base, "drafts"))
    }

    private fun open(path: String) = (DocumentSession.open(ws, path, journal) as DocumentSession.Companion.Opened.Ok)

    @Test fun `typing then save writes the bytes and a no-op round trip is byte exact for crlf and bom`() {
        val original = "﻿line1\r\nline2\r\n".toByteArray(Charsets.UTF_8)
        ws.write("a.txt", original)
        val s = open("a.txt").session
        assertEquals("UTF-8 (BOM)", s.encodingLabel)
        assertTrue(s.save() is SaveOutcome.Saved)
        assertArrayEquals(original, File(root, "a.txt").readBytes())
        s.setText(s.text + "line3\r\n")
        assertTrue(s.isDirty)
        assertTrue(s.save() is SaveOutcome.Saved)
        assertFalse(s.isDirty)
        assertEquals("﻿line1\r\nline2\r\nline3\r\n", String(File(root, "a.txt").readBytes(), Charsets.UTF_8))
    }

    @Test fun `setText is one minimal undoable transaction`() {
        ws.write("a.txt", "hello world".toByteArray())
        val s = open("a.txt").session
        s.setText("hello brave world")
        assertEquals("hello brave world", s.text)
        assertTrue(s.undo()); assertEquals("hello world", s.text); assertFalse(s.isDirty)
        assertTrue(s.redo()); assertEquals("hello brave world", s.text); assertTrue(s.isDirty)
        // emoji must not be split by the prefix/suffix trim
        s.setText("hello 😀 world"); assertEquals("hello 😀 world", s.text)
        s.setText("hello 😁 world"); assertEquals("hello 😁 world", s.text)
    }

    @Test fun `external change is detected - clean buffer may reload, dirty buffer must ask`() {
        ws.write("a.txt", "one\n".toByteArray())
        val s = open("a.txt").session
        assertEquals(ExternalState.Unchanged, s.checkExternal())
        File(root, "a.txt").writeText("two\n")   // e.g. `git checkout` or a terminal edit
        val st = s.checkExternal() as ExternalState.Changed
        assertFalse(st.bufferIsDirty)
        assertTrue(s.reloadFromDisk()); assertEquals("two\n", s.text); assertFalse(s.isDirty)
        s.setText("mine\n")
        File(root, "a.txt").writeText("three\n")
        assertTrue((s.checkExternal() as ExternalState.Changed).bufferIsDirty)
        File(root, "a.txt").delete()
        assertEquals(ExternalState.Deleted, s.checkExternal())
    }

    @Test fun `save after an external change conflicts writes nothing and the user picks reload or overwrite`() {
        ws.write("a.txt", "base\n".toByteArray())
        val s = open("a.txt").session
        s.setText("mine\n")
        File(root, "a.txt").writeText("theirs\n")
        val c = s.save()
        assertTrue(c is SaveOutcome.Conflict)
        assertEquals("theirs\n", File(root, "a.txt").readText())
        assertTrue(s.isDirty)
        // choice 1: keep mine
        assertTrue(s.saveOverExternal() is SaveOutcome.Saved)
        assertEquals("mine\n", File(root, "a.txt").readText())
        // choice 2 (other scenario): reload
        s.setText("mine2\n"); File(root, "a.txt").writeText("theirs2\n")
        assertTrue(s.save() is SaveOutcome.Conflict)
        assertTrue(s.reloadFromDisk()); assertEquals("theirs2\n", s.text); assertFalse(s.isDirty)
    }

    @Test fun `crash journal recovers unsaved text after a restart and is cleared by save`() {
        ws.write("a.txt", "saved\n".toByteArray())
        val s = open("a.txt").session
        s.setText("typed but never saved\n"); s.persistDraft(1000)
        // process dies; a brand new session opens the file
        val reopened = open("a.txt")
        val d = reopened.recovered!!
        assertEquals("typed but never saved\n", d.text)
        assertEquals("saved\n", reopened.session.text)         // never applied silently
        assertFalse(reopened.session.isDirty)
        reopened.session.adoptDraft(d)
        assertTrue(reopened.session.isDirty)
        assertTrue(reopened.session.save() is SaveOutcome.Saved)
        assertNull(open("a.txt").recovered)
        // a draft identical to disk is noise and is dropped
        val s2 = open("a.txt").session; s2.setText("x\n"); s2.persistDraft(1); s2.setText("typed but never saved\n"); s2.persistDraft(2)
        assertNull(open("a.txt").recovered)
    }

    @Test fun `new files are created on first save and refuse to clobber a file that appeared meanwhile`() {
        val o = open("new/dir/n.txt")
        assertEquals("", o.session.text)
        o.session.setText("hi")
        File(root, "new/dir").mkdirs(); File(root, "new/dir/n.txt").writeText("surprise")
        assertTrue(o.session.save() is SaveOutcome.Conflict)
        assertEquals("surprise", File(root, "new/dir/n.txt").readText())
        File(root, "new/dir/n.txt").delete()
        assertTrue(o.session.save() is SaveOutcome.Saved)
        assertEquals("hi", File(root, "new/dir/n.txt").readText())
    }

    @Test fun `agent hunks use the same path - applied only if the buffer still equals what the agent read`() {
        ws.write("a.txt", "a\nb\nc\n".toByteArray())
        val s = open("a.txt").session
        assertEquals(ApplyResult.Applied, s.applyApproved("a\nb\nc\n", "a\nB\nc\n"))
        assertTrue(s.isDirty); assertTrue(s.undo()); assertEquals("a\nb\nc\n", s.text)
        s.setText("a\nb\nc\nuser typed\n")
        assertEquals(ApplyResult.Stale, s.applyApproved("a\nb\nc\n", "a\nB\nc\n"))
        assertEquals("a\nb\nc\nuser typed\n", s.text)
    }

    @Test fun `binary and unrepresentable text are refused not corrupted`() {
        ws.write("bin.dat", byteArrayOf(1, 2, 0, 3))
        val r = DocumentSession.open(ws, "bin.dat", journal) as DocumentSession.Companion.Opened.Refused
        assertEquals(RefusalReason.BINARY, r.reason)
        ws.write("l1.txt", byteArrayOf(0x63, 0xE9.toByte(), 0x0A))   // invalid UTF-8 -> Latin-1 guess
        val s = open("l1.txt").session
        assertTrue(s.encodingIsGuess)
        s.setText("c€\n") // euro sign is not Latin-1
        val out = s.save()
        assertTrue(out is SaveOutcome.Unrepresentable)
        assertArrayEquals(byteArrayOf(0x63, 0xE9.toByte(), 0x0A), File(root, "l1.txt").readBytes())
    }

    @Test fun `typing is taken back a stretch at a time, not letter by letter`() {
        ws.write("a.txt", "one\n".toByteArray())
        val s = open("a.txt").session; var at = 1_000L
        for (t in listOf("one\nt", "one\ntw", "one\ntwo")) { s.setText(t, at); at += 100 }
        s.setText("one\ntwo\n", at); at += 100
        for (t in listOf("one\ntwo\n3", "one\ntwo\n34")) { s.setText(t, at); at += 100 }
        for (t in listOf("one\ntwo\n3", "one\ntwo\n")) { s.setText(t, at); at += 100 }
        s.undo(); assertEquals("one\ntwo\n34", s.text)
        s.undo(); assertEquals("one\ntwo\n", s.text)
        s.undo(); assertEquals("one\ntwo", s.text)
        s.undo(); assertEquals("one\n", s.text)
    }

    @Test fun `Enter in a file with Windows line ends writes one of those`() {
        ws.write("a.txt", "one\r\ntwo\r\n".toByteArray())
        val s = open("a.txt").session
        s.setText("one\n\r\ntwo\r\n", 1)
        assertEquals("one\r\n\r\ntwo\r\n", s.text)
    }
}
