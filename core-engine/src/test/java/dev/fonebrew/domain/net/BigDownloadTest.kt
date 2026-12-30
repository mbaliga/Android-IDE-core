// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BigDownloadTest {
    private val big = 2_500_000_000L

    @Test fun `it asks once, and only where the amount can cost something`() {
        assertTrue(BigDownload.asks(metered = true, saidYes = false, total = big, have = 0))
        assertFalse(BigDownload.asks(metered = true, saidYes = true, total = big, have = 0))
        assertFalse(BigDownload.asks(metered = false, saidYes = false, total = big, have = 0))
        assertTrue("nobody knows how big", BigDownload.asks(metered = true, saidYes = false, total = null, have = 0))
        assertFalse("little is left of it", BigDownload.asks(metered = true, saidYes = false, total = big, have = big - 1_000_000))
        assertFalse(BigDownload.asks(metered = true, saidYes = false, total = 20_000_000, have = 0))
    }

    @Test fun `it says how big it is`() {
        assertEquals("m.gguf is 2.5 GB. This connection counts how much you use, so it can cost you.", BigDownload.words("m.gguf", big, 0))
        assertTrue(BigDownload.words("m.gguf", big, 2_000_000_000).startsWith("m.gguf still needs 500 MB."))
        assertTrue("shows only once it starts" in BigDownload.words("m.gguf", null, 0))
    }
}
