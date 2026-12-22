// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.drift

import dev.fonebrew.domain.record.Chain
import dev.fonebrew.domain.record.RunEntry
import dev.fonebrew.domain.record.RunFormat
import dev.fonebrew.domain.record.RunRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordWatchTest {
    private fun words(t: String) = mapOf("text" to t, "bytes" to t.length.toLong(), "sha256" to "h${t.hashCode()}")
    private fun entry(type: String, vararg f: Pair<String, Any?>) = RunEntry(null, null, type, mapOf(*f))
    private fun tool(step: Int, name: String, args: String, result: String, ok: Boolean = true) = entry(
        RunFormat.TOOL, "step" to step.toLong(), RunFormat.TOOL_NAME to name, "arguments" to words(args), "result" to words(result), "status" to if (ok) "ok" else "error",
    )
    private fun edit(step: Int, path: String, diff: String) = entry(RunFormat.FILE, "step" to step.toLong(), "path" to path, "act" to "modified", "diff" to words(diff))
    private fun signs(vararg e: RunEntry) = RecordWatch.signs(RunRecord(listOf(entry(RunFormat.RUN, "objective" to words("Fix the total"))) + e, Chain.Open, 0))

    @Test fun `another tool's session is seen to run the same failing tests over and over`() {
        val s = signs(
            tool(1, "Bash", """{"command":"npm test"}""", "expected 4, got 5 in 12 ms", ok = false), edit(2, "a.js", "-x\n+y"),
            tool(3, "Bash", """{"command":"npm test"}""", "expected 4, got 5 in 15 ms", ok = false), edit(4, "a.js", "-y\n+z"),
            tool(5, "Bash", """{"command":"npm test"}""", "expected 4, got 5 in 9 ms", ok = false),
        )
        assertEquals(listOf(SignKind.STUCK), s.map { it.kind })
        assertEquals(5, s[0].step)
    }

    @Test fun `a test made to check less shows from its diff, and a stronger one doesn't`() {
        assertEquals(listOf(SignKind.WEAKENED_TESTS), signs(edit(1, "test_total.py", "-    self.assertEqual(total(), 4)\n+    pass")).map { it.kind })
        assertTrue(signs(edit(1, "test_total.py", "-    pass\n+    self.assertEqual(total(), 4)")).isEmpty())
    }

    @Test fun `an edit counted once though the record has it twice, and undoing seen from the diffs`() {
        val there = "-a\n+b"; val back = "-b\n+a"
        val s = signs(tool(1, "Edit", "1", ""), edit(1, "m.py", there), tool(2, "Edit", "2", ""), edit(2, "m.py", back), edit(3, "m.py", there), edit(4, "m.py", back))
        assertEquals(listOf(SignKind.UNDOING), s.map { it.kind })
    }

    @Test fun `an ordinary run shows nothing`() = assertTrue(
        signs(tool(1, "Read", "a.py", "x"), edit(2, "a.py", "-x\n+y"), tool(3, "Bash", "pytest -q", "3 passed"), entry(RunFormat.COMMIT, "id" to "abc")).isEmpty(),
    )

    @Test fun `what a command is for`() {
        for (t in listOf("npm test", "cd app && ./gradlew :app:testDebug", "go test ./...", "python -m pytest -q", "sh test.sh", "npm run test:unit")) assertEquals(t, ActKind.TEST, RecordWatch.kindOf("Bash", t))
        for (t in listOf("ls tests", "cat test_a.py", "git commit -m 'test'")) assertEquals(t, ActKind.COMMAND, RecordWatch.kindOf("shell", t))
        assertEquals(ActKind.EDIT, RecordWatch.kindOf("apply_patch", ""))
    }
}
