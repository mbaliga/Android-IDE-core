package dev.fonebrew.domain.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunWatcherTest {
    private var step = 0
    private fun read(path: String, result: String = "same") = Act(++step, "read_file", ActKind.READ, path, result, true, path)
    private fun edit(path: String, before: String?, after: String?) = Act(++step, "write_file", ActKind.EDIT, path + after.hashCode(), "ok", true, path, before, after)
    private fun test(ok: Boolean, out: String) = Act(++step, "run_tests", ActKind.TEST, "", out, ok)
    private fun RunWatcher.all(vararg acts: Act) = acts.map { see(it)?.kind }

    @Test fun `an ordinary fix raises nothing`() {
        val w = RunWatcher(objective = "fix the parser")
        assertTrue(w.all(read("a.kt"), test(false, "expected 3 got 4"), edit("a.kt", "x", "y"), test(false, "expected 3 got 2 in 14 ms"), edit("a.kt", "y", "z"), test(true, "ok")).all { it == null })
        assertNull(w.endOfStep(step))
    }

    @Test fun `the same call with the same answer is called out the third time, and only once`() {
        val w = RunWatcher()
        assertEquals(listOf(null, null, SignKind.REPEATING, null), w.all(read("a"), read("a"), read("a"), read("a")))
    }

    @Test fun `reading a file again after changing something is fine`() {
        assertTrue(RunWatcher().all(read("a"), read("a"), edit("a", "1", "2"), read("a"), read("a")).all { it == null })
    }

    @Test fun `the same failure through several fixes is being stuck, whatever the times say`() {
        val w = RunWatcher()
        val got = w.all(test(false, "a: expected 5 (12 ms)"), edit("a", "1", "2"), test(false, "a: expected 5 (9 ms)"), edit("a", "2", "3"), test(false, "a: expected 5 (31 ms)"))
        assertEquals(SignKind.STUCK, got.last())
        assertTrue(got.dropLast(1).all { it == null })
    }

    @Test fun `running failing tests again and again without a change is repeating`() {
        assertEquals(SignKind.REPEATING, RunWatcher().all(test(false, "no"), test(false, "no"), test(false, "no")).last())
    }

    @Test fun `going back and forth between two versions is called out, one step back isn't`() {
        val w = RunWatcher()
        assertEquals(listOf(null, null, null, SignKind.UNDOING), w.all(edit("a", "1", "2"), edit("a", "2", "1"), edit("a", "1", "3"), edit("a", "3", "2")))
    }

    @Test fun `tests that check less are called out at once`() {
        fun one(before: String, after: String?) = RunWatcher(objective = "x").see(edit("src/test/FooTest.kt", before, after))?.kind
        val t = "@Test fun a() { assertEquals(1, x) }\n@Test fun b() { assertTrue(y) }"
        assertEquals(SignKind.WEAKENED_TESTS, one(t, null))
        assertEquals(SignKind.WEAKENED_TESTS, one(t, "@Test fun a() { assertEquals(1, x) }"))
        assertEquals(SignKind.WEAKENED_TESTS, one(t, t.replace("assertTrue(y)", "y")))
        assertEquals(SignKind.WEAKENED_TESTS, one(t, "@Ignore $t"))
        assertNull(one(t, "$t\n@Test fun c() { assertTrue(z) }"))
        assertNull(RunWatcher().see(edit("src/main/Foo.kt", t, "")))
    }

    @Test fun `it knows a test file in the languages people use`() {
        for (p in listOf("src/test/java/A.kt", "tests/test_a.py", "a_test.go", "web/a.test.ts", "web/a.spec.js", "test.sh", "AppTests.swift", "app/src/androidTest/X.kt")) assertTrue(p, TestStrength.isTest(p))
        for (p in listOf("src/main/Latest.kt", "contest.py", "docs/testing.md", "attest.go")) assertFalse(p, TestStrength.isTest(p))
    }

    @Test fun `a file outside what was picked, or one that decides the build, is called out unless it was asked for`() {
        assertEquals(SignKind.OUT_OF_BOUNDS, RunWatcher(bounds = listOf("app")).see(edit("lib/x.kt", "1", "2"))?.kind)
        assertNull(RunWatcher(bounds = listOf("app")).see(edit("app/x.kt", "1", "2")))
        assertEquals(SignKind.OUT_OF_BOUNDS, RunWatcher(objective = "fix the bug").see(edit(".github/workflows/ci.yml", "1", "2"))?.kind)
        assertNull(RunWatcher(objective = "make ci.yml faster").see(edit(".github/workflows/ci.yml", "1", "2")))
    }

    @Test fun `many steps with nothing new is called out`() {
        val w = RunWatcher(limits = WatchLimits(sameCall = 99))
        w.see(read("a"))
        var sign: DriftSign? = null
        repeat(6) { w.see(read("a")); sign = w.endOfStep(step) ?: sign }
        assertEquals(SignKind.GOING_NOWHERE, sign?.kind)
    }
}
