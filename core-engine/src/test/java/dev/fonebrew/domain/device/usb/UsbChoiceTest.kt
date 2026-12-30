// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.device.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsbChoiceTest {
    @Test fun `a board that is still there stays chosen, also one the phone can't open`() {
        assertEquals("usb/3", stillChosen("usb/3", listOf("usb/2", "usb/3"), listOf("usb/2", "usb/3")))
        assertEquals("usb/4", stillChosen("usb/4", listOf("usb/2"), listOf("usb/2", "usb/4")))
    }

    @Test fun `one that was plugged in again is found under its new name when it is the only one`() {
        assertEquals("usb/5", stillChosen("usb/3", listOf("usb/5"), listOf("usb/5")))
        assertEquals("a keyboard beside it doesn't count", "usb/5", stillChosen("usb/3", listOf("usb/5"), listOf("usb/1", "usb/5")))
        assertEquals("usb/5", stillChosen(null, listOf("usb/5"), listOf("usb/5")))
    }

    @Test fun `with none or several the person chooses`() {
        assertNull(stillChosen("usb/3", emptyList(), emptyList()))
        assertNull(stillChosen("usb/3", listOf("usb/5", "usb/6"), listOf("usb/5", "usb/6")))
    }
}
