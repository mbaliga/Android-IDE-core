package dev.fonebrew.ui.rooms

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleComposer
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.entity.TaskEntity
import dev.fonebrew.domain.tasks.TaskDue
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.domain.tasks.TaskState
import kotlinx.coroutines.launch

/**
 * The free floor's Product room (CORE_PHASES.md P1 / brief §4.1): a flat To-do list — no
 * projects, tags, or filters, flatness is the feature. (The Watchlist/Watch tab that used to
 * live here, CORE_PHASES.md P2, was pulled — owner call: it belongs in the paid Studio layer,
 * not the free floor.) Replaces [dev.fonebrew.ui.spatial.ProjectRoomSlot]'s prior
 * [dev.fonebrew.ui.spatial.ProjectRoomLocked] fallback. [extraTabs] lets an above-core layer append
 * tabs (e.g. Studio's pitch tab, brief §8.3) without core referencing that code — the S6 seam
 * installs a *variant* of this composable rather than replacing it outright while unentitled
 * (brief §7.2).
 */
@Composable
fun ProductRoomFree(
    onClose: () -> Unit,
    extraTabs: List<Pair<String, @Composable () -> Unit>> = emptyList(),
    /** A search hit's task id (dev.fonebrew.ui.search.SearchOverlay's "open" action) — the
     *  To-do tab scrolls to and briefly highlights this row the moment it's on-screen. `null`
     *  for every non-search entry, so this is additive over the existing tab-bar/spatial-nav
     *  path. */
    highlightTaskId: String? = null,
    /** Called once the scroll-to-target has actually run (or immediately, if there was nothing
     *  to scroll to) — the caller's cue to clear its own `highlightTaskId` so re-opening this
     *  room later, without a new search hit, doesn't replay the same scroll+highlight. Mirrors
     *  [dev.fonebrew.ui.loops.LoopRoom]'s `onInitialLoopConsumed`. */
    onHighlightConsumed: () -> Unit = {},
) {
    BackHandler(onBack = onClose)
    // Defaults to index 0 (To-do) regardless — which is exactly the tab a task hit needs open,
    // so highlightTaskId needs no special-cased tab selection here, only inside TodoTab itself.
    var tab by rememberSaveable { mutableStateOf(0) }
    RoomWithTabs(
        title = if (extraTabs.isEmpty()) "To-do" else "Project",
        tabs = listOf("To-do") + extraTabs.map { it.first },
        selected = tab.coerceIn(0, extraTabs.size),
        onSelect = { tab = it },
        // SpatialRoot's outer Box already reserves the nav-bar with systemBarsPadding(), so only
        // what the keyboard adds beyond it is padded here.
        modifier = Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
    ) {
        val extra = extraTabs.getOrNull(tab - 1)
        if (extra != null) extra.second() else TodoTab(highlightTaskId = highlightTaskId, onHighlightConsumed = onHighlightConsumed)
    }
}

/**
 * §8.1: composer pinned top; circle checkbox (outline → filled violet + strike, ~300ms);
 * long-press drag reorder (fractional [TaskOrdering]); swipe → done with undo; done items
 * sink to a collapsed "Done" section. Due renders relative, overdue = high-luminance
 * violet + glyph + label — never red (§1.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodoTab(highlightTaskId: String? = null, onHighlightConsumed: () -> Unit = {}) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val store = container.taskStore
    val tasks by store.tasks.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val snackbarHost = remember { SnackbarHostState() }
    var doneExpanded by remember { mutableStateOf(false) }
    var composerText by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<TaskEntity?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    val active = tasks.filter { it.state != TaskState.DONE }.sortedBy { it.orderKey }
    val done = tasks.filter { it.state == TaskState.DONE }.sortedByDescending { it.doneAt }

    // A highlighted task's own state can start it collapsed into Done — expand it the moment
    // `tasks` confirms that's where it lives, so the scroll-to below has a real row to land on.
    // (A search hit for a done task is exactly the case this section exists to reach — a
    // completed task is still findable, and now openable.)
    LaunchedEffect(highlightTaskId, done) {
        if (highlightTaskId != null && done.any { it.id == highlightTaskId }) doneExpanded = true
    }

    // Optimistic order for the active list while a drag is in flight — the store's own
    // Flow is the source of truth once the drag commits.
    var dragOrder by remember { mutableStateOf<List<TaskEntity>?>(null) }
    LaunchedEffect(active.map { it.id }) { dragOrder = null }
    val displayActive = dragOrder ?: active

    // Scrolls to a search hit's row once it's actually laid out: item indices below depend on
    // displayActive's size and whether the done section is expanded, both computed above, so this
    // re-runs (harmlessly — animateScrollToItem on an already-visible index is a no-op-ish scroll)
    // whenever either changes, not just once on first composition.
    LaunchedEffect(highlightTaskId, displayActive, done, doneExpanded) {
        val target = highlightTaskId ?: return@LaunchedEffect
        val activeIndex = displayActive.indexOfFirst { it.id == target }
        val index = when {
            activeIndex >= 0 -> activeIndex
            doneExpanded -> {
                val doneIndex = done.indexOfFirst { it.id == target }
                if (doneIndex < 0) return@LaunchedEffect
                displayActive.size + 1 + doneIndex // +1 skips the "Done (N)" header row
            }
            else -> return@LaunchedEffect
        }
        listState.animateScrollToItem(index)
        // The scroll actually ran — safe to tell the caller this id is handled. Consuming here
        // (not from TaskRow's own fade, which runs on a fixed timer regardless of whether this
        // effect ever found the row) is what stops a later reopen of this room, with no new
        // search hit, from replaying the same scroll — see onHighlightConsumed's KDoc.
        onHighlightConsumed()
    }

    /** Changes the list, and says so when that can't be kept. */
    fun change(work: suspend () -> Unit) = scope.launch {
        try { work() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { dragOrder = null; snackbarHost.showSnackbar(dev.fonebrew.domain.net.Trouble.of(e, "That couldn't be kept. Try again.")) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHost) { Snackbar(it) } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            HyleComposer(
                value = composerText,
                onValueChange = { composerText = it },
                placeholder = "Add a task",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                trailing = {
                    HyleGlyphButton(
                        HyleGlyph.ADD, "Add task",
                        {
                            val title = composerText.trim()
                            if (title.isNotEmpty()) {
                                change { store.create(title); if (composerText.trim() == title) composerText = "" }
                            }
                        },
                        enabled = composerText.isNotBlank(), filled = composerText.isNotBlank(),
                    )
                },
            )

            if (tasks.isEmpty()) {
                Text(
                    "Nothing to do yet.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = LocalHyleColors.current.textMid,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
            }

            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(displayActive, key = { it.id }) { task ->
                    TaskRow(
                        task = task,
                        highlighted = task.id == highlightTaskId,
                        onToggle = {
                            change {
                                store.toggleDone(task)
                                val result = snackbarHost.showSnackbar("Marked done", actionLabel = "Undo")
                                if (result == SnackbarResult.ActionPerformed) store.setState(task, task.state)
                            }
                        },
                        onEdit = { editing = task },
                        onDragStart = { dragOrder = active },
                        onDragMove = { deltaIndex ->
                            val list = (dragOrder ?: active).toMutableList()
                            val from = list.indexOfFirst { it.id == task.id }
                            val to = (from + deltaIndex).coerceIn(0, list.lastIndex)
                            if (from != -1 && from != to) {
                                val item = list.removeAt(from)
                                list.add(to, item)
                                dragOrder = list
                            }
                        },
                        onDragEnd = {
                            val list = dragOrder ?: active
                            val idx = list.indexOfFirst { it.id == task.id }
                            if (idx != -1) {
                                val before = list.getOrNull(idx - 1)?.orderKey
                                val after = list.getOrNull(idx + 1)?.orderKey
                                if (list.map { it.id } == active.map { it.id }) dragOrder = null else change { store.reorder(task, before, after) }
                            }
                        },
                        onDragCancel = { dragOrder = null },
                    )
                }

                if (done.isNotEmpty()) {
                    item(key = "done-header") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { doneExpanded = !doneExpanded }
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Done, ${done.size}",
                                style = MaterialTheme.typography.titleSmall,
                                color = LocalHyleColors.current.textMid,
                                modifier = Modifier.weight(1f),
                            )
                            HyleGlyphIcon(if (doneExpanded) HyleGlyph.UP else HyleGlyph.DOWN, LocalHyleColors.current.textMid, size = 18.dp)
                        }
                    }
                    if (doneExpanded) {
                        items(done, key = { it.id }) { task ->
                            TaskRow(
                                task = task,
                                highlighted = task.id == highlightTaskId,
                                onToggle = { change { store.toggleDone(task) } },
                                onEdit = { editing = task },
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { task ->
        TaskSheet(
            task,
            onRename = { name -> change { store.rename(task, name) }; editing = null },
            // Picking a day closes the sheet, so words changed before it are kept as well.
            onDue = { name, at ->
                change {
                    if (name.isNotEmpty() && name != task.title) store.rename(task, name)
                    store.setDueAt(task, at)
                }
                editing = null
            },
            onDelete = {
                editing = null
                change {
                    val was = tasks.firstOrNull { it.id == task.id } ?: task
                    store.delete(was)
                    if (snackbarHost.showSnackbar("Deleted", actionLabel = "Undo") == SnackbarResult.ActionPerformed) store.putBack(was)
                }
            },
            onDismiss = { editing = null },
        )
    }
}

/** One task: its words, when it is due, and a way to drop it. */
@Composable
private fun TaskSheet(
    task: TaskEntity,
    onRename: (String) -> Unit,
    onDue: (name: String, at: Long?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(task.id) { mutableStateOf(task.title) }
    ChatSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            HyleField(value = name, onValueChange = { name = it }, label = "Task", singleLine = false, modifier = Modifier.fillMaxWidth())
            HylePill("Save", { onRename(name.trim()) }, enabled = name.isNotBlank() && name.trim() != task.title)
            SettingsChoice(
                "Due",
                listOf(0 to "Today", 1 to "Tomorrow", 7 to "In a week", null to "No date"),
                selected = if (task.dueAt == null) null else -1,
                onSelect = { days -> onDue(name.trim(), days?.let(::endOfDayIn)) },
            )
        }
        SheetRow("Delete this task", HyleGlyph.DELETE, onClick = onDelete)
    }
}

/** The last minute of the day [days] from now, in this phone's own time. */
private fun endOfDayIn(days: Int): Long {
    val zone = java.time.ZoneId.systemDefault()
    return java.time.LocalDate.now(zone).plusDays(days.toLong()).atTime(23, 59).atZone(zone).toInstant().toEpochMilli()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskRow(
    task: TaskEntity,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    /** True for exactly the row a search hit opened this room onto — see [ProductRoomFree]'s
     *  `highlightTaskId`. Fades out on its own after [HIGHLIGHT_MILLIS] rather than staying lit
     *  forever, the same "arrived here, now it's just a normal row" behaviour S9 continuity gives
     *  a chat's find-in-conversation highlight. */
    highlighted: Boolean = false,
    onDragStart: () -> Unit = {},
    onDragMove: (Int) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onDragCancel: () -> Unit = {},
) {
    // A swipe and a drag keep what they were first given for as long as the row is there, so they look these up each time.
    val toggle by rememberUpdatedState(onToggle)
    val dragStart by rememberUpdatedState(onDragStart); val dragMove by rememberUpdatedState(onDragMove)
    val dragEnd by rememberUpdatedState(onDragEnd); val dragCancel by rememberUpdatedState(onDragCancel)
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value != SwipeToDismissBoxValue.Settled) toggle()
            false // the row's own state (not swipe offset) reflects done-ness; snap back
        },
    )
    // Keyed on task.id alone, not on the live `highlighted` value: the caller consumes
    // highlightTaskId (clearing it) the moment the scroll-to above runs, which would otherwise
    // flip `highlighted` back to false mid-animation and cut the fade short before it's visible.
    // Reading `highlighted` once, at the moment this row's coroutine launches, is what makes the
    // full show-then-fade sequence independent of that immediate consumption.
    var showHighlight by remember(task.id) { mutableStateOf(false) }
    LaunchedEffect(task.id) {
        if (!highlighted) return@LaunchedEffect
        showHighlight = true
        kotlinx.coroutines.delay(HIGHLIGHT_MILLIS)
        showHighlight = false
    }
    val rowBackground by animateColorAsState(
        if (showHighlight) LocalHyleColors.current.violetDim else LocalHyleColors.current.ink,
        label = "task-row-highlight",
    )
    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(LocalHyleColors.current.violetDim).padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterStart,
            ) { Text("Done", color = LocalHyleColors.current.violet) }
        },
    ) {
        var rowOffsetIndex by remember { mutableStateOf(0) }
        Row(
            Modifier
                .fillMaxWidth()
                .background(rowBackground)
                .zIndex(if (rowOffsetIndex != 0) 1f else 0f)
                .pointerInput(task.id) {
                    var accumulated = 0f
                    detectDragGesturesAfterLongPress(
                        onDragStart = { dragStart() },
                        onDragEnd = { accumulated = 0f; rowOffsetIndex = 0; dragEnd() },
                        onDragCancel = { accumulated = 0f; rowOffsetIndex = 0; dragCancel() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            accumulated += dragAmount.y
                            val rowHeightPx = 64.dp.toPx()
                            val steps = (accumulated / rowHeightPx).toInt()
                            if (steps != 0) {
                                dragMove(steps)
                                accumulated -= steps * rowHeightPx
                                rowOffsetIndex += steps
                            }
                        },
                    )
                }
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TaskCheckbox(checked = task.state == TaskState.DONE, onClick = onToggle)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Change this task", onClick = onEdit)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = LocalHyleColors.current.textHigh,
                    textDecoration = if (task.state == TaskState.DONE) TextDecoration.LineThrough else null,
                )
                task.dueAt?.let { due ->
                    val label = TaskDue.label(due, System.currentTimeMillis())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (label.overdue) {
                            Text(
                                "▲ ",
                                color = LocalHyleColors.current.violet,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Text(
                            label.text,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (label.overdue) {
                                LocalHyleColors.current.violet
                            } else {
                                LocalHyleColors.current.textMid
                            },
                        )
                    }
                }
            }
        }
    }
}

/** How long a search-hit row's highlight tint stays lit before fading back to normal. */
private const val HIGHLIGHT_MILLIS = 2_000L

/** The round disc that marks a task done: a 48dp target, and a check mark so state isn't colour alone. */
@Composable
private fun TaskCheckbox(checked: Boolean, onClick: () -> Unit) {
    val c = LocalHyleColors.current
    val fill by animateColorAsState(if (checked) c.textHigh else Color.Transparent, label = "checkbox-fill")
    Box(
        Modifier.size(48.dp).toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() }),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(fill).border(1.5.dp, if (checked) c.textHigh else c.textMid, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) HyleGlyphIcon(HyleGlyph.CHECK, c.ink, size = 16.dp)
        }
    }
}
