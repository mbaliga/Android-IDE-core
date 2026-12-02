package dev.fonebrew.data.terminal

import dev.fonebrew.domain.terminal.KeyEvent
import dev.fonebrew.domain.terminal.Mod
import dev.fonebrew.domain.terminal.NamedKey

import android.view.KeyEvent as AK

/**
 * Android key events → the toolkit-neutral [KeyEvent] the [KeyEncoder] understands. Takes plain ints
 * (keyCode, the character the platform composed for it, meta state) so it is a pure function a JVM
 * test can drive; the Compose layer only extracts those three numbers. Only `KeyDown` should be
 * mapped (auto-repeat arrives as repeated KeyDowns, which is what a terminal wants).
 *
 * Returns null for keys that are not the terminal's: pure modifier presses, and Ctrl/Alt chords
 * the app itself uses for navigation are the caller's decision (see [isAppChord]).
 */
object AndroidKeyMap {
    fun mods(meta: Int): Int =
        (if (meta and AK.META_SHIFT_ON != 0) Mod.SHIFT else 0) or
            (if (meta and AK.META_ALT_ON != 0) Mod.ALT else 0) or
            (if (meta and AK.META_CTRL_ON != 0) Mod.CTRL else 0) or
            (if (meta and AK.META_META_ON != 0) Mod.META else 0)

    fun map(keyCode: Int, unicodeChar: Int, meta: Int): KeyEvent? {
        val m = mods(meta)
        val named = when (keyCode) {
            AK.KEYCODE_ENTER -> NamedKey.ENTER
            AK.KEYCODE_NUMPAD_ENTER -> NamedKey.KP_ENTER
            AK.KEYCODE_TAB -> NamedKey.TAB
            AK.KEYCODE_DEL -> NamedKey.BACKSPACE
            AK.KEYCODE_ESCAPE -> NamedKey.ESCAPE
            AK.KEYCODE_DPAD_UP -> NamedKey.UP
            AK.KEYCODE_DPAD_DOWN -> NamedKey.DOWN
            AK.KEYCODE_DPAD_LEFT -> NamedKey.LEFT
            AK.KEYCODE_DPAD_RIGHT -> NamedKey.RIGHT
            AK.KEYCODE_MOVE_HOME -> NamedKey.HOME
            AK.KEYCODE_MOVE_END -> NamedKey.END
            AK.KEYCODE_PAGE_UP -> NamedKey.PAGE_UP
            AK.KEYCODE_PAGE_DOWN -> NamedKey.PAGE_DOWN
            AK.KEYCODE_INSERT -> NamedKey.INSERT
            AK.KEYCODE_FORWARD_DEL -> NamedKey.DELETE
            in AK.KEYCODE_F1..AK.KEYCODE_F12 -> NamedKey.entries[NamedKey.F1.ordinal + (keyCode - AK.KEYCODE_F1)]
            in AK.KEYCODE_NUMPAD_0..AK.KEYCODE_NUMPAD_9 -> NamedKey.entries[NamedKey.KP_0.ordinal + (keyCode - AK.KEYCODE_NUMPAD_0)]
            AK.KEYCODE_NUMPAD_ADD -> NamedKey.KP_PLUS
            AK.KEYCODE_NUMPAD_SUBTRACT -> NamedKey.KP_MINUS
            AK.KEYCODE_NUMPAD_MULTIPLY -> NamedKey.KP_MULTIPLY
            AK.KEYCODE_NUMPAD_DIVIDE -> NamedKey.KP_DIVIDE
            AK.KEYCODE_NUMPAD_DOT -> NamedKey.KP_DECIMAL
            AK.KEYCODE_NUMPAD_COMMA -> NamedKey.KP_COMMA
            else -> null
        }
        if (named != null) return KeyEvent(key = named, modifiers = m)
        if (isModifier(keyCode)) return null
        if (unicodeChar <= 0) return null
        // The platform already applied Shift (and Ctrl/Alt are carried as flags): the text is the base character.
        val text = String(Character.toChars(unicodeChar and 0x1FFFFF))
        // With Ctrl held the platform may hand back a control character; the encoder wants the letter.
        val base = if (m and Mod.CTRL != 0 && unicodeChar < 0x20) String(Character.toChars(unicodeChar + 0x40)).lowercase() else text
        return KeyEvent(text = base, modifiers = m)
    }

    private fun isModifier(code: Int) = code in setOf(
        AK.KEYCODE_SHIFT_LEFT, AK.KEYCODE_SHIFT_RIGHT, AK.KEYCODE_CTRL_LEFT, AK.KEYCODE_CTRL_RIGHT,
        AK.KEYCODE_ALT_LEFT, AK.KEYCODE_ALT_RIGHT, AK.KEYCODE_META_LEFT, AK.KEYCODE_META_RIGHT,
        AK.KEYCODE_CAPS_LOCK, AK.KEYCODE_NUM_LOCK, AK.KEYCODE_SCROLL_LOCK, AK.KEYCODE_FUNCTION,
    )

    /**
     * Chords that belong to the host app rather than the shell while a terminal has focus - Ctrl+K
     * (search) and the paste/copy chords, which map to [PasteEncoder] / selection instead of raw bytes.
     * Ctrl+Shift+V pastes (terminal convention); everything else, including Ctrl+C, reaches the shell.
     */
    fun isAppChord(keyCode: Int, meta: Int): Boolean =
        meta and AK.META_CTRL_ON != 0 && meta and AK.META_SHIFT_ON == 0 && keyCode == AK.KEYCODE_K

    fun isPasteChord(keyCode: Int, meta: Int): Boolean =
        meta and AK.META_CTRL_ON != 0 && meta and AK.META_SHIFT_ON != 0 && keyCode == AK.KEYCODE_V
}
