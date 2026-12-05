package dev.fonebrew.ui.develop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.rememberHyleHaptics
import com.asystemofcells.hyle.component.HyleKey
import com.asystemofcells.hyle.component.HyleKeyModifierState
import com.asystemofcells.hyle.component.HyleTerminalField
import com.asystemofcells.hyle.theme.DefaultAccent
import com.asystemofcells.hyle.theme.HyleColors
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.hyle.theme.darkHyleColors
import com.asystemofcells.hyle.theme.parseHexColor
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.remote.TerminalSessionHolder
import dev.fonebrew.ui.components.SlashCommand
import dev.fonebrew.ui.components.SlashCommandPopup
import dev.fonebrew.ui.components.matchSlashCommands
import dev.fonebrew.ui.remote.TerminalBg
import dev.fonebrew.ui.remote.TerminalFg
import dev.fonebrew.ui.remote.TerminalSoftKeys
import dev.fonebrew.ui.layout.LocalDisplayState
import dev.fonebrew.ui.remote.TrustDialog

private const val PHONE = TerminalSessionHolder.PHONE
private const val REMOTE = TerminalSessionHolder.REMOTE

/**
 * The terminal VIEW — mounted from two doors (Develop's Terminal tab and Chat's Terminal tab),
 * both opening onto the ONE live session owned by
 * [dev.fonebrew.data.remote.TerminalSessionHolder] on the app container. This composable holds
 * no session state at all: shell, screen, machine choice, connect status, even the input draft
 * all live on the holder, so switching tabs (or entering from the other door) detaches the
 * view and nothing else — the transcript keeps scrolling, an in-flight connect keeps
 * connecting. (Previously all of that was per-mount `remember {}` with an onDispose close —
 * two doors meant two shells and every tab switch killed the session; see the holder's doc.)
 *
 * One tap gets you a live shell — this phone by default, or a saved remote host — never a
 * picker screen you have to get through first (owner ask, 2026-07-27: "the CLI should be
 * visible up-front"). Local and remote are the same
 * [dev.fonebrew.domain.remote.ShellSession] interface underneath, so one
 * [dev.fonebrew.ui.remote.TerminalView] + input + command palette covers both. Switching
 * **which** machine, once you're already in the CLI, is a slash command (`/phone`,
 * `/connect <alias>`) — not a second screen.
 *
 * **Closing never leaves a void (2026-07-29 fix):** Close shows an honest "Session closed."
 * hint plus an explicit **Reconnect** button rather than silently respawning a shell out from
 * under a tap the user just made on purpose. A *failed* connect (initial or Reconnect) gets a
 * **Retry** the same way — no state renders buttonless. Switching target via the toggle or a
 * slash command still auto-opens immediately; that path is already reconnecting on purpose.
 *
 * **Terminal-dark chrome (2026-07-29):** this tab commits to a permanently dark presentation —
 * full-bleed [TerminalBg] panel, monospace everywhere, terminal-local button styling — however
 * the app itself is themed, the way IDEs keep their terminal panel dark inside a light editor
 * theme. Button/accent colours come from [darkHyleColors] seeded with the user's own accent
 * pick, so a custom accent still shows up here — just always via the dark ramp. The input row
 * is Hyle's [HyleTerminalField] (owner ask, 2026-08-21: the terminal's field lives in the
 * design system, not app-local).
 *
 * **The grid gets a fixed height, not a `heightIn` range.** It has to stay bounded because this
 * facet renders inside DevelopRoom's outer `verticalScroll` Column (an unbounded scrollable
 * child there crashes on measure) — but it also can't be allowed to wrap its content, now that
 * [dev.fonebrew.ui.remote.TerminalView] derives the pty's row count from the box it is given. A
 * wrap-content box would size to the grid that the row count produced, which would then produce
 * a smaller row count, which would shrink the box again: a terminal that walks itself down to
 * the minimum. A fixed height breaks that loop — the box is the input to the measurement, never
 * the output.
 */
@Composable
fun TerminalFacet() {
    val context = LocalContext.current
    val container = (context.applicationContext as FonebrewApp).container
    val store = container.remoteHostStore
    val term = container.terminalSession
    val hosts by store.hosts.collectAsState()
    val showCtrlC by container.sessionStore.terminalCtrlCButton.collectAsState()
    val accentHex by container.sessionStore.accentColor.collectAsState()

    // Always the dark half of the Hyle ramp for this tab's chrome, seeded with the user's own
    // accent pick (not a raw hex) — see the class doc: the canvas here is pinned dark
    // regardless of the app's own theme setting, so the light-mode ramp would be the wrong pick.
    val termColors = remember(accentHex) { darkHyleColors(parseHexColor(accentHex) ?: DefaultAccent) }

    val mode by term.mode.collectAsState()
    val remoteAlias by term.remoteAlias.collectAsState()
    val shell by term.shell.collectAsState()
    val screenVersion by term.screenVersion.collectAsState()
    val connecting by term.connecting.collectAsState()
    val connectError by term.connectError.collectAsState()
    val closedByUser by term.closedByUser.collectAsState()
    val pendingTrust by term.pendingTrust.collectAsState()
    val input by term.input.collectAsState()
    val history by term.history.collectAsState()

    // Auto-connect on entering the terminal, and again whenever the target changes — no "Open
    // shell" gate button. The holder no-ops when a session is already live (the common case now
    // that it survives navigation), mid-connect, or explicitly closed (Reconnect's job).
    LaunchedEffect(mode, remoteAlias) { term.ensureOpen() }
    // Entering Remote mode with exactly one saved host: connect to it directly, no extra pick.
    LaunchedEffect(mode, hosts) { term.autoPickSingleHost() }

    val slashCommands = remember(mode, remoteAlias, hosts) {
        buildList {
            add(SlashCommand("/ctrlc", "Send Ctrl-C") { term.sendRaw(3.toChar().toString()) })
            add(SlashCommand("/ctrld", "Send Ctrl-D (EOF)") { term.sendRaw(4.toChar().toString()) })
            add(SlashCommand("/ctrlz", "Send Ctrl-Z (suspend)") { term.sendRaw(26.toChar().toString()) })
            add(SlashCommand("/clear", "Clear the screen") { term.clearScreen() })
            if (mode != PHONE) add(SlashCommand("/phone", "Switch to this phone") { term.switchTo(PHONE) })
            hosts.forEach { h ->
                if (mode != REMOTE || remoteAlias != h.alias) {
                    add(SlashCommand("/connect ${h.alias}", "Switch to ${h.alias}") { term.switchTo(REMOTE, h.alias) })
                }
            }
        }
    }
    val slashMatches = matchSlashCommands(input, slashCommands)
    // Soft-key row state: the two sticky modifiers, and whether the user re-opened the row while a
    // hardware keyboard is attached (the row hides then, since the real keys do its job).
    var softMods by remember { mutableStateOf(TerminalSoftKeys.Mods()) }
    var keysRevealed by remember { mutableStateOf(false) }
    val hasHardwareKeyboard = LocalDisplayState.current?.input?.hasHardwareKeyboard == true
    val keyRowVisible = TerminalSoftKeys.rowVisible(hasHardwareKeyboard, keysRevealed)
    // The one command the input *is*, if any — as opposed to the several it is a prefix of.
    val exactSlash = remember(input, slashCommands) {
        slashCommands.firstOrNull { it.name.equals(input.trim(), ignoreCase = true) }
    }

    /**
     * What Enter and Send both do. An exactly-typed slash command runs; anything else goes to the
     * shell as a line.
     *
     * Send used to be gated on `!input.startsWith("/")`, which meant no absolute path could ever
     * be run: `/system/bin/ls` or `/data/local/tmp/foo` greyed the button out, and
     * [matchSlashCommands] returned nothing for them either, so no palette appeared — a dead,
     * unexplained button. On Android, where PATH is not guaranteed, an absolute path is exactly
     * what a user reaches for. The gate is now "does this input actually *match* a command",
     * which leaves `/system/bin/ls` sendable and additionally lets `/clear` + Enter work instead
     * of forcing a tap on the palette.
     */
    fun submit() {
        val line = input
        if (line.isEmpty()) return
        // A modifier armed on the soft-key row plus ONE typed character is a chord (Ctrl, c =
        // 0x03), not a line. Anything else is the ordinary line below, unchanged.
        TerminalSoftKeys.chordForInput(line, softMods)?.let { chord ->
            term.setInput("")
            term.sendKey(chord)
            softMods = TerminalSoftKeys.afterKey(softMods)
            return
        }
        term.setInput("")
        if (exactSlash != null) exactSlash.run() else term.sendLine(line)
    }

    // Roughly half the screen, floored at the old 320dp bound — a FIXED height, deliberately;
    // see the class doc for the shrink-loop a wrap-content box would set up now that the grid
    // measures itself.
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val gridHeight = remember(screenHeightDp) { (screenHeightDp * 0.55f).dp.coerceAtLeast(320.dp) }

    // Full-bleed dark terminal panel behind the ENTIRE tab — mode toggle, hints, grid, input,
    // buttons — not just the grid itself, so Terminal reads as one cohesive dark surface instead
    // of a small dark strip embedded in the room's normal light/Settings-style background.
    Column(
        Modifier
            .fillMaxWidth()
            .background(TerminalBg)
            .padding(12.dp),
    ) {
        Text(
            "Terminal",
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
            color = TerminalFg,
        )
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TerminalActionButton(
                "This phone",
                selected = mode == PHONE,
                colors = termColors,
                modifier = Modifier.weight(1f),
                onClick = { if (mode != PHONE) term.switchTo(PHONE) },
            )
            TerminalActionButton(
                "Remote" + (remoteAlias?.let { " ($it)" } ?: ""),
                selected = mode == REMOTE,
                enabled = hosts.isNotEmpty(),
                colors = termColors,
                modifier = Modifier.weight(1f),
                // Only auto-pick when there's exactly one saved host (autoPickSingleHost does
                // the same) — with several, land on the in-CLI "/connect <alias>" hint instead
                // of silently always connecting to whichever host happens to be first.
                onClick = { if (mode != REMOTE) term.switchTo(REMOTE, hosts.singleOrNull()?.alias) },
            )
        }
        Spacer(Modifier.height(8.dp))

        when {
            mode == REMOTE && hosts.isEmpty() -> {
                TerminalHint("No saved machines yet. Add one in Settings → Global → your machines — then it shows up here.")
            }
            mode == REMOTE && remoteAlias == null -> {
                TerminalHint("Pick a machine: type " + hosts.joinToString(" or ") { "/connect ${it.alias}" })
            }
            else -> {
                when {
                    connecting -> TerminalHint(if (mode == PHONE) "Opening…" else "Connecting to $remoteAlias…")
                    connectError != null -> TerminalHint("Couldn't connect: $connectError")
                }
                Spacer(Modifier.height(8.dp))

                if (shell != null) {
                    // No `key(screenVersion)` any more: re-keying rebuilt the whole subtree on
                    // every chunk of output, which would throw the scroll position away each
                    // time. The version is a parameter now, and the view owns its own scrolling.
                    dev.fonebrew.ui.remote.TerminalView(
                        screen = term.pty.screen,
                        version = screenVersion,
                        onGridMeasured = term::resize,
                        modifier = Modifier.fillMaxWidth().height(gridHeight),
                    )
                    Spacer(Modifier.height(8.dp))
                    if (keyRowVisible) {
                        TerminalSoftKeyRows(
                            mods = softMods,
                            colors = termColors,
                            onTap = { key ->
                                if (key.isModifier) softMods = TerminalSoftKeys.tap(softMods, key)
                                else {
                                    TerminalSoftKeys.eventFor(key, softMods)?.let { term.sendKey(it) }
                                    softMods = TerminalSoftKeys.afterKey(softMods)
                                }
                            },
                            onDoubleTap = { key -> softMods = TerminalSoftKeys.doubleTap(softMods, key) },
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    // ↑/↓ sit next to the field rather than in the action row below because
                    // that's where a thumb already is, and because history recall has to work
                    // with a soft keyboard — there is no hardware arrow key to fall back on.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HyleTerminalField(
                            value = input,
                            onValueChange = term::setInput,
                            colors = termColors,
                            modifier = Modifier.weight(1f),
                            placeholder = "input — Enter to send, / for commands",
                            fg = TerminalFg,
                            onSubmit = { submit() },
                        )
                        TerminalActionButton(
                            "↑",
                            compact = true,
                            enabled = history.isNotEmpty(),
                            colors = termColors,
                            onClick = { term.historyBack() },
                        )
                        TerminalActionButton(
                            "↓",
                            compact = true,
                            enabled = history.isNotEmpty(),
                            colors = termColors,
                            onClick = { term.historyForward() },
                        )
                    }
                    if (slashMatches.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        SlashCommandPopup(slashMatches, typed = input) { cmd -> cmd.run(); term.setInput("") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TerminalActionButton(
                            "Send",
                            // Enabled unless the input is a partial command the palette is
                            // offering to complete — see submit()'s doc for the absolute-path
                            // bug this replaces.
                            enabled = input.isNotEmpty() && (slashMatches.isEmpty() || exactSlash != null),
                            selected = true,
                            colors = termColors,
                            onClick = { submit() },
                        )
                        if (showCtrlC) {
                            TerminalActionButton("Ctrl-C", colors = termColors, onClick = { term.sendRaw(3.toChar().toString()) })
                        }
                        // Only offered while a hardware keyboard has hidden the row; the word, not a
                        // glyph, says what it does.
                        if (hasHardwareKeyboard) {
                            TerminalActionButton(
                                TerminalSoftKeys.revealLabel(keyRowVisible),
                                colors = termColors,
                                onClick = { keysRevealed = !keysRevealed },
                            )
                        }
                        TerminalActionButton("Close", colors = termColors, onClick = { term.userCloseShell() })
                    }
                } else if (closedByUser) {
                    // The fix for "tapping Close completely disappears the terminal" — an honest
                    // state instead of a void, with a one-tap way back in. See the class doc for
                    // why this is a Reconnect button rather than an automatic instant respawn.
                    TerminalHint("Session closed.")
                    Spacer(Modifier.height(8.dp))
                    TerminalActionButton("Reconnect", selected = true, colors = termColors, onClick = { term.reconnect() })
                } else if (!connecting && connectError != null) {
                    // Without this, a failed Reconnect (or failed initial connect) rendered only
                    // the error hint — no button, no input box, no way back in. Retry re-runs the
                    // same reconnect() (phone, or the same remote alias).
                    Spacer(Modifier.height(8.dp))
                    TerminalActionButton("Retry", selected = true, colors = termColors, onClick = { term.reconnect() })
                }
            }
        }
    }

    pendingTrust?.let { verdict ->
        TrustDialog(
            verdict = verdict,
            onAccept = { term.resolveTrust(true) },
            onReject = { term.resolveTrust(false) },
        )
    }
}

/** A small dim, monospace status line for the Terminal tab specifically — legible against the
 *  fixed-dark [TerminalBg] regardless of the app's own light/dark theme, unlike the shared
 *  [Hint] (which tints off the theme-following [com.asystemofcells.hyle.theme.LocalHyleColors] and would
 *  go low-contrast on a permanently-dark panel under a light app theme). */
@Composable
private fun TerminalHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        color = TerminalFg.copy(alpha = 0.65f),
    )
}

/**
 * A terminal-chrome button — filled violet when [selected] (the mode toggle's active side, or a
 * primary action like Send/Reconnect), otherwise a transparent fill with a hairline edge, light
 * monospace label throughout. A local reskin scoped to this one tab only: it does NOT touch
 * [dev.fonebrew.ui.wire.WireButton]/`HyleChip`, which stay exactly as they are for every other
 * Develop facet (Hardware/Files/Audit) and for Remote's own screen. [colors] is always the dark
 * half of the Hyle ramp (see [TerminalFacet]'s class doc) so this reads correctly against
 * [TerminalBg] no matter the app's own theme setting.
 */
@Composable
private fun TerminalActionButton(
    label: String,
    onClick: () -> Unit,
    colors: HyleColors,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    /** Narrower side padding for the single-glyph buttons (↑/↓) that share a row with the input
     *  field — at the full 16dp they'd eat the field's width for no legibility gain. */
    compact: Boolean = false,
) {
    val haptics = rememberHyleHaptics()
    val shape = RoundedCornerShape(6.dp)
    val fill = if (enabled && selected) colors.violet else Color.Transparent
    val textColor = when {
        !enabled -> colors.textDisabled
        selected -> colors.onViolet
        else -> TerminalFg
    }
    val borderColor = if (enabled) colors.hairline else colors.textDisabled.copy(alpha = 0.4f)
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(fill, shape)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, onClick = { haptics.tap(); onClick() })
            .padding(horizontal = if (compact) 10.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
            color = textColor,
            maxLines = 1,
        )
    }
}

/**
 * The soft-key row: Esc / Tab / Ctrl / Alt over the four arrows, as Hyle's [HyleKey] caps. Ctrl and
 * Alt are driven by the caller's [mods] through [TerminalSoftKeys] (tap = NEXT, double tap = LOCK,
 * both spelled on the cap and spoken, never colour alone); the others report a press and the
 * caller encodes it with `KeyEncoder` via the session holder. [HyleKey] reads the theme-following
 * Hyle colours, so [colors] (this tab's pinned-dark ramp) is provided over it. Gesture feel, hold
 * repeat and haptics are owner-verified.
 */
@Composable
private fun TerminalSoftKeyRows(
    mods: TerminalSoftKeys.Mods,
    colors: HyleColors,
    onTap: (TerminalSoftKeys.Key) -> Unit,
    onDoubleTap: (TerminalSoftKeys.Key) -> Unit,
) {
    CompositionLocalProvider(LocalHyleColors provides colors) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TerminalSoftKeys.rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { key ->
                        val state = when (key) {
                            TerminalSoftKeys.Key.CTRL -> mods.ctrl
                            TerminalSoftKeys.Key.ALT -> mods.alt
                            else -> null as HyleKeyModifierState?
                        }
                        HyleKey(
                            label = key.label,
                            glyph = null,
                            onPress = { onTap(key) },
                            modifierState = state,
                            onDoubleTap = if (key.isModifier) ({ onDoubleTap(key) }) else null,
                            repeatOnHold = key.repeats,
                            tooltip = key.spoken,
                        )
                    }
                }
            }
        }
    }
}
