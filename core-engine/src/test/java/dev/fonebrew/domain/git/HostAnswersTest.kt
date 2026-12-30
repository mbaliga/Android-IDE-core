// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.git

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** What a Git host leaves out, which on a phone turns into the word "null" when it is read carelessly. */
class HostAnswersTest {
    private fun host(name: String, email: String) = GitHost("h", "me/r", GitHostKind.GITHUB, "", owner = "me", repo = "r", branch = "main", authorName = name, authorEmail = email)

    @Test fun `a commit is signed with what is known, and otherwise left to the host`() {
        val known = JSONObject(GitContentsApi.putFile(host("Ada", "ada@x.test"), "f", "x", "m", null, "t").body!!)
        assertEquals("ada@x.test", known.getJSONObject("author").getString("email")); assertEquals("Ada", known.getJSONObject("committer").getString("name"))
        for (r in listOf(GitContentsApi.putFile(host("Ada", ""), "f", "x", "m", null, "t"), GitContentsApi.deleteFile(host("Ada", ""), "f", "m", "s", "t"), GitTreeApi.createCommit(host("", ""), "m", "a", "b", "t")))
            JSONObject(r.body!!).let { assertFalse(it.has("author")); assertFalse(it.has("committer")) }
    }

    // The JVM's own org.json hides the difference, so this looks at the code instead.
    @Test fun `answers of hosts are read with words, never with optString`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "core-engine").isDirectory }
        val careless = listOf("git", "builds", "pm").flatMap { File(root, "core-engine/src/main/java/dev/fonebrew/domain/$it").walkTopDown().filter { f -> f.extension == "kt" && "optString(\"" in f.readText() } }
        assertEquals(emptyList<String>(), careless.map { it.name })
    }
}
