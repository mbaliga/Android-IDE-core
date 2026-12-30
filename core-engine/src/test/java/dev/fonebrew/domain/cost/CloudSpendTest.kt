package dev.fonebrew.domain.cost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSpendTest {
    @Test fun `a cloud run waits for a limit, or for No limit to be said`() {
        assertFalse(CloudSpend.settled(cloud = true, limitMinor = null, noLimit = false, priced = true))
        assertTrue(CloudSpend.settled(cloud = true, limitMinor = 100, noLimit = false, priced = true))
        assertTrue(CloudSpend.settled(cloud = true, limitMinor = null, noLimit = true, priced = false))
        assertFalse("a limit can't be kept without a price", CloudSpend.settled(cloud = true, limitMinor = 100, noLimit = false, priced = false))
    }

    @Test fun `a model on this phone needs neither`() {
        assertTrue(CloudSpend.settled(cloud = false, limitMinor = null, noLimit = false, priced = true))
        assertNull(CloudSpend.limit(cloud = false, limitMinor = 100, noLimit = false))
    }

    @Test fun `the limit goes with the run`() {
        assertEquals(100L, CloudSpend.limit(cloud = true, limitMinor = 100, noLimit = false))
        assertNull(CloudSpend.limit(cloud = true, limitMinor = 100, noLimit = true))
    }
}
