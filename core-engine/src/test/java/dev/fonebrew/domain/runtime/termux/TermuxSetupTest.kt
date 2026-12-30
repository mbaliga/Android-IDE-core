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
        assertEquals("pkg install -y python python-pip", TermuxSetup.lineFor("python3 -m unittest"))
        assertEquals("pkg install -y nodejs-lts npm", TermuxSetup.lineFor("npm test"))
        assertEquals("pkg install -y openjdk-17", TermuxSetup.lineFor("./gradlew test"))
        assertEquals("pkg install -y nodejs-lts npm python python-pip && pip install pytest", TermuxSetup.lineFor("CI=1 npm run build && python -m pytest -q"))
        assertNull(TermuxSetup.lineFor("sh test.sh"))
        assertNull(TermuxSetup.lineFor(""))
    }

    @Test fun everyPresetHasItsLine() {
        for (manifest in listOf("gradlew", "package.json", "pyproject.toml", "Cargo.toml", "go.mod", "Makefile")) {
            val command = dev.fonebrew.domain.execution.RunCommandPresets.detect(listOf(manifest))!!
            assertTrue(command, TermuxSetup.lineFor(command)!!.startsWith("pkg install -y "))
        }
        assertEquals("pkg install -y python python-pip && pip install pytest", TermuxSetup.lineFor(dev.fonebrew.domain.execution.RunCommandPresets.detect(listOf("pyproject.toml"))!!))
    }
}
