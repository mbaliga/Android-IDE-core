package dev.fonebrew.ui.remote

import com.asystemofcells.hyle.component.HyleKeyModifierState
import com.asystemofcells.hyle.component.HyleKeyRowLogic
import com.asystemofcells.hyle.component.HyleModifierMachine
import dev.fonebrew.domain.terminal.KeyEvent
import dev.fonebrew.domain.terminal.Mod
import dev.fonebrew.domain.terminal.NamedKey

/**
 * What the terminal's soft-key row does, kept free of Compose so the JVM gate pins it. Hyle's
 * `HyleKey` only reports a press and `HyleModifierMachine` only decides OFF / STICKY (caption
 * NEXT) / LOCKED (caption LOCK); the bytes still come from [dev.fonebrew.domain.terminal.KeyEncoder]
 * via `TerminalSessionHolder.sendKey`. Feel, repeat cadence and IME height are owner-verified.
 */
object TerminalSoftKeys {

    /** One key of the row: the cap [label], its spoken [name], and what it sends (null = a modifier). */
    enum class Key(val label: String, val spoken: String, val named: NamedKey?, val repeats: Boolean = false) {
        ESC("Esc", "Escape", NamedKey.ESCAPE),
        TAB("Tab", "Tab", NamedKey.TAB),
        CTRL("Ctrl", "Control", null),
        ALT("Alt", "Alt", null),
        LEFT("←", "Left arrow", NamedKey.LEFT, repeats = true),
        UP("↑", "Up arrow", NamedKey.UP, repeats = true),
        DOWN("↓", "Down arrow", NamedKey.DOWN, repeats = true),
        RIGHT("→", "Right arrow", NamedKey.RIGHT, repeats = true);

        val isModifier: Boolean get() = named == null
    }

    /** Two rows of four, so the whole set fits a 360 dp phone at 48 dp a key with no scrolling. */
    val rows: List<List<Key>> = listOf(
        listOf(Key.ESC, Key.TAB, Key.CTRL, Key.ALT),
        listOf(Key.LEFT, Key.UP, Key.DOWN, Key.RIGHT),
    )

    /** The state of the two sticky modifiers. */
    data class Mods(
        val ctrl: HyleKeyModifierState = HyleKeyModifierState.OFF,
        val alt: HyleKeyModifierState = HyleKeyModifierState.OFF,
    ) {
        val anyActive: Boolean
            get() = HyleModifierMachine.isActive(ctrl) || HyleModifierMachine.isActive(alt)
    }

    /** [Mod] flag bits for the active modifiers. */
    fun modifierBits(m: Mods): Int =
        (if (HyleModifierMachine.isActive(m.ctrl)) Mod.CTRL else 0) or
            (if (HyleModifierMachine.isActive(m.alt)) Mod.ALT else 0)

    /** A tap on a modifier key. Non-modifier keys leave [m] alone. */
    fun tap(m: Mods, key: Key): Mods = when (key) {
        Key.CTRL -> m.copy(ctrl = HyleModifierMachine.onTap(m.ctrl))
        Key.ALT -> m.copy(alt = HyleModifierMachine.onTap(m.alt))
        else -> m
    }

    /** A double tap on a modifier key (OFF or STICKY becomes LOCKED; LOCKED becomes OFF). */
    fun doubleTap(m: Mods, key: Key): Mods = when (key) {
        Key.CTRL -> m.copy(ctrl = HyleModifierMachine.onDoubleTap(m.ctrl))
        Key.ALT -> m.copy(alt = HyleModifierMachine.onDoubleTap(m.alt))
        else -> m
    }

    /** After a non-modifier key was sent: STICKY is spent, LOCKED stays. */
    fun afterKey(m: Mods): Mods =
        Mods(HyleModifierMachine.afterKey(m.ctrl), HyleModifierMachine.afterKey(m.alt))

    /** The event for a non-modifier [key] under [m], or null for a modifier key. */
    fun eventFor(key: Key, m: Mods): KeyEvent? =
        key.named?.let { KeyEvent(key = it, modifiers = modifierBits(m)) }

    /**
     * With a modifier armed and exactly ONE character typed in the input field, Enter sends that
     * chord (Ctrl then c = 0x03) instead of a line. Anything longer, or no modifier armed, is an
     * ordinary line and returns null, so the default Enter behaviour is unchanged.
     */
    fun chordForInput(input: String, m: Mods): KeyEvent? {
        if (!m.anyActive) return null
        if (input.isEmpty() || input.codePointCount(0, input.length) != 1) return null
        return KeyEvent(text = input, modifiers = modifierBits(m))
    }

    /** The row hides while a hardware keyboard is attached unless the user revealed it. */
    fun rowVisible(hasHardwareKeyboard: Boolean, userRevealed: Boolean): Boolean =
        HyleKeyRowLogic.shouldShowKeyRow(hasHardwareKeyboard, userRevealed)

    /** Words for the reveal / hide control, so the state is never glyph alone. */
    fun revealLabel(visible: Boolean): String = if (visible) "Hide keys" else "Keys"
}
