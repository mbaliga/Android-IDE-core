package dev.fonebrew.flavor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Closed Google libraries may be named in src/google only, which the foss build doesn't compile. */
class ClosedLibrariesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "core-engine").isDirectory }
    private val closed = Regex("""com\.google\.(android\.gms|mlkit|ai\.edge|firebase|android\.play)|com\.android\.billingclient""")

    @Test fun onlySrcGoogleNamesThem() {
        val sources = listOf("core-engine/src/main", "core-engine/src/full", "core-engine/src/foss", "core-engine/src/play", "sdengine/src/main", "textengine/src/main/java", "app/src/main", "watch-bridge/src/main")
            .map { File(root, it) }.filter { it.exists() }
            .flatMap { d -> d.walkTopDown().onEnter { it.name != "cpp" }.filter { it.isFile && it.extension in setOf("kt", "java", "xml") } }
        assertTrue("found ${sources.size} files", sources.size > 500)
        val naming = sources.filter { f ->
            f.readLines().map { it.trim() }.filterNot { it.startsWith("*") || it.startsWith("//") || it.startsWith("/*") }.any { closed.containsMatchIn(it) }
        }.map { it.relativeTo(root).path }
        assertEquals(emptyList<String>(), naming)
    }

    @Test fun mlKitIsGoneForGood() {
        assertTrue(!File(root, "gradle/libs.versions.toml").readText().contains("mlkit"))
        assertTrue(!File(root, "core-engine/build.gradle.kts").readText().contains("mlkit"))
    }
}
