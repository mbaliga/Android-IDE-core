package dev.fonebrew.data.execution

import dev.fonebrew.domain.execution.RunJournalEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileRunJournalTest {
    private fun entry(h: String, finished: Long? = null) = RunJournalEntry(h, "req", "termux-local", "rt_$h", "job$h", 1, 2, 60, "g1", "dig", "make test", if (finished != null) "FAILED_SAFE" else null, null, if (finished != null) 3 else null, finished, "tail")

    @Test fun `round trips, survives a new instance, finds by token`() {
        val d = Files.createTempDirectory("rj").toFile()
        FileRunJournal(d).put(entry("h1"))
        val again = FileRunJournal(d)
        assertEquals(entry("h1"), again.get("h1")); assertEquals("h1", again.byToken("rt_h1")!!.handleId); assertNull(again.byToken("nope"))
        again.put(entry("h1", finished = System.currentTimeMillis())); assertEquals("FAILED_SAFE", FileRunJournal(d).get("h1")!!.finalState)
        again.remove("h1"); assertTrue(again.all().isEmpty())
    }

    @Test fun `corrupt, unknown-version and hostile files are ignored not fatal`() {
        val d = Files.createTempDirectory("rj").toFile()
        File(d, "bad.json").writeText("{not json"); File(d, "v9.json").writeText("""{"v":9}"""); File(d, "empty.json").writeText("")
        val j = FileRunJournal(d); j.put(entry("ok"))
        assertEquals(listOf("ok"), j.all().map { it.handleId })
        for (bad in listOf("../x", "a/b", "", "a b")) {
            assertNull(bad, j.get(bad))                                   // a lookup with a hostile id finds nothing
            try { j.put(entry(bad)); fail("stored <$bad>") } catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun `old finished entries are pruned when the journal is opened, running ones never`() {
        val d = Files.createTempDirectory("rj").toFile()
        val j = FileRunJournal(d, keepFinishedMs = 1000, clock = { 10_000 }); j.put(entry("old", finished = 1000)); j.put(entry("recent", finished = 9500)); j.put(entry("running"))
        val reopened = FileRunJournal(d, keepFinishedMs = 1000, clock = { 10_000 })
        assertEquals(setOf("recent", "running"), reopened.all().map { it.handleId }.toSet())
    }
}
