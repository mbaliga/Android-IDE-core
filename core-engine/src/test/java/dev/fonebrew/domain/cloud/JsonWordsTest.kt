// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cloud

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class JsonWordsTest {
    @Test fun `nothing said is nothing, not the word null`() {
        val o = JSONObject("""{"content":null,"said":"hi"}""")
        assertEquals("", o.words("content")); assertEquals("", o.words("missing")); assertEquals("hi", o.words("said"))
    }

    /** Android's own `optString` turns a JSON null into the text "null", which then stands in an answer. The one used in tests doesn't, so only the source can show it. */
    @Test fun `what a cloud service answers is never read with optString`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "core-engine").isDirectory }
        val dir = File(root, "core-engine/src/main/java/dev/fonebrew/inference")
        val found = dir.walkTopDown().filter { it.extension == "kt" }.flatMap { f -> f.readLines().filter { "optString(\"" in it }.map { f.name + ": " + it.trim() } }.toList()
        assertEquals(emptyList<String>(), found)
    }
}
