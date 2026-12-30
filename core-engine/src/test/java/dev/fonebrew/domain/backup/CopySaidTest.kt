package dev.fonebrew.domain.backup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CopySaidTest {
    @Test fun aProjectLeftOutIsNamed() {
        assertTrue(saidOfCopy(listOf("Garden")).contains("Your project Garden isn't in it."))
        assertTrue(saidOfCopy(listOf("Garden", "Shop", "Bot")).contains("Your projects Garden, Shop and Bot aren't in it."))
        assertTrue(saidOfCopy(List(9) { "p$it" }).contains("Your 9 projects aren't in it."))
        assertFalse(saidOfCopy(emptyList()).contains("project"))
        assertFalse(saidOfCopy(emptyList()).contains("everything"))
    }

    @Test fun whatIsLeftOutIsSaidBeforeAndAfter() {
        for (l in LeftOut.entries) {
            assertTrue(l.name, l.words in COPY_IS)
            if (l != LeftOut.PROJECTS) assertTrue(l.name, l.words in saidOfCopy(emptyList()))
        }
    }
}
