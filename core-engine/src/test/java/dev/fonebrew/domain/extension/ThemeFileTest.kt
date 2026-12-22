// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.extension

import dev.fonebrew.data.InstalledThemes
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ThemeFileTest {
    private val sea = """"colors":{"background":"#06131A","surface":"#0D1E27","field":"#152A35","outline":"#24404E","line":"#1B3440","text":"#EAF6FB","quiet":"#9DB8C4"}"""
    private fun doc(theme: String, id: String = "org.example.sea", name: String = "Sea", version: String = "1.0.0") =
        """{"format":"fonebrew-extension","formatVersion":1,"id":"$id","name":"$name","version":"$version","kind":"theme","author":"Ada","license":"CC0-1.0",
           "capabilities":["appearance.write"],"theme":$theme}"""
    private fun open(s: String) = ThemeFile.open(s.toByteArray())
    private fun good(s: String) = open(s).let { it as? ThemeFile.Outcome.Good ?: throw AssertionError("$it") }
    private fun reasons(s: String) = (open(s) as ThemeFile.Outcome.Refused).reasons

    @Test fun `a theme with its own grounds is read and applied whole`() {
        val p = good(doc("""{"mode":"DARK","accent":"#2DD4BF","texture":0.2,$sea}""")).pack
        assertEquals("#06131A,#0D1E27,#152A35,#24404E,#1B3440,#EAF6FB,#9DB8C4", p.toApply().colors)
        assertEquals(p.colors, ThemeColors.decode(p.toApply().colors))
        assertTrue(p.isActive("DARK", "#2dd4bf", 0.2f, "", p.toApply().colors))
        assertTrue(!p.isActive("DARK", "#2DD4BF", 0.2f, ""))
        assertNull(ThemeColors.decode("#06131A,red"))
    }

    @Test fun `words that can't be read are refused with the number`() {
        val r = reasons(doc("""{"mode":"DARK","accent":"#2DD4BF","texture":0,${sea.replace("#9DB8C4", "#4A5A62")}}"""))
        assertTrue("$r", r.any { it.matches(Regex("""Quiet text is too faint on the background: \d\.\d to 1, and it needs 4\.5\.""")) })
    }

    @Test fun `a ground that hides what the app says is refused, whichever way`() {
        val teal = sea.replace("#06131A", "#1D6F86").replace("#EAF6FB", "#FFFFFF").replace("#9DB8C4", "#FFFFFF")
        assertTrue(reasons(doc("""{"mode":"DARK","accent":"#FFFFFF","texture":0,$teal}""")).any { it.startsWith("The color for “in the cloud” is too faint") || it.startsWith("The color for a mistake is too faint") })
        // A light ground under the dark mode's colours.
        val white = sea.replace("#06131A", "#FFFFFF").replace("#0D1E27", "#FFFFFF").replace("#152A35", "#FFFFFF").replace("#EAF6FB", "#000000").replace("#9DB8C4", "#333333")
        assertTrue(reasons(doc("""{"mode":"DARK","accent":"#111111","texture":0,$white}""")).any { "“on this phone”" in it })
        assertTrue(good(doc("""{"mode":"LIGHT","accent":"#111111","texture":0,$white}""")).pack.mode == "LIGHT")
    }

    @Test fun `a second color that swallows the words is refused without any grounds of its own`() {
        assertTrue(reasons(doc("""{"mode":"LIGHT","accent":"#000000","texture":0,"gradient":"#0000FF"}""")).any { "Quiet text" in it })
    }

    @Test fun `grounds come all together and for one mode`() {
        val r = reasons(doc("""{"mode":"SYSTEM","accent":"#2DD4BF","texture":0,"colors":{"background":"#000000"}}"""))
        assertTrue(r.any { "theme.colors.surface" in it } && r.any { "LIGHT or DARK" in it })
    }

    @Test fun `files that aren't themes are turned away before they cost anything`() {
        assertEquals(listOf("The file is too large for a theme."), (ThemeFile.open(ByteArray(70_000)) as ThemeFile.Outcome.Refused).reasons)
        assertEquals(listOf("This isn't a theme file."), reasons("PK\u0003\u0004"))
        assertEquals(listOf("This isn't a theme file."), reasons("{\"a\":" + "[".repeat(30_000)))
        assertEquals(listOf("This isn't a theme file."), (ThemeFile.open(byteArrayOf('{'.code.toByte(), -1, -2)) as ThemeFile.Outcome.Refused).reasons)
        assertEquals(listOf("The file is damaged or isn't a theme."), reasons("{\"a\": \"[[[[[[[[[[[[\", oops"))
        assertTrue(reasons(doc("""{"mode":"DARK","accent":"#2DD4BF","texture":0}""", id = "dev.fonebrew.theme.ember")).single().startsWith("Its id starts with dev.fonebrew."))
        assertTrue(reasons(doc("""{"mode":"DARK","accent":"#2DD4BF","texture":0}""", name = "Sea\u202Egpj")).single().startsWith("Its words hold"))
        assertTrue(reasons(doc("{}").replace("\"theme\",\"author\"", "\"script\",\"author\"")).any { "script" in it })
    }

    @Test fun `every theme that ships passes, but for its reserved id`() {
        val dir = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "core-engine/src/main/assets/extensions/themes") }.first { it.isDirectory }
        for (f in dir.listFiles()!!) assertEquals(f.name, emptyList<String>(), ThemeCheck.problems((ThemePack.parse(f.readText()) as ThemePack.Result.Success).pack))
    }

    @Test fun `the example in the format's own page is let in`() {
        val f = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/format/example.theme.json") }.first { it.isFile }
        assertEquals("Sea", (ThemeFile.open(f.readBytes()) as ThemeFile.Outcome.Good).pack.manifest.name)
        val colours = File(f.parentFile, "theme.md").readText()
        for (hex in ThemeCheck.SAYS.values.flatten().map { it.second } + ThemeCheck.CONTROL_EDGE.values) assertTrue(hex, "`$hex`" in colours)
    }

    @Test fun `a saved look comes back as the same look`() {
        val colors = ThemeColors("#06131a", "#0D1E27", "#152A35", "#24404E", "#1B3440", "#EAF6FB", "#9DB8C4")
        val p = good(ThemeFile.write(" Büro 7 ", "", "DARK", "#2dd4bf", 0.333f, "#4DA3FF", colors)).pack
        assertEquals(ThemePack.Apply("DARK", "#2DD4BF", 0.33f, "#4DA3FF", colors.encode()), p.toApply())
        assertEquals("theme.mine.b-ro-7", p.manifest.id)
        assertEquals("theme.mine.t-7up", "theme.mine." + ThemeFile.slug("7up"))
        assertEquals("theme", ThemeFile.slug("海"))
        assertNull(good(ThemeFile.write("x", "", "SYSTEM", "#8E7BFF", 0f, "", null)).pack.gradient)
    }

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
