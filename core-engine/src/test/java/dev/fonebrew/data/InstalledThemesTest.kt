// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.domain.extension.ThemeFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class InstalledThemesTest {
    private fun doc(theme: String, id: String = "org.example.sea", version: String = "1.0.0") =
        """{"format":"fonebrew-extension","formatVersion":1,"id":"$id","name":"Sea","version":"$version","kind":"theme","author":"Ada","license":"CC0-1.0",
           "capabilities":["appearance.write"],"theme":$theme}"""
    private fun good(s: String) = ThemeFile.open(s.toByteArray()) as ThemeFile.Outcome.Good

    @Test fun `adding, replacing and removing`() {
        val dir = Files.createTempDirectory("themes").toFile()
        val all = InstalledThemes(dir)
        all.add(good(doc("""{"mode":"DARK","accent":"#2DD4BF","texture":0}""")))
        all.add(good(doc("""{"mode":"DARK","accent":"#FF7A66","texture":0}""", version = "1.1.0")))
        assertEquals(listOf("1.1.0"), InstalledThemes(dir).themes.value.map { it.manifest.version })
        // One that was put there some other way and wouldn't have been let in.
        File(dir, "dev.fonebrew.x.theme.json").writeText(doc("""{"mode":"DARK","accent":"#2DD4BF","texture":0}""", id = "dev.fonebrew.x"))
        all.refresh()
        assertEquals(1, all.themes.value.size)
        all.remove("org.example.sea")
        assertTrue(all.themes.value.isEmpty())
        dir.deleteRecursively()
    }
}
