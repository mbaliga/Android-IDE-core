package dev.fonebrew.domain.runtime.termux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TermuxSetupTest {
    @Test fun oneStepAtATime() {
        assertEquals(TermuxStep.INSTALL, TermuxSeen(false, false, false, false).step)
        assertEquals(TermuxStep.OTHER_BUILD, TermuxSeen(true, false, false, false).step)
        assertEquals(TermuxStep.PERMISSION, TermuxSeen(true, true, false, false).step)
        // It answered once and the permission was taken away since: that is what has to be put right.
        assertEquals(TermuxStep.PERMISSION, TermuxSeen(true, true, false, true).step)
        assertEquals(TermuxStep.ALLOW, TermuxSeen(true, true, true, false).step)
        assertEquals(TermuxStep.READY, TermuxSeen(true, true, true, true).step)
    }

    @Test fun theLineToPasteWorksOnAFileWithNoLastNewLine() {
        val home = Files.createTempDirectory("termux").toFile()
        val file = home.resolve(".termux/termux.properties").apply { parentFile.mkdirs(); writeText("# bell-character=vibrate") }
        val p = ProcessBuilder("sh", "-c", TermuxSetup.ALLOW).apply { environment()["HOME"] = home.path }.start()
        assertEquals(0, p.waitFor())
        assertTrue(file.readLines().contains("allow-external-apps=true"))
        assertTrue(file.readLines().contains("# bell-character=vibrate"))
        home.deleteRecursively()
    }

    @Test fun whatTheTestsNeed() {
        assertEquals("python", TermuxSetup.packageFor("python3 -m unittest"))
        assertEquals("nodejs-lts", TermuxSetup.packageFor("npm test"))
        assertNull(TermuxSetup.packageFor("sh test.sh"))
        assertNull(TermuxSetup.packageFor(""))
    }
}
