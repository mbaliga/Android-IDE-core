package dev.fonebrew.domain.project

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LooseReplaceTest {
    private val file = "def page(n):\n    if n > 0:\n        start = n * 2\n        return start\n    return 0\n"

    @Test fun `a piece copied without its indentation goes in with it`() {
        assertEquals(file.replace("n * 2", "(n - 1) * 2"), LooseReplace.apply(file, "start = n * 2", "start = (n - 1) * 2"))
        assertEquals(
            "def page(n):\n    if n > 0:\n        start = 0\n        if start:\n            pass\n    return 0\n",
            LooseReplace.apply(file, "  start = n * 2  \n  return start\n", "  start = 0\n  if start:\n      pass"),
        )
    }

    @Test fun `different words, or a piece that is there twice, change nothing`() {
        assertNull(LooseReplace.apply(file, "start = n * 3", "x"))
        assertNull(LooseReplace.apply("a\n  b\nc\nb\n", " b", "x"))
        assertNull(LooseReplace.apply(file, "\n\n", "x"))
    }
}
