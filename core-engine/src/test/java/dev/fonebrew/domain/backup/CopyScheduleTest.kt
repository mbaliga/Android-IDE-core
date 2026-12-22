package dev.fonebrew.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CopyScheduleTest {
    private val hour = 60L * 60 * 1000
    private val on = CopiesKept(CopyEvery.DAY, folder = "content://folder", folderName = "Copies")
    private val utc = ZoneId.of("UTC")
    private val noon = 1_797_940_800_000 // 22 Dec 2026, 12:00 UTC

    @Test fun `nothing is due until it is turned on and has a folder`() {
        assertFalse(CopySchedule.due(CopiesKept(), noon))
        assertFalse(CopySchedule.due(CopiesKept(CopyEvery.DAY), noon))
        assertTrue(CopySchedule.due(on, noon))
    }

    @Test fun `a day or a week has to go by, give or take a few hours`() {
        val saved = CopySchedule.saved(on, "a", noon)
        assertFalse(CopySchedule.due(saved, noon + 18 * hour))
        assertTrue(CopySchedule.due(saved, noon + 22 * hour))
        assertFalse(CopySchedule.due(saved.copy(every = CopyEvery.WEEK), noon + 48 * hour))
        assertTrue(CopySchedule.due(saved.copy(every = CopyEvery.WEEK), noon + 7 * 24 * hour))
    }

    @Test fun `a clock set back doesn't stop them`() {
        assertTrue(CopySchedule.due(on.copy(lastAt = noon + 400 * 24 * hour), noon))
    }

    @Test fun `only its own older copies make way`() {
        val three = listOf("a", "b", "c").fold(on) { k, f -> CopySchedule.saved(k, f, noon) }
        assertEquals(listOf("c", "b", "a"), three.made)
        assertEquals(listOf("a"), CopySchedule.makesWay(three, "d"))
        assertEquals(listOf("d", "c", "b"), CopySchedule.saved(three, "d", noon).made)
        // Some folders hand back the same place for the same name: that one is new, not old.
        assertEquals(emptyList<String>(), CopySchedule.makesWay(three, "c"))
    }

    @Test fun `it says how the last one went`() {
        assertNull(CopySchedule.line(CopiesKept(), utc))
        assertEquals("None saved yet.", CopySchedule.line(on, utc))
        val saved = CopySchedule.saved(on, "a", noon)
        assertEquals("Last saved on 22 Dec at 12:00.", CopySchedule.line(saved, utc))
        val failed = CopySchedule.failed(saved, "that folder can't be reached any more. Choose it again.", noon + 24 * hour)
        assertEquals(
            "The try on 23 Dec at 12:00 didn't work: that folder can't be reached any more. Choose it again. Last saved on 22 Dec at 12:00.",
            CopySchedule.line(failed, utc),
        )
        assertTrue("a failed try leaves it due", CopySchedule.due(failed, noon + 24 * hour))
        assertNull(CopySchedule.saved(failed, "b", noon + 30 * hour).failure)
    }

    @Test fun `the file says when and that nobody asked`() {
        assertEquals("Fonebrew 2026-12-22, saved by itself.zip", CopySchedule.fileName(LocalDate.of(2026, 12, 22)))
    }
}
