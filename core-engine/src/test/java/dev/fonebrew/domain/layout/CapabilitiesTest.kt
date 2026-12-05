package dev.fonebrew.domain.layout

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class CapabilitiesTest {
    @Test fun nothingClaimsDeviceVerification() {
        assertTrue(Capabilities.ALL.none { it.evidence == Evidence.DEVICE_VERIFIED })
    }
    @Test fun everyRowSaysSomethingAndNamesAreUnique() {
        assertTrue(Capabilities.ALL.all { it.name.isNotBlank() && it.note.isNotBlank() })
        assertEquals(Capabilities.ALL.size, Capabilities.ALL.map { it.name }.toSet().size)
    }
    @Test fun unsupportedRowsRunNowhere() {
        Capabilities.ALL.filter { it.evidence == Evidence.UNSUPPORTED }.forEach { assertEquals(RunsWhere.NOWHERE, it.where) }
    }
}
