// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.execution.RunCommandPresets
import dev.fonebrew.domain.ide.ProjectScaffold
import dev.fonebrew.domain.runtime.recipes.FixtureSource
import dev.fonebrew.domain.runtime.recipes.RecipeCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProjectStartersTest {
    private val assets = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "core-engine/src/main/assets/recipes") }.first { it.isDirectory }
    private val starters = ProjectStarters(FixtureSource { name ->
        File(assets, name).let { d -> d.walkTopDown().filter { it.isFile }.associate { it.relativeTo(d).invariantSeparatorsPath to it.readBytes() } }
    })

    @Test fun `every starter has files with safe paths and a README with its name`() {
        ProjectStarters.ALL.forEach { s ->
            val files = starters.files(s.id, " Tide table ")
            assertTrue(s.id, files.getValue("README.md").decodeToString().startsWith("# Tide table\n"))
            files.keys.forEach { p -> assertEquals(p, WorkspacePaths.normalize(p)); assertFalse(p, WorkspacePaths.isInGit(p)) }
            assertTrue(s.id, s.title.isNotBlank() && s.line.isNotBlank())
        }
    }

    @Test fun `every example the app carries can be started from`() {
        RecipeCatalog.all.forEach { r ->
            assertTrue(r.id, ProjectStarters.ALL.any { it.id == r.id })
            assertTrue(r.id, starters.files(r.id, "x").size > 3)
        }
    }

    @Test fun `an unknown starter is an empty project rather than an error`() = assertEquals(setOf("README.md"), starters.files("gone", "x").keys)

    @Test fun `the readme names files that are really there`() {
        for ((id, path) in listOf("python" to "app.py", "typescript" to "src/greet.test.ts", "typescript" to "public/index.html", "c" to "tests/test_greet.c", "rust" to "Cargo.toml", "python" to "requirements.txt")) {
            assertTrue("$id $path", path in starters.files(id, "x"))
        }
        assertEquals("cargo test", RunCommandPresets.detect(starters.files("rust", "x").keys))
    }

    @Test fun `an android app can be made from any name`() {
        for (name in listOf("Tide", "Tom's \"best\" \$app <1>", "new", "9 lives", "नमस्ते", "!!!", "\\")) {
            val spec = ProjectStarters.androidSpec(name)
            assertEquals(name, emptyList<String>(), ProjectScaffold.validate(spec))
            assertTrue(spec.appName, spec.appName.none { it in "\"\$<>&'\\" })
            assertFalse(spec.packageId, spec.packageId.endsWith(".new"))
            assertTrue(starters.files("android", name).keys.any { it.endsWith("MainActivity.kt") })
        }
    }

    @Test fun `the android build asks for nothing the project doesn't have`() {
        val files = starters.files("android", "Tide")
        val build = files.getValue(".github/workflows/build.yml").decodeToString()
        assertFalse("there is no wrapper in it", "gradlew" in build || "gradlew" in files.getValue("README.md").decodeToString())
    }
}
