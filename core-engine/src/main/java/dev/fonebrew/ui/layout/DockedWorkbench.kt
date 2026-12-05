package dev.fonebrew.ui.layout

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.fonebrew.domain.layout.Axis
import dev.fonebrew.domain.layout.DensityBucket
import dev.fonebrew.domain.layout.DisplayFingerprint
import dev.fonebrew.domain.layout.FocusContext
import dev.fonebrew.domain.layout.LayoutNode
import dev.fonebrew.domain.layout.LayoutStore
import dev.fonebrew.domain.layout.PaneId
import dev.fonebrew.domain.layout.PaneKind
import dev.fonebrew.domain.layout.RectDp
import dev.fonebrew.domain.layout.ShortcutMap
import dev.fonebrew.domain.layout.ShortcutResolution
import dev.fonebrew.domain.layout.SizeDp
import dev.fonebrew.domain.layout.Workbench
import dev.fonebrew.domain.layout.WorkbenchCommands
import dev.fonebrew.domain.layout.WorkbenchPanes

/** [LayoutStore] over SharedPreferences, so each display's layout survives relaunch. */
class SharedPreferencesLayoutStore(context: Context) : LayoutStore {
    private val prefs = context.applicationContext.getSharedPreferences("fonebrew_workbench_layout", Context.MODE_PRIVATE)
    override fun read(key: String): String? = prefs.getString(key, null)
    override fun write(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    override fun remove(key: String) { prefs.edit().remove(key).apply() }
}

/** Process-level home of the one [Workbench], so layout, focus and undo history outlive a tab switch or a display change. */
class WorkbenchHolder(private val store: LayoutStore) {
    private var bench: Workbench? = null
    fun get(fingerprint: DisplayFingerprint, size: SizeDp): Workbench =
        bench?.also { it.onDisplayChanged(fingerprint, size) } ?: Workbench(store, fingerprint, size).also { bench = it }
}

/**
 * S02/S10: the docked panes. Visible controls for every action (a command menu, per-pane buttons, a
 * pane switcher), the same commands on keyboard chords, long-press / secondary-click context menu, and
 * TalkBack custom actions on each pane header -- no action is gesture-only. Pane content is supplied by
 * the caller. Behaviour on a real display, with a keyboard or with TalkBack is owner-verified only.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DockedWorkbench(
    holder: WorkbenchHolder,
    fingerprint: DisplayFingerprint,
    modifier: Modifier = Modifier,
    shortcuts: ShortcutMap = remember { ShortcutMap() },
    paneContent: @Composable (PaneId) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val size = SizeDp(maxWidth.value, maxHeight.value)
        val bench = remember(holder) { holder.get(fingerprint, size) }
        var tick by remember { mutableIntStateOf(0) }
        var status by remember { mutableStateOf("") }
        LaunchedEffect(fingerprint, size) {
            holder.get(fingerprint, size)
            tick++
        }
        // Reading [tick] makes every command below recompose the arrangement.
        @Suppress("UNUSED_EXPRESSION") tick
        fun run(command: String) {
            val outcome = bench.execute(command)
            status = outcome.message
            tick++
        }

        val arranged = bench.arranged()
        val focused = bench.layout.focused
        val ctx = if (focused.kind == PaneKind.TERMINAL) FocusContext.TERMINAL else FocusContext.GENERAL
        val known = remember { WorkbenchCommands.ALL.map { it.id }.toSet() }

        Column(
            Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val native = event.nativeKeyEvent
                    val chord = AndroidKeyMapping.toChord(native.keyCode, native.metaState) ?: return@onPreviewKeyEvent false
                    val resolved = shortcuts.resolve(chord, ctx)
                    if (resolved is ShortcutResolution.Command && resolved.id in known) { run(resolved.id); true } else false
                },
        ) {
            CommandBar(bench, shortcuts, ctx, status, onCommand = ::run, onFocus = { bench.focus(it); tick++ })
            if (!bench.fits) {
                Text(
                    "This window is too small for the whole layout, so only ${WorkbenchPanes.title(focused)} is shown. Use the pane buttons above to switch, or make the window larger.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                for ((pane, rect) in arranged.rects) {
                    PaneFrame(
                        pane = pane,
                        rect = rect,
                        isFocused = pane == focused,
                        onFocus = { bench.focus(pane); tick++ },
                        onCommand = ::run,
                        shortcuts = shortcuts,
                        content = { paneContent(pane) },
                    )
                }
                if (bench.fits && bench.layout.maximised == null) {
                    Dividers(bench.layout.root, arranged.rects) { path, index, delta ->
                        status = bench.resizeDivider(path, index, delta).message
                        tick++
                    }
                }
            }
        }
    }
}

@Composable
private fun CommandBar(
    bench: Workbench,
    shortcuts: ShortcutMap,
    ctx: FocusContext,
    status: String,
    onCommand: (String) -> Unit,
    onFocus: (PaneId) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                dev.fonebrew.ui.develop.WireButton("Commands ▾", onClick = { menu = true })
                CommandMenu(menu, { menu = false }, shortcuts, ctx, onCommand)
            }
            // Pane switcher: the only way to reach a hidden pane in the too-small fallback, and a
            // plain button route to focus for anyone who cannot use arrow chords or a pointer.
            for (pane in bench.layout.panes()) {
                dev.fonebrew.ui.develop.WireButton(
                    WorkbenchPanes.title(pane),
                    selected = pane == bench.layout.focused,
                    onClick = { onFocus(pane) },
                )
            }
        }
        if (status.isNotBlank()) {
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 2.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun CommandMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    shortcuts: ShortcutMap,
    ctx: FocusContext,
    onCommand: (String) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        for (spec in WorkbenchCommands.ALL) {
            val chord = shortcuts.chordFor(spec.id, ctx)?.print()
            DropdownMenuItem(
                text = { Text(spec.label + (chord?.let { "   ($it)" } ?: "")) },
                onClick = { onDismiss(); onCommand(spec.id) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaneFrame(
    pane: PaneId,
    rect: RectDp,
    isFocused: Boolean,
    onFocus: () -> Unit,
    onCommand: (String) -> Unit,
    shortcuts: ShortcutMap,
    content: @Composable () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val title = WorkbenchPanes.title(pane)
    val accent = MaterialTheme.colorScheme.primary
    val ctx = if (pane.kind == PaneKind.TERMINAL) FocusContext.TERMINAL else FocusContext.GENERAL
    Column(
        Modifier
            .offset(rect.x.dp, rect.y.dp)
            .size(rect.width.dp, rect.height.dp)
            .padding(1.dp)
            .border(if (isFocused) 2.dp else 1.dp, if (isFocused) accent else MaterialTheme.colorScheme.outline)
            .focusGroup()
            .onFocusChanged { if (it.hasFocus && !isFocused) onFocus() }
            // Observe presses without consuming them, so a tap on content still works and still focuses the pane.
            .pointerInput(pane) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.type == PointerEventType.Press) {
                            if (e.buttons.isSecondaryPressed) menu = true
                            onFocus()
                        }
                    }
                }
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .combinedClickable(onClick = onFocus, onLongClick = { menu = true })
                .semantics(mergeDescendants = false) {
                    heading()
                    contentDescription = "$title pane"
                    stateDescription = if (isFocused) "focused" else "not focused"
                    // The accessibility-service route to every command, so TalkBack users need no gesture.
                    customActions = WorkbenchCommands.ALL.map { spec ->
                        CustomAccessibilityAction(spec.label) { onFocus(); onCommand(spec.id); true }
                    }
                }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Box {
                dev.fonebrew.ui.develop.WireButton("⋮ Menu", onClick = { onFocus(); menu = true })
                CommandMenu(menu, { menu = false }, shortcuts, ctx) { onFocus(); onCommand(it) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(4.dp)) { content() }
    }
}

/** Drag handles between sibling panes. Each is also operable from the command menu (grow/shrink), so dragging is optional. */
@Composable
private fun Dividers(
    root: LayoutNode,
    rects: Map<PaneId, RectDp>,
    onResize: (path: List<Int>, index: Int, deltaDp: Float) -> Unit,
) {
    val density = LocalDensity.current
    fun bounds(node: LayoutNode): RectDp? = when (node) {
        is LayoutNode.Leaf -> rects[node.pane]
        is LayoutNode.Split -> {
            val kids = node.children.mapNotNull(::bounds)
            if (kids.isEmpty()) null else RectDp(
                kids.minOf { it.x }, kids.minOf { it.y },
                kids.maxOf { it.right } - kids.minOf { it.x }, kids.maxOf { it.bottom } - kids.minOf { it.y },
            )
        }
    }

    @Composable
    fun walk(node: LayoutNode, path: List<Int>) {
        if (node !is LayoutNode.Split) return
        node.children.forEachIndexed { i, child ->
            walk(child, path + i)
            if (i < node.children.lastIndex) {
                val a = bounds(child) ?: return@forEachIndexed
                val whole = bounds(node) ?: return@forEachIndexed
                val row = node.axis == Axis.ROW
                val hit = 24f
                Box(
                    Modifier
                        .offset(
                            x = if (row) (a.right - hit / 2).dp else whole.x.dp,
                            y = if (row) whole.y.dp else (a.bottom - hit / 2).dp,
                        )
                        .size(if (row) hit.dp else whole.width.dp, if (row) whole.height.dp else hit.dp)
                        .semantics { contentDescription = "Resize handle between panes. Use the Commands menu to make the focused pane larger or smaller." }
                        .pointerInput(path, i) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                val px = if (row) drag.x else drag.y
                                onResize(path, i, px / density.density)
                            }
                        },
                ) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .then(if (row) Modifier.width(4.dp).fillMaxSize() else Modifier.height(4.dp).fillMaxWidth())
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    )
                }
            }
        }
    }
    walk(root, emptyList())
}

/** The fingerprint for the window's display: the system's report when available, else a phone-class guess from configuration. */
@Composable
fun rememberWorkbenchFingerprint(): DisplayFingerprint {
    val state = LocalDisplayState.current
    val config = LocalConfiguration.current
    val screenClass = LocalScreenClass.current
    return remember(state, screenClass, config.densityDpi, config.screenWidthDp) {
        state?.fingerprint ?: DisplayFingerprint(0, screenClass, DensityBucket.of(config.densityDpi))
    }
}
