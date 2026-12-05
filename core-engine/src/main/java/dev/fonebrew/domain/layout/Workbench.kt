package dev.fonebrew.domain.layout

import dev.fonebrew.domain.layout.LayoutNode.Companion.leaf
import dev.fonebrew.domain.layout.LayoutNode.Companion.split

/**
 * S02: the workbench's pane vocabulary. Only panes that have real content are offered: the editor
 * (the Project facet), the terminal, and the problems/output pane. The wider [PaneKind] set (rail,
 * tree, git, assistant, search) stays in the model for later but is refused here, so a stored layout
 * naming a pane that has no content falls back to the default instead of showing an empty box.
 */
object WorkbenchPanes {
    val ALLOWED: Set<PaneKind> = setOf(PaneKind.EDITOR, PaneKind.TERMINAL, PaneKind.OUTPUT)

    fun title(pane: PaneId): String = when (pane.kind) {
        PaneKind.EDITOR -> if (pane.index > 1) "Editor ${pane.index}" else "Editor"
        PaneKind.TERMINAL -> "Terminal"
        PaneKind.OUTPUT -> "Problems"
        else -> pane.kind.name.lowercase().replaceFirstChar { it.uppercase() }
    }

    /** Placeholder arrangements (like the presets): phone is a column, larger windows put the terminal and problems beside the editor. */
    fun default(screenClass: ScreenClass): PaneLayout = when (screenClass) {
        ScreenClass.PHONE -> PaneLayout(
            split(Axis.COLUMN, leaf(PaneKind.EDITOR) to 0.6f, leaf(PaneKind.TERMINAL) to 0.4f),
            PaneId(PaneKind.EDITOR),
        )
        ScreenClass.TABLET -> PaneLayout(
            split(Axis.ROW, leaf(PaneKind.EDITOR) to 0.6f, split(Axis.COLUMN, leaf(PaneKind.TERMINAL) to 0.6f, leaf(PaneKind.OUTPUT) to 0.4f) to 0.4f),
            PaneId(PaneKind.EDITOR),
        )
        ScreenClass.DESKTOP, ScreenClass.ULTRAWIDE -> PaneLayout(
            split(Axis.ROW, leaf(PaneKind.EDITOR) to 0.55f, split(Axis.COLUMN, leaf(PaneKind.TERMINAL) to 0.55f, leaf(PaneKind.OUTPUT) to 0.45f) to 0.45f),
            PaneId(PaneKind.EDITOR),
        )
    }
}

/** Commands the workbench itself owns, beyond the shared [CommandIds]. Every one is reachable from a visible control, never gesture-only. */
object WorkbenchCommands {
    const val CLOSE_PANE = "pane.close"
    const val FOCUS_NEXT = "pane.next"
    const val FOCUS_PREVIOUS = "pane.previous"
    const val GROW = "pane.grow"
    const val SHRINK = "pane.shrink"
    const val UNDO = "layout.undo"
    const val REDO = "layout.redo"
    const val RESET = "layout.reset"

    data class Spec(val id: String, val label: String)

    /** Shown in the command bar, the context menu and the accessibility actions. */
    val ALL: List<Spec> = listOf(
        Spec(CommandIds.FOCUS_LEFT, "Focus pane to the left"),
        Spec(CommandIds.FOCUS_RIGHT, "Focus pane to the right"),
        Spec(CommandIds.FOCUS_UP, "Focus pane above"),
        Spec(CommandIds.FOCUS_DOWN, "Focus pane below"),
        Spec(FOCUS_NEXT, "Focus next pane"),
        Spec(FOCUS_PREVIOUS, "Focus previous pane"),
        Spec(CommandIds.SPLIT_RIGHT, "Open a pane to the right"),
        Spec(CommandIds.SPLIT_DOWN, "Open a pane below"),
        Spec(CommandIds.TOGGLE_TERMINAL, "Show or hide the terminal"),
        Spec(CommandIds.MAXIMISE, "Maximise or restore this pane"),
        Spec(GROW, "Make this pane larger"),
        Spec(SHRINK, "Make this pane smaller"),
        Spec(CLOSE_PANE, "Close this pane"),
        Spec(UNDO, "Undo layout change"),
        Spec(REDO, "Redo layout change"),
        Spec(RESET, "Reset layout"),
    )
}

/**
 * What a command did, in words the UI can show or announce. [changed] is false for a refusal, and then
 * [message] says why; nothing is ever silently ignored.
 */
data class WorkbenchOutcome(val changed: Boolean, val message: String)

/**
 * One workbench: a layout per display fingerprint, undo/redo, keyboard-reachable edits and
 * persistence. Pure Kotlin over [LayoutStore], so it is JVM-tested. The window can be too small for the
 * layout; [effective] then shows only the focused pane (maximised) and [fits] is false, so a pane is
 * never drawn below its minimum.
 */
class Workbench(
    private val store: LayoutStore,
    initial: DisplayFingerprint,
    private var container: SizeDp,
    private val codec: LayoutCodec = LayoutCodec(),
    private val resizeStepDp: Float = 48f,
) {
    private var fingerprint = initial
    private var history: LayoutHistory
    var restoredFrom: LayoutSource = LayoutSource.PRESET
        private set
    var fallbackReason: String? = null
        private set

    init {
        val loaded = load(initial)
        history = LayoutHistory(loaded)
    }

    val layout: PaneLayout get() = history.current
    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo

    /** The layout actually drawn: the stored one, or just the focused pane when the window cannot hold it. */
    val effective: PaneLayout
        get() = if (layout.arrange(container, honourMaximised = true).fits) layout else layout.copy(maximised = layout.focused)

    val fits: Boolean get() = layout.arrange(container, honourMaximised = false).fits

    fun arranged(): Arranged = effective.arrange(container)

    fun onContainerChanged(size: SizeDp) { container = size }

    /** Display attached/detached or density changed: keep the old one saved, load (or default) the new one. */
    fun onDisplayChanged(next: DisplayFingerprint, size: SizeDp) {
        container = size
        if (next == fingerprint) return
        persist()
        fingerprint = next
        history = LayoutHistory(load(next))
    }

    fun focus(pane: PaneId) {
        if (pane in layout.panes() && pane != layout.focused) {
            history.apply { LayoutEdit.Applied(it.copy(focused = pane)) }
            persist()
        }
    }

    fun resizeDivider(path: List<Int>, index: Int, deltaDp: Float): WorkbenchOutcome =
        edit("Resized.") { it.resizeDivider(path, index, deltaDp, container) }

    fun execute(command: String): WorkbenchOutcome {
        val l = layout
        val f = l.focused
        return when (command) {
            CommandIds.FOCUS_LEFT -> moveFocus(Direction.LEFT)
            CommandIds.FOCUS_RIGHT -> moveFocus(Direction.RIGHT)
            CommandIds.FOCUS_UP -> moveFocus(Direction.UP)
            CommandIds.FOCUS_DOWN -> moveFocus(Direction.DOWN)
            WorkbenchCommands.FOCUS_NEXT -> focusTo(l.focusNext(), "Focused ${WorkbenchPanes.title(l.focusNext().focused)}.")
            WorkbenchCommands.FOCUS_PREVIOUS -> focusTo(l.focusPrevious(), "Focused ${WorkbenchPanes.title(l.focusPrevious().focused)}.")
            CommandIds.SPLIT_RIGHT -> open(Axis.ROW)
            CommandIds.SPLIT_DOWN -> open(Axis.COLUMN)
            CommandIds.TOGGLE_TERMINAL -> toggleTerminal()
            CommandIds.MAXIMISE -> edit(if (l.maximised == f) "Restored." else "Maximised ${WorkbenchPanes.title(f)}.") { it.toggleMaximise(f) }
            WorkbenchCommands.GROW -> edit("Larger.") { it.resizePane(f, resizeStepDp, container) }
            WorkbenchCommands.SHRINK -> edit("Smaller.") { it.resizePane(f, -resizeStepDp, container) }
            WorkbenchCommands.CLOSE_PANE -> edit("Closed ${WorkbenchPanes.title(f)}.") { it.close(f, container) }
            WorkbenchCommands.UNDO -> if (history.undo()) saved("Undid the last layout change.") else WorkbenchOutcome(false, "Nothing to undo.")
            WorkbenchCommands.REDO -> if (history.redo()) saved("Redid the layout change.") else WorkbenchOutcome(false, "Nothing to redo.")
            WorkbenchCommands.RESET -> {
                store.remove(fingerprint.storageKey)
                history.apply { LayoutEdit.Applied(WorkbenchPanes.default(fingerprint.screenClass)) }
                restoredFrom = LayoutSource.PRESET
                fallbackReason = null
                saved("Layout reset.")
            }
            else -> WorkbenchOutcome(false, "That command is not available in the workbench.")
        }
    }

    private fun moveFocus(dir: Direction): WorkbenchOutcome {
        val next = layout.focusDirection(dir, container)
        return if (next.focused == layout.focused) WorkbenchOutcome(false, "No pane ${dir.name.lowercase()} of ${WorkbenchPanes.title(layout.focused)}.")
        else focusTo(next, "Focused ${WorkbenchPanes.title(next.focused)}.")
    }

    private fun focusTo(next: PaneLayout, message: String): WorkbenchOutcome {
        if (next.focused == layout.focused) return WorkbenchOutcome(false, "Only one pane is open.")
        history.apply { LayoutEdit.Applied(next) }
        return saved(message)
    }

    private fun open(axis: Axis): WorkbenchOutcome {
        val f = layout.focused
        val open = layout.panes()
        val newPane = if (f.kind.multi) PaneId(f.kind, (open.filter { it.kind == f.kind }.maxOf { it.index }) + 1)
        else WorkbenchPanes.ALLOWED.firstOrNull { k -> open.none { it.kind == k } }?.let { PaneId(it) }
            ?: return WorkbenchOutcome(false, "Every kind of pane is already open.")
        return edit("Opened ${WorkbenchPanes.title(newPane)}.") { it.split(f, newPane, axis, placeAfter = true, container = container) }
    }

    private fun toggleTerminal(): WorkbenchOutcome {
        val t = PaneId(PaneKind.TERMINAL)
        return if (t in layout.panes()) edit("Terminal hidden.") { it.close(t, container) }
        else edit("Terminal shown.") { it.split(layout.focused, t, Axis.COLUMN, placeAfter = true, container = container) }
    }

    private fun edit(done: String, block: (PaneLayout) -> LayoutEdit): WorkbenchOutcome {
        val r = history.apply(block)
        return when (r) {
            is LayoutEdit.Applied -> saved(done)
            is LayoutEdit.Rejected -> WorkbenchOutcome(false, explain(r.reason))
        }
    }

    private fun saved(message: String): WorkbenchOutcome { persist(); return WorkbenchOutcome(true, message) }

    private fun persist() = store.write(fingerprint.storageKey, codec.encode(layout))

    private fun load(fp: DisplayFingerprint): PaneLayout {
        val raw = store.read(fp.storageKey)
        val default = WorkbenchPanes.default(fp.screenClass)
        if (raw == null) { restoredFrom = LayoutSource.PRESET; fallbackReason = null; return default }
        return when (val r = codec.decode(raw, WorkbenchPanes.ALLOWED)) {
            is DecodeResult.Ok -> { restoredFrom = LayoutSource.STORED; fallbackReason = null; r.layout }
            is DecodeResult.Invalid -> { restoredFrom = LayoutSource.PRESET; fallbackReason = r.reason; default }
        }
    }

    private fun explain(reason: RejectReason): String = when (reason) {
        RejectReason.NO_SUCH_PANE, RejectReason.NO_SUCH_SPLIT -> "That pane is not open."
        RejectReason.DUPLICATE_PANE, RejectReason.SINGLETON_KIND_OPEN -> "That pane is already open."
        RejectReason.WOULD_BREAK_MINIMUM -> "There is not enough room for that. Make the window larger or close a pane."
        RejectReason.LAST_PANE -> "The last pane cannot be closed."
        RejectReason.NO_OP -> "Nothing to change."
    }
}
