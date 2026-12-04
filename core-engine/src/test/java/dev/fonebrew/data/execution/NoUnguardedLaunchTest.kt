package dev.fonebrew.data.execution

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Guard for the "one guarded launch path" rule: the only code allowed to build a [dev.fonebrew.domain.runtime.termux.TermuxRun]
 * or talk to the Termux transport is the Termux layer itself (and the container's capability probe, which
 * runs a fixed read-only script). A screen, tool or Loop that wants to run something must go through
 * GuardedLauncher. A source scan, because the failure it prevents (a UI calling Termux in HOME directly)
 * is invisible to a compiler.
 */
class NoUnguardedLaunchTest {
    private fun sources(): List<File> {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) { val c = File(dir, "src/main/java/dev/fonebrew").takeIf { it.isDirectory } ?: File(dir, "core-engine/src/main/java/dev/fonebrew").takeIf { it.isDirectory }; if (c != null) return c.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList(); dir = dir?.parentFile }
        error("sources not found")
    }

    @Test fun `only the termux layer and the container probe construct or send Termux runs`() {
        val allowed = listOf("domain/runtime/termux/", "data/runtime/AndroidTermuxTransport.kt", "di/AppContainer.kt")
        val offenders = sources().filter { f ->
            val rel = f.path.substringAfter("dev/fonebrew/")
            allowed.none { rel.startsWith(it) || rel == it } && f.readText().let { "TermuxRun(" in it || "termuxTransport.run(" in it || "RUN_COMMAND_PATH" in it }
        }.map { it.path.substringAfter("dev/fonebrew/") }
        assertEquals("these files launch Termux commands outside the guarded path", emptyList<String>(), offenders)
    }

    @Test fun `screens never start providers directly`() {
        val offenders = sources().filter { it.path.contains("/ui/") }.filter { f -> f.readText().let { Regex("""\b(localExecutionProvider|termuxExecutionProvider)\.(prepare|start)\(""").containsMatchIn(it) } }
            .map { it.path.substringAfter("dev/fonebrew/") }
        assertEquals(emptyList<String>(), offenders)
    }
}
