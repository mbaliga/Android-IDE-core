package dev.fonebrew.data.terminal

import dev.fonebrew.domain.terminal.KeyEncoder
import dev.fonebrew.domain.terminal.KeyEvent
import dev.fonebrew.domain.terminal.Mod
import dev.fonebrew.domain.terminal.NamedKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidKeyMapTest {
    @Test fun `android keys map to terminal keys with modifiers`() {
        val AK = android.view.KeyEvent::class
        fun m(code: Int, ch: Int = 0, meta: Int = 0) = AndroidKeyMap.map(code, ch, meta)
        assertEquals(KeyEvent(key = NamedKey.UP), m(android.view.KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(KeyEvent(key = NamedKey.F5), m(android.view.KeyEvent.KEYCODE_F5))
        assertEquals(KeyEvent(key = NamedKey.KP_7), m(android.view.KeyEvent.KEYCODE_NUMPAD_7))
        assertEquals(KeyEvent(key = NamedKey.TAB, modifiers = Mod.SHIFT), m(android.view.KeyEvent.KEYCODE_TAB, 0, android.view.KeyEvent.META_SHIFT_ON))
        assertEquals(KeyEvent(text = "a"), m(android.view.KeyEvent.KEYCODE_A, 'a'.code))
        assertEquals(KeyEvent(text = "A", modifiers = Mod.SHIFT), m(android.view.KeyEvent.KEYCODE_A, 'A'.code, android.view.KeyEvent.META_SHIFT_ON))
        assertEquals(KeyEvent(text = "😀"), m(0, 0x1F600))
        // Ctrl+C arrives as control char 3 from some keyboards: the encoder must see the letter + CTRL
        assertEquals(KeyEvent(text = "c", modifiers = Mod.CTRL), m(android.view.KeyEvent.KEYCODE_C, 3, android.view.KeyEvent.META_CTRL_ON))
        assertNull(m(android.view.KeyEvent.KEYCODE_SHIFT_LEFT))
        assertNull(m(android.view.KeyEvent.KEYCODE_CTRL_LEFT))
        assertNull(m(0, 0))
        assertTrue(AndroidKeyMap.isAppChord(android.view.KeyEvent.KEYCODE_K, android.view.KeyEvent.META_CTRL_ON))
        assertTrue(!AndroidKeyMap.isAppChord(android.view.KeyEvent.KEYCODE_C, android.view.KeyEvent.META_CTRL_ON))
        assertTrue(AndroidKeyMap.isPasteChord(android.view.KeyEvent.KEYCODE_V, android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_SHIFT_ON))
    }

    @Test fun `end to end keys encode to what a shell expects`() {
        val modes = dev.fonebrew.domain.remote.term.TerminalModes()
        fun enc(e: KeyEvent?) = String(KeyEncoder.encode(e!!, modes)!!, Charsets.ISO_8859_1)
        assertEquals("\u0003", enc(AndroidKeyMap.map(android.view.KeyEvent.KEYCODE_C, 3, android.view.KeyEvent.META_CTRL_ON)))
        assertEquals("\u001B[A", enc(AndroidKeyMap.map(android.view.KeyEvent.KEYCODE_DPAD_UP, 0, 0)))
        assertEquals("\u001B[1;5C", enc(AndroidKeyMap.map(android.view.KeyEvent.KEYCODE_DPAD_RIGHT, 0, android.view.KeyEvent.META_CTRL_ON)))
        assertEquals("\u007F", enc(AndroidKeyMap.map(android.view.KeyEvent.KEYCODE_DEL, 0, 0)))
        modes.applicationCursorKeys = true
        assertEquals("\u001BOA", enc(AndroidKeyMap.map(android.view.KeyEvent.KEYCODE_DPAD_UP, 0, 0)))
    }
}
