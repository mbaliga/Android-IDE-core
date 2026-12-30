package dev.fonebrew.domain.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The two stores describe one app, and neither promises a yes that a setting can take away. */
class StoreTextTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "core-engine").isDirectory }
    private val listing = File(root, "docs/play/store-listing.md").readText()
    private val play = listing.substringAfter("## Full description").substringAfter("```\n").substringBefore("```").trim()
    private val meta = File(root, "fastlane/metadata/android/en-US")
    private val fdroid = File(meta, "full_description.txt").readText().trim()
    private fun lineOf(name: String) = listing.lineSequence().first { it.startsWith("- **$name**") }.substringAfter('`').substringBeforeLast('`')

    @Test fun bothDescribeTheSameApp() {
        assertEquals(play.substringBeforeLast("\n\n"), fdroid.substringBeforeLast("\n\n"))
        assertEquals(lineOf("Short description"), File(meta, "short_description.txt").readText().trim())
    }

    @Test fun theyFitTheStores() {
        assertTrue(play.length <= 4000 && fdroid.length <= 4000)
        assertTrue(lineOf("Short description").length <= 80)
        assertTrue(lineOf("Title").length <= 30)
    }

    @Test fun neitherPromisesMoreThanEverySettingKeeps() {
        for (text in listOf(play, fdroid)) {
            assertFalse("the agent can be let change code without a yes", Regex("only (after|what) you approve", RegexOption.IGNORE_CASE).containsMatchIn(text))
            assertFalse("a copy leaves keys, models and projects out", text.contains("Export everything", ignoreCase = true))
            assertTrue(text.contains("without asking"))
            assertTrue("Python and compilers come from another app", text.contains("Termux, a separate free app"))
        }
    }
}
