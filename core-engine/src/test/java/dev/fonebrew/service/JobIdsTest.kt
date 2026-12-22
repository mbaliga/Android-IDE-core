// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JobIdsTest {
    @Test fun `no two jobs share a number`() = assertEquals(JobIds.ALL.size, JobIds.ALL.toSet().size)

    @Test fun `every job takes its number from the one list`() {
        val main = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "core-engine/src/main/java") }.first { it.isDirectory }
        val made = main.walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""JobInfo\.Builder\(\s*([\w.]+)""").findAll(f.readText()).map { it.groupValues[1] } }.toList()
        assertTrue(made.isNotEmpty())
        assertEquals(emptyList<String>(), made.filterNot { it.startsWith("JobIds.") })
        assertEquals("a number used twice", made.size, made.toSet().size)
    }
}
