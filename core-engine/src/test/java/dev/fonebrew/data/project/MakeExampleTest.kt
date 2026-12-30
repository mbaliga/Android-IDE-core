// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.project

import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.project.ProjectGit
import dev.fonebrew.domain.runtime.recipes.FixtureSource
import dev.fonebrew.domain.runtime.recipes.RecipeCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MakeExampleTest {
    private val root: File = Files.createTempDirectory("example").toFile()
    private val registry = ProjectRegistry(root)
    @After fun tidy() { root.deleteRecursively() }
    private val git = ProjectGit(GitClient(JvmFileSystem(), { error("no network") }))
    private val recipe = RecipeCatalog.all.first()
    private fun folders() = File(root, "trees").list().orEmpty().toList()

    @Test fun `an example gets its place on the list once all of it is there`() = runBlocking<Unit> {
        val rec = makeExample(registry, git, recipe, FixtureSource { mapOf("src/main.txt" to "hello".toByteArray()) })
        assertEquals(listOf(rec), registry.projects.value); assertEquals(listOf(rec.dirName), folders())
        assertEquals("hello", File(registry.directoryOf(rec), "src/main.txt").readText()); assertTrue(File(registry.directoryOf(rec), ".git").isDirectory)
    }

    @Test fun `one that goes wrong leaves nothing behind`() = runBlocking<Unit> {
        val said = runCatching { makeExample(registry, git, recipe, FixtureSource { error("The phone is full") }) }.exceptionOrNull()
        assertEquals("The phone is full", said?.message)
        assertTrue(registry.projects.value.isEmpty()); assertTrue(folders().isEmpty()); assertTrue(registry.leftovers().isEmpty())
    }
}
