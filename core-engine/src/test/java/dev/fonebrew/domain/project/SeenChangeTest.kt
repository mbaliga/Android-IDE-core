// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.Change
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeenChangeTest {
    private fun status(upstream: String? = "origin/main", ahead: Int = 0, vararg files: FileState) = ProjectStatus("main", "abc", upstream, ahead, 0, files.toList(), null)

    @Test fun `new files nobody committed are named before a project is deleted`() {
        val new = arrayOf(FileState("a.kt", null, Change.UNTRACKED), FileState("b.kt", null, Change.UNTRACKED))
        val said = OnlyHere.say(false, status(files = new))
        assertTrue(said, "2 new files were never committed." in said && "only here" in said)
        assertEquals("2 new files", OnlyHere.short(status(files = new)))
        assertEquals("changes not committed, 1 new file", OnlyHere.short(status(files = arrayOf(new[0], FileState("c", null, Change.MODIFIED)))))
        assertNull(OnlyHere.short(status()))
        assertTrue("1 commit on main isn't pushed." in OnlyHere.say(false, status(ahead = 1)))
        assertTrue("only the open branch was looked at, and that is said each time", listOf(status(), status(ahead = 1), status(files = new)).all { "Other branches" in OnlyHere.say(false, it) })
        OnlyHere.say(false, status(upstream = null).copy(notThere = true)).let { assertFalse("never pushed" in it); assertTrue("isn't at your Git host any more" in it) }
        assertTrue("The branch main was never pushed." in OnlyHere.say(false, status(upstream = null)))
        assertTrue(OnlyHere.say(false, status()).startsWith("What you pushed is still at your Git host."))
        assertEquals("It was never pushed, so this is the only copy.", OnlyHere.say(true, status()))
    }

    @Test fun `a change shows its lines, and says why when it has none`() {
        val seen = SeenChange.of("a.txt", "one\ntwo\n".toByteArray(), "one\nthree\n".toByteArray()) as SeenChange.Lines
        assertEquals(1, seen.change.stat.added); assertEquals(1, seen.change.stat.removed)
        assertTrue(SeenChange.of("a.txt", null, "new\n".toByteArray()) is SeenChange.Lines)
        assertTrue(SeenChange.of("a.txt", "old\n".toByteArray(), null) is SeenChange.Lines)
        fun why(was: ByteArray?, now: ByteArray?) = (SeenChange.of("a", was, now) as SeenChange.NoLines).why
        assertTrue("isn't text" in why(null, byteArrayOf(1, 0, 2)))
        assertTrue("too big" in why(null, ByteArray(ProjectGit.MOST_SHOWN + 1) { 65 }))
        assertTrue("nothing in it" in why(null, ByteArray(0)))
        assertTrue("marked" in why("x".toByteArray(), "x".toByteArray()))
    }
}
