package dev.fonebrew.ui.remote

import com.asystemofcells.hyle.component.HyleKeyModifierState.LOCKED
import com.asystemofcells.hyle.component.HyleKeyModifierState.OFF
import com.asystemofcells.hyle.component.HyleKeyModifierState.STICKY
import dev.fonebrew.domain.remote.term.TerminalModes
import dev.fonebrew.domain.terminal.KeyEncoder
import dev.fonebrew.domain.terminal.KeyEvent
import dev.fonebrew.domain.terminal.Mod
import dev.fonebrew.domain.terminal.NamedKey
import dev.fonebrew.ui.remote.TerminalSoftKeys.Key
import dev.fonebrew.ui.remote.TerminalSoftKeys.Mods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSoftKeysTest {
    private val modes = TerminalModes()
    private fun bytes(e: KeyEvent) = String(KeyEncoder.encode(e, modes)!!, Charsets.UTF_8)

    @Test fun `eight keys in two rows, two of them modifiers`() {
        assertEquals(listOf(4, 4), TerminalSoftKeys.rows.map { it.size })
        assertEquals(setOf(Key.CTRL, Key.ALT), Key.values().filter { it.isModifier }.toSet())
        assertTrue(Key.values().filter { it.repeats }.all { it.named in setOf(NamedKey.LEFT, NamedKey.UP, NamedKey.DOWN, NamedKey.RIGHT) })
    }

    @Test fun `every cap has a spoken name`() {
        assertTrue(Key.values().all { it.spoken.isNotBlank() && it.label.isNotBlank() })
    }

    @Test fun `plain keys encode like the keyboard would`() {
        assertEquals("\u001B", bytes(TerminalSoftKeys.eventFor(Key.ESC, Mods())!!))
        assertEquals("\t", bytes(TerminalSoftKeys.eventFor(Key.TAB, Mods())!!))
        assertEquals("\u001B[A", bytes(TerminalSoftKeys.eventFor(Key.UP, Mods())!!))
        assertEquals("\u001B[D", bytes(TerminalSoftKeys.eventFor(Key.LEFT, Mods())!!))
    }

    @Test fun `application cursor mode is honoured`() {
        modes.applicationCursorKeys = true
        assertEquals("\u001BOA", bytes(TerminalSoftKeys.eventFor(Key.UP, Mods())!!))
    }

    @Test fun `armed Ctrl and Alt become xterm modifier parameters`() {
        val m = Mods(ctrl = STICKY, alt = LOCKED)
        assertEquals(Mod.CTRL or Mod.ALT, TerminalSoftKeys.modifierBits(m))
        assertEquals("\u001B[1;7C", bytes(TerminalSoftKeys.eventFor(Key.RIGHT, m)!!))
    }

    @Test fun `modifier keys send nothing`() {
        assertNull(TerminalSoftKeys.eventFor(Key.CTRL, Mods()))
        assertNull(TerminalSoftKeys.eventFor(Key.ALT, Mods()))
    }

    @Test fun `tap and double tap follow the Hyle machine`() {
        var m = Mods()
        m = TerminalSoftKeys.tap(m, Key.CTRL); assertEquals(STICKY, m.ctrl)
        m = TerminalSoftKeys.tap(m, Key.CTRL); assertEquals(OFF, m.ctrl)
        m = TerminalSoftKeys.doubleTap(m, Key.CTRL); assertEquals(LOCKED, m.ctrl)
        m = TerminalSoftKeys.tap(m, Key.CTRL); assertEquals(OFF, m.ctrl)
        assertEquals(OFF, m.alt)
        m = TerminalSoftKeys.tap(m, Key.ALT); assertEquals(STICKY, m.alt)
        assertEquals(m, TerminalSoftKeys.tap(m, Key.UP))
        assertEquals(m, TerminalSoftKeys.doubleTap(m, Key.TAB))
    }

    @Test fun `a sticky modifier is spent by the next key and a locked one stays`() {
        val after = TerminalSoftKeys.afterKey(Mods(ctrl = STICKY, alt = LOCKED))
        assertEquals(OFF, after.ctrl)
        assertEquals(LOCKED, after.alt)
        assertFalse(TerminalSoftKeys.afterKey(Mods(ctrl = STICKY)).anyActive)
    }

    @Test fun `Ctrl then one typed character is a chord, not a line`() {
        val e = TerminalSoftKeys.chordForInput("c", Mods(ctrl = STICKY))!!
        assertEquals("\u0003", bytes(e))
        assertEquals("\u001Bx", bytes(TerminalSoftKeys.chordForInput("x", Mods(alt = STICKY))!!))
    }

    @Test fun `without a modifier or with a longer line Enter is unchanged`() {
        assertNull(TerminalSoftKeys.chordForInput("c", Mods()))
        assertNull(TerminalSoftKeys.chordForInput("ls", Mods(ctrl = STICKY)))
        assertNull(TerminalSoftKeys.chordForInput("", Mods(ctrl = LOCKED)))
    }

    @Test fun `row hides only for a hardware keyboard the user has not revealed`() {
        assertTrue(TerminalSoftKeys.rowVisible(false, false))
        assertFalse(TerminalSoftKeys.rowVisible(true, false))
        assertTrue(TerminalSoftKeys.rowVisible(true, true))
        assertEquals("Hide keys", TerminalSoftKeys.revealLabel(true))
        assertEquals("Keys", TerminalSoftKeys.revealLabel(false))
    }
}
