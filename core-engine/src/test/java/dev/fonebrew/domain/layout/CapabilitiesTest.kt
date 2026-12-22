package dev.fonebrew.domain.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CapabilitiesTest {
    private val all = Capabilities.rows(usbFlashing = true)
    private val main = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "core-engine/src/main/java/dev/fonebrew") }.first { it.isDirectory }

    /** Files that hold [words], other than the one that declares it. */
    private fun users(words: String, declaredIn: String) =
        main.walkTopDown().filter { it.extension == "kt" && it.name != declaredIn && words in it.readText() }.map { it.name }.toList()

    @Test fun `nothing claims to have been tried on a phone`() = assertTrue(all.none { it.evidence == Evidence.ON_A_PHONE })

    @Test fun `every row says something and no two have one name`() {
        assertTrue(all.all { it.name.isNotBlank() && it.note.isNotBlank() })
        assertEquals(all.size, all.map { it.name }.toSet().size)
    }

    @Test fun `what is here says where it runs and what isn't doesn't`() =
        all.forEach { assertEquals(it.name, it.evidence == Evidence.NOT_HERE, it.where == null) }

    @Test fun `an edition that can't write to a board doesn't say it can`() {
        assertEquals(all.size - 1, Capabilities.rows(usbFlashing = false).size)
        assertTrue(Capabilities.rows(usbFlashing = false).none { "Arduino" in it.name })
    }

    @Test fun `the words are plain`() = all.forEach { r ->
        val words = "${r.name} ${r.note} ${r.where} ${r.evidence.label}"
        listOf("Backlog", "JVM", "vectors", "wired", "—", "–").forEach { assertTrue("${r.name}: $it", it !in words) }
    }

    // When one of these gains a way in, this fails: move its row up and say what it needs.
    @Test fun `what is listed as not here has no way in`() {
        assertEquals(emptyList<String>(), users("withDeployer", "FlipperDeviceService.kt") + users("withUpdater", "FlipperDeviceService.kt"))
        assertEquals(emptyList<String>(), users("KindleSetupActivity", "KindleSetupActivity.kt"))
        assertTrue("the console is what the Flipper has", users("openConsole(", "FlipperDeviceService.kt").isNotEmpty())
    }
}
