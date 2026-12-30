package dev.fonebrew.ui.spatial

import dev.fonebrew.ui.rooms.SettingsTab
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.fonebrew.domain.a11y.Depth
import dev.fonebrew.domain.a11y.Room
import dev.fonebrew.domain.a11y.SpatialLinearization
import dev.fonebrew.domain.a11y.SpatialPosition
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.ui.docs.PlacesSheet
import dev.fonebrew.ui.ChatScreen
import dev.fonebrew.ui.ChatViewModel
import dev.fonebrew.ui.rooms.ChatsRoom
import dev.fonebrew.ui.rooms.LocalOpenMap
import dev.fonebrew.ui.rooms.ProductRoomFree
import dev.fonebrew.ui.rooms.SettingsRoom
import dev.fonebrew.ui.rooms.TreeRoom
import dev.fonebrew.widget.WidgetDestination
import dev.fonebrew.ui.search.SearchOverlay
import dev.fonebrew.ui.search.SearchViewModel
import androidx.compose.foundation.border
import com.asystemofcells.hyle.theme.LocalHyleColors
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The spatial shell (redesign brief §1–§3, plus the owner's centre-view correction):
 * the centre is home; Chats parks off the left edge, Settings off the right, Project
 * top, Develop bottom, and the z-axis is a semantic zoom — pinch back for the Tree
 * (the 30 000 ft view), pinch deeper for Loops (the microscopic one). **Rooms are
 * navigated spatially only** — edge drags and pinches, no room tab bar; the tab
 * metaphor is weaker than the room metaphor, so the earlier six-slot BottomNavBar is
 * gone. The centre's own lenses (Chat / Terminal / Tasks) are ChatScreen's OWN tab row,
 * scoped to the chat card — this shell mounts no persistent bar of its own. (The old
 * bottom [CenterViewTabBar] is deleted — it duplicated ChatScreen's tabs in every room,
 * and its "Terminal" was a read-only transcript lens wearing the real shell's name;
 * owner report 2026-08-21: "two terminals, idk how to use either of them / why are the
 * main chat's three tabs visible everywhere I go?")
 *
 * Motion: every transition is finger-driven 1:1 and interruptible; release
 * settles on an eased cubic-bezier (0.4, 0, 0.2, 1), ~320 ms, no spring. Room
 * reveal is lift-and-part: the incoming room fills the screen while the live
 * Chat pane lifts (shadow, ~90% scale, rounded corners) and parks — still
 * visible, still the way back. Translation uses a placement offset (not just a
 * graphics layer) so touch targets travel with the card.
 */

/** Which room a settle should land in. The four edges + the two z-axis depths. */
enum class SpatialTarget { HOME, CHATS, SETTINGS, PROJECT, DEVELOP, TREE, LOOPS }

/** Where the three axes rest for a room. Opening one always sends the other two home, so two rooms
 *  can never be open on top of each other. */
data class AxisGoal(val h: Float, val v: Float, val z: Float) {
    companion object {
        fun of(target: SpatialTarget): AxisGoal = when (target) {
            SpatialTarget.HOME -> AxisGoal(0f, 0f, 0f)
            SpatialTarget.CHATS -> AxisGoal(1f, 0f, 0f)
            SpatialTarget.SETTINGS -> AxisGoal(-1f, 0f, 0f)
            SpatialTarget.PROJECT -> AxisGoal(0f, 1f, 0f)
            SpatialTarget.DEVELOP -> AxisGoal(0f, -1f, 0f)
            SpatialTarget.TREE -> AxisGoal(0f, 0f, 1f)
            SpatialTarget.LOOPS -> AxisGoal(0f, 0f, -1f)
        }
    }
}

class SpatialController(
    private val scope: CoroutineScope,
    private val onSettle: () -> Unit = {},
    /** The room to come back to after a rotation or a process restart. */
    initial: SpatialTarget = SpatialTarget.HOME,
) {
    private val start = AxisGoal.of(initial)

    /** -1 = Settings (right) … 0 = home … +1 = Chats (left). */
    val h = Animatable(start.h)

    /** -1 = Dev tools (bottom) … 0 = home … +1 = Project planning (top). */
    val v = Animatable(start.v)

    /** -1 = Loops (pinch OUT / zoom in) … 0 = thread … +1 = Tree (pinch IN / zoom out). */
    val z = Animatable(start.z)

    var viewport = IntSize(1, 1)

    /** The brief's settle: ease-in-out cubic-bezier, no overshoot. */
    private val settleSpec = tween<Float>(durationMillis = 320, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f))

    private var lastHDelta = 0f
    private var lastVDelta = 0f

    val atHome: Boolean get() = abs(h.value) < 0.01f && abs(v.value) < 0.01f && abs(z.value) < 0.01f
    val openRoom: SpatialTarget
        get() = when {
            h.value >= 0.999f -> SpatialTarget.CHATS
            h.value <= -0.999f -> SpatialTarget.SETTINGS
            v.value >= 0.999f -> SpatialTarget.PROJECT
            v.value <= -0.999f -> SpatialTarget.DEVELOP
            z.value >= 0.999f -> SpatialTarget.TREE
            z.value <= -0.999f -> SpatialTarget.LOOPS
            else -> SpatialTarget.HOME
        }

    fun dragH(deltaPx: Float, min: Float, max: Float) {
        lastHDelta = deltaPx
        val next = (h.value + deltaPx / viewport.width).coerceIn(min, max)
        scope.launch { h.snapTo(next) }
    }

    fun settleH() {
        val value = h.value
        val target = when {
            abs(lastHDelta) > 2f -> if (lastHDelta > 0) {
                if (value >= 0f) 1f else 0f
            } else {
                if (value <= 0f) -1f else 0f
            }
            else -> when {
                value > 0.5f -> 1f
                value < -0.5f -> -1f
                else -> 0f
            }
        }
        val clamped = if (value in -0.001f..0.001f) 0f else target
        scope.launch { h.animateTo(clamped, settleSpec) }
        onSettle()
    }

    fun dragV(deltaPx: Float, min: Float, max: Float) {
        lastVDelta = deltaPx
        // deltaPx is the finger's screen-y delta (positive = downward). Dragging down
        // from the top edge opens Project (+); dragging up from the bottom opens Dev (−).
        val next = (v.value + deltaPx / (viewport.height * 0.7f)).coerceIn(min, max)
        scope.launch { v.snapTo(next) }
    }

    fun settleV() {
        val value = v.value
        val target = when {
            abs(lastVDelta) > 2f -> if (lastVDelta > 0) {
                if (value >= 0f) 1f else 0f
            } else {
                if (value <= 0f) -1f else 0f
            }
            else -> when {
                value > 0.5f -> 1f
                value < -0.5f -> -1f
                else -> 0f
            }
        }
        val clamped = if (value in -0.001f..0.001f) 0f else target
        scope.launch { v.animateTo(clamped, settleSpec) }
        onSettle()
    }

    fun dragZTo(value: Float) {
        scope.launch { z.snapTo(value.coerceIn(-1f, 1f)) }
    }

    /** Settle the z-axis to the nearest depth — Loops (−1), thread (0), Tree (+1). */
    fun settleZ() {
        val target = when {
            z.value > 0.5f -> 1f
            z.value < -0.5f -> -1f
            else -> 0f
        }
        scope.launch { z.animateTo(target, settleSpec) }
        onSettle()
    }

    fun open(target: SpatialTarget) {
        val goal = AxisGoal.of(target)
        scope.launch { h.animateTo(goal.h, settleSpec) }
        scope.launch { v.animateTo(goal.v, settleSpec) }
        scope.launch { z.animateTo(goal.z, settleSpec) }
    }

    fun closeAll() = open(SpatialTarget.HOME)
}

/** How much of the lifted chat stays in view beside an open room: enough to see and to grab. */
private val PARKED_BAND = 28.dp

@Composable
fun SpatialRoot() {
    val chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.Factory)
    val searchViewModel: SearchViewModel = viewModel(factory = SearchViewModel.Factory)
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val scope = rememberCoroutineScope()
    val haptics = com.asystemofcells.hyle.cells.rememberHyleHaptics()
    var savedRoom by rememberSaveable { mutableStateOf(SpatialTarget.HOME.name) }
    val controller = remember {
        SpatialController(scope, onSettle = haptics::settle, initial = SpatialTarget.valueOf(savedRoom))
    }
    val settledRoom = controller.openRoom
    LaunchedEffect(settledRoom) { savedRoom = settledRoom.name }
    // Each room keeps its tab, its scroll and its half-typed text while you are in another one.
    val rooms = rememberSaveableStateHolder()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var mapOpen by rememberSaveable { mutableStateOf(false) }
    val openMap = remember { { mapOpen = true } }
    // S9 continuity: text handed from an opened search result to that chat's find bar, held
    // here because the overlay is torn down the moment the conversation opens.
    var pendingFind by remember { mutableStateOf<String?>(null) }
    // Same continuity shape as pendingFind, for the two non-conversation result kinds a search
    // hit can now open: a loop id LoopRoom loads once it settles into view, and a task id
    // ProductRoomFree's To-do tab scrolls to and highlights. Each is consumed (set back to null)
    // by the room that used it, exactly like ChatScreen consumes pendingFind.
    var pendingLoopId by remember { mutableStateOf<String?>(null) }
    var pendingDocId by remember { mutableStateOf<String?>(null) }
    var pendingTaskId by remember { mutableStateOf<String?>(null) }
    // Global hardware-keyboard shortcut (§11.1, WP13's reachable subset): Ctrl+K opens/closes
    // search from anywhere. Deliberately the ONLY key this root intercepts — everything else is
    // left unconsumed so it still reaches whatever text field has focus (the chat composer, a
    // search field, etc.). Hardware-keyboard behaviour is owner-verified only, same as every
    // other runtime surface in this repo — there is no device/BT-keyboard in this container.
    val rootFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { rootFocusRequester.requestFocus() }

    // §7: content shared/selected into the app lands in the composer — go home. (ChatScreen's
    // own intake handler switches its tab row to the Chat lens, the one with a composer.)
    val intake by chatViewModel.intake.collectAsState()
    LaunchedEffect(intake) {
        if (intake != null) { searchOpen = false; mapOpen = false; controller.closeAll() }
    }

    // Home-screen widget taps (docs/widgets.md): MainActivity parks the route in the container;
    // act on it once, with the same open()/state this shell already uses for its own entry points.
    var composerRequest by remember { mutableStateOf(false) }
    var developTabRequest by remember { mutableStateOf<Int?>(null) }
    var settingsTabRequest by remember { mutableStateOf<SettingsTab?>(null) }
    val widgetRoute by container.widgetRoutes.pending.collectAsState()
    LaunchedEffect(widgetRoute) {
        val route = container.widgetRoutes.consume() ?: return@LaunchedEffect
        searchOpen = false
        mapOpen = false
        controller.closeAll()
        when (route.destination) {
            WidgetDestination.NEW_CHAT -> {
                chatViewModel.newChat()
                composerRequest = true
            }
            WidgetDestination.CHAT -> composerRequest = true
            WidgetDestination.CHATS -> controller.open(SpatialTarget.CHATS)
            WidgetDestination.TASKS -> {
                pendingTaskId = route.taskId
                controller.open(SpatialTarget.PROJECT)
            }
            WidgetDestination.AGENT_REVIEW -> {
                developTabRequest = dev.fonebrew.ui.develop.DEVELOP_TAB_AGENT
                controller.open(SpatialTarget.DEVELOP)
            }
            WidgetDestination.PROJECTS -> {
                developTabRequest = dev.fonebrew.ui.develop.DEVELOP_TAB_PROJECT
                controller.open(SpatialTarget.DEVELOP)
            }
            WidgetDestination.LOOPS -> controller.open(SpatialTarget.LOOPS)
            WidgetDestination.MODELS -> {
                settingsTabRequest = SettingsTab.MODELS
                controller.open(SpatialTarget.SETTINGS)
            }
            WidgetDestination.SETTINGS -> {
                settingsTabRequest = SettingsTab.GENERAL
                controller.open(SpatialTarget.SETTINGS)
            }
        }
    }

    val hProgress = controller.h.value
    val vProgress = controller.v.value
    val zProgress = controller.z.value
    val anyRoom = abs(hProgress) > 0.001f || abs(vProgress) > 0.001f

    // Both z-axis views — pinch-IN to Tree (zProgress > 0) and pinch-OUT to Loops
    // (zProgress < 0) — need Back wired the same way; otherwise Back does nothing
    // useful (backgrounds the app) from whichever direction is missing.
    BackHandler(enabled = anyRoom || abs(zProgress) > 0.001f) { controller.closeAll() }
    // At home on a non-default lens, Back first returns to the Chat lens — that handler lives
    // in ChatScreen now, beside the tab state it resets (gated on atHome so this room-closing
    // handler still wins whenever a room is open).

    // a11y (Doc 00 §3.5): the spatial model is invisible to a screen reader, so announce the
    // settled room as a polite live region. We map the gesture progress to the pure
    // domain Room/Depth and let SpatialLinearization phrase the announcement; the string only
    // changes when a room actually settles (|progress| > 0.5), so TalkBack isn't spammed mid-drag.
    val spatialPos = SpatialPosition(
        room = when {
            hProgress > 0.5f -> Room.CONVERSATIONS
            hProgress < -0.5f -> Room.SETTINGS
            vProgress > 0.5f -> Room.PROJECT
            vProgress < -0.5f -> Room.DEVELOP
            else -> Room.CHAT
        },
        depth = when {
            zProgress > 0.5f -> Depth.TREE
            zProgress < -0.5f -> Depth.LOOPS
            else -> Depth.ORIGIN
        },
    )

    val density = androidx.compose.ui.platform.LocalDensity.current
    val bandPx = with(density) { PARKED_BAND.toPx() }
    val edgePx = with(density) { 56.dp.toPx() }
    val ac = LocalHyleColors.current

    CompositionLocalProvider(LocalOpenMap provides openMap) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ac.ink)
            .systemBarsPadding()
            .onSizeChanged { controller.viewport = it }
            .spatialEdgeDrag(controller, edgePx)
            .focusRequester(rootFocusRequester)
            .focusTarget()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.K) {
                    searchOpen = !searchOpen
                    true
                } else {
                    false
                }
            },
    ) {
        // Screen-reader room announcer: an invisible polite live region whose description is
        // the linearized room announcement. It re-announces only when [spatialPos] settles.
        Box(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = SpatialLinearization.announce(spatialPos)
            },
        )

        val w = controller.viewport.width.toFloat()
        val hgt = controller.viewport.height.toFloat()
        val scale = 1f - 0.10f * max(abs(hProgress), abs(vProgress))
        // Park distance leaves exactly the grabbable band on-screen at p=1.
        fun parkDistance(extent: Float) = extent * (1f + scale) / 2f - bandPx

        // ── Rooms, beneath the home card. Each room insets itself by the
        // parked card's band on the side the card occupies, so the band never
        // covers room content (titles, form fields, actions). ───────────────
        if (hProgress > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .offset { IntOffset((-w * (1f - hProgress)).roundToInt(), 0) }
                    .padding(end = PARKED_BAND),
            ) {
                rooms.SaveableStateProvider("chats") {
                    ChatsRoom(
                        viewModel = chatViewModel,
                        onClose = { controller.closeAll() },
                        onOpenSearch = { searchOpen = true },
                        onLoopFromDocument = { id -> pendingDocId = id; controller.open(SpatialTarget.LOOPS) },
                    )
                }
            }
        }
        if (hProgress < -0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .offset { IntOffset((w * (1f + hProgress)).roundToInt(), 0) }
                    .padding(start = PARKED_BAND),
            ) {
                rooms.SaveableStateProvider("settings") {
                    SettingsRoom(
                        onShowSpatialMap = { container.sessionStore.setSpatialMapSeen(false) },
                        tabRequest = settingsTabRequest,
                        onTabRequestConsumed = { settingsTabRequest = null },
                        onOpenTerminal = {
                            developTabRequest = dev.fonebrew.ui.develop.DEVELOP_TAB_TERMINAL
                            controller.open(SpatialTarget.DEVELOP)
                        },
                    )
                }
            }
        }
        // Top room — Project planning. Slides down from above as v → +1; the card
        // parks downward, so inset the bottom band.
        if (vProgress > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .offset { IntOffset(0, (-hgt * (1f - vProgress)).roundToInt()) }
                    .padding(bottom = PARKED_BAND),
            ) {
                // S6 seam: the paid Studio installs the real Project room; the open core
                // shows the free To-do floor. Core never references ProjectRoom directly.
                // A task-hit's highlight only ever reaches the free floor's own fallback —
                // ProjectRoomSlot's installed-content signature is fixed at (onClose) -> Unit
                // (a Studio-repo contract this repo doesn't own), so a Studio-installed room
                // simply doesn't get pendingTaskId; it keeps whatever navigation it has of its own.
                rooms.SaveableStateProvider("project") {
                    (
                        ProjectRoomSlot.content ?: { onClose ->
                            ProductRoomFree(
                                onClose,
                                highlightTaskId = pendingTaskId,
                                onHighlightConsumed = { pendingTaskId = null },
                            )
                        }
                    )(
                        { controller.closeAll() },
                    )
                }
            }
        }
        // Bottom room — dev tools. Slides up from below as v → −1; the card parks up.
        if (vProgress < -0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .offset { IntOffset(0, (hgt * (1f + vProgress)).roundToInt()) }
                    .padding(top = PARKED_BAND),
            ) {
                rooms.SaveableStateProvider("develop") {
                    dev.fonebrew.ui.develop.DevelopRoom(
                        onClose = { controller.closeAll() },
                        onOpenLoops = { controller.open(SpatialTarget.LOOPS) },
                        tabRequest = developTabRequest,
                        onTabRequestConsumed = { developTabRequest = null },
                        onOpenChat = { root -> chatViewModel.openConversation(root); controller.closeAll() },
                    )
                }
            }
        }

        // ── The home card: live chat, lifted and parked when a room is open ─
        val tx = (hProgress * parkDistance(w)).roundToInt()
        // +v (Project, top) parks the card down; −v (Dev, bottom) parks it up.
        val ty = (vProgress * parkDistance(hgt)).roundToInt()
        val lift = max(abs(hProgress), abs(vProgress))
        val cardShape = RoundedCornerShape((20f * lift).dp)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(tx, ty) }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    shadowElevation = 24f * lift
                    shape = cardShape
                    clip = lift > 0.001f
                    alpha = 1f - 0.6f * abs(zProgress)
                }
                // A thin edge appears as the card lifts: on a dark ground shadow alone has no contrast.
                .border(1.dp, ac.outline.copy(alpha = ac.outline.alpha * lift), cardShape)
                .background(ac.ink, cardShape),
        ) {
            ChatScreen(
                viewModel = chatViewModel,
                threadModifier = Modifier.spatialPinch(controller),
                onOpenModels = { settingsTabRequest = SettingsTab.MODELS; controller.open(SpatialTarget.SETTINGS) },
                onOpenChats = { controller.open(SpatialTarget.CHATS) },
                onOpenSettings = { controller.open(SpatialTarget.SETTINGS) },
                onOpenTree = { controller.open(SpatialTarget.TREE) },
                onOpenTerminal = {
                    developTabRequest = dev.fonebrew.ui.develop.DEVELOP_TAB_TERMINAL
                    controller.open(SpatialTarget.DEVELOP)
                },
                onOpenWork = { kind ->
                    if (kind == "loop") controller.open(SpatialTarget.LOOPS)
                    else { developTabRequest = (if (kind == "agent") dev.fonebrew.ui.develop.DEVELOP_TAB_AGENT else dev.fonebrew.ui.develop.DEVELOP_TAB_PROJECT); controller.open(SpatialTarget.DEVELOP) }
                },
                onOpenProjects = { taskId ->
                    pendingTaskId = taskId
                    controller.open(SpatialTarget.PROJECT)
                },
                findRequest = pendingFind,
                onFindRequestConsumed = { pendingFind = null },
                onSearchAllChats = { query ->
                    searchViewModel.onQueryChange(query)
                    searchOpen = true
                },
                // The `atHome` fact that already gates spatialPinch's own drag capture:
                // ChatScreen uses it to hide the ThreadRail whenever a room is open (WP5)
                // and to keep its own tab-reset BackHandler from shadowing room-close.
                atHome = controller.atHome,
                composerRequest = composerRequest,
                onComposerRequestConsumed = { composerRequest = false },
                onLoopFromDocument = { id -> pendingDocId = id; controller.open(SpatialTarget.LOOPS) },
            )
            // While parked, the card is one big return affordance: tap or drag
            // it home; nothing inside it should react. A scrim quiets the
            // card's own content (so it can't read as overlap) and a grip pill
            // marks the visible band as grabbable.
            if (anyRoom) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(10f)
                        .returnDrag(controller)
                        .background(ac.ink.copy(alpha = 0.62f * lift)),
                ) {
                    val grip = Modifier.background(ac.textMid.copy(alpha = 0.9f * lift), RoundedCornerShape(2.dp))
                    when {
                        // Card parked right (Chats open): band = card's left edge.
                        hProgress > 0.01f -> Box(
                            Modifier.align(Alignment.CenterStart).padding(start = 12.dp)
                                .size(width = 4.dp, height = 48.dp).then(grip),
                        )
                        // Card parked left (Settings open): band = card's right edge.
                        hProgress < -0.01f -> Box(
                            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)
                                .size(width = 4.dp, height = 48.dp).then(grip),
                        )
                        // Card parked down (Project/top open): band = card's bottom edge.
                        vProgress > 0.01f -> Box(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                                .size(width = 48.dp, height = 4.dp).then(grip),
                        )
                        // Card parked up (Dev/bottom open): band = card's top edge.
                        else -> Box(
                            Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                                .size(width = 48.dp, height = 4.dp).then(grip),
                        )
                    }
                }
            }
        }

        // ── Tree: pinch IN (zoom out) — the whole conversation at once ─────
        if (zProgress > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = zProgress
                        val s = 1.15f - 0.15f * zProgress
                        scaleX = s
                        scaleY = s
                    }
                    .background(ac.ink)
                    .spatialPinch(controller),
            ) {
                TreeRoom(
                    viewModel = chatViewModel,
                    onNodeChosen = { controller.closeAll() },
                )
            }
        }

        // ── Loops: pinch OUT (zoom in) — descend into this level's loops ───
        if (zProgress < -0.001f) {
            val d = -zProgress // 0 → 1 as we descend
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = d
                        val s = 0.9f + 0.1f * d // grows in as you zoom in
                        scaleX = s
                        scaleY = s
                    }
                    // No pinch here: the loop canvas needs two fingers for itself. Back and the map lead out.
                    .background(ac.ink),
            ) {
                dev.fonebrew.ui.loops.LoopRoom(
                    onClose = { controller.closeAll() },
                    initialLoopId = pendingLoopId,
                    onInitialLoopConsumed = { pendingLoopId = null },
                    initialDocId = pendingDocId,
                    onInitialDocConsumed = { pendingDocId = null },
                    onAskDocument = { doc -> chatViewModel.askAbout(doc); controller.closeAll() },
                    onOpenChat = { root -> chatViewModel.openConversation(root); controller.closeAll() },
                )
            }
        }

        // ── Edge hints: thin marks where a room can be pulled in. Drawn only, so they never take a
        // tap from the composer or the header beneath them; the map button is the tap way in.
        if (controller.atHome) {
            EdgeHint(Alignment.CenterStart)
            EdgeHint(Alignment.CenterEnd)
            EdgeHint(Alignment.TopCenter, vertical = true)
            EdgeHint(Alignment.BottomCenter, vertical = true)
        }

        // ── The map: every room one tap away. Opens by itself once, naming the gestures. ───────
        val mapSeen by container.sessionStore.spatialMapSeen.collectAsState()
        if (mapOpen || !mapSeen) {
            val leaveMap = {
                mapOpen = false
                container.sessionStore.setSpatialMapSeen(true)
            }
            BackHandler(onBack = leaveMap)
            RoomMap(
                current = settledRoom,
                onOpen = { target -> leaveMap(); controller.open(target) },
                onSearch = { leaveMap(); searchOpen = true },
                onDismiss = leaveMap,
                modifier = Modifier.zIndex(30f),
                showGestures = !mapSeen,
            )
        }

        if (searchOpen) {
            SearchOverlay(
                viewModel = searchViewModel,
                onOpenConversation = { rootId, findText ->
                    // While an answer is being written its chat stays open, and so there is nothing to find in it.
                    if (chatViewModel.openConversation(rootId, words = findText)) pendingFind = findText.takeIf { it.isNotBlank() }
                    searchOpen = false
                    controller.closeAll()
                },
                onOpenMessage = { rootId, messageId ->
                    chatViewModel.openConversation(rootId, messageId)
                    searchOpen = false
                    controller.closeAll()
                },
                onOpenPlace = { source, close -> PlacesSheet(container.documentStore, Grounding.places(listOf(source.passage)), close) },
                onOpenLoop = { loopId ->
                    pendingLoopId = loopId
                    searchOpen = false
                    controller.open(SpatialTarget.LOOPS)
                },
                onOpenTask = { taskId ->
                    pendingTaskId = taskId
                    searchOpen = false
                    controller.open(SpatialTarget.PROJECT)
                },
                // Lane A1: the "Related context" sheet's graph snapshot — the exact same
                // ThreadGraphProjector path `ui/graph/GraphRoom.kt` already uses via this same
                // chatViewModel, never a second/diverging projection.
                onLoadThreadGraph = { chatViewModel.loadThreadGraph() },
                onDismiss = { searchOpen = false },
            )
        }
    }
    }
}

/** A thin mark flush against the edge a room slides in from. Decoration for the drag, not a button. */
@Composable
private fun BoxScope.EdgeHint(alignment: Alignment, vertical: Boolean = false) {
    Box(
        Modifier.align(alignment)
            .then(if (vertical) Modifier.size(width = 40.dp, height = 2.dp) else Modifier.size(width = 2.dp, height = 40.dp))
            .background(LocalHyleColors.current.textMid.copy(alpha = 0.55f), RoundedCornerShape(1.dp)),
    )
}

/**
 * Edge-origin drag (§2): runs on the Initial pass so it sees the gesture before the
 * thread does. A slop race decides the axis — horizontal from the L/R edges opens
 * Chats/Settings, vertical from the T/B edges opens Project/Dev — and otherwise the
 * events pass through untouched (no dead zones).
 */
private fun Modifier.spatialEdgeDrag(controller: SpatialController, edgePx: Float): Modifier =
    pointerInput(controller) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
            if (!controller.atHome) return@awaitEachGesture
            val fromLeft = down.position.x <= edgePx
            val fromRight = down.position.x >= size.width - edgePx
            val fromTop = down.position.y <= edgePx
            val fromBottom = down.position.y >= size.height - edgePx
            if (!fromLeft && !fromRight && !fromTop && !fromBottom) return@awaitEachGesture

            // Slop race: whichever axis wins first claims the gesture, but only if a
            // matching edge was the origin; otherwise stand down (no dead zones).
            var dx = 0f
            var dy = 0f
            var axis = 0 // 0 = undecided, 1 = horizontal, 2 = vertical
            while (axis == 0) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if (!change.pressed) return@awaitEachGesture
                dx += change.positionChange().x
                dy += change.positionChange().y
                if (abs(dx) > viewConfiguration.touchSlop && abs(dx) >= abs(dy)) {
                    if (fromLeft || fromRight) axis = 1 else return@awaitEachGesture
                } else if (abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) {
                    if (fromTop || fromBottom) axis = 2 else return@awaitEachGesture
                }
            }

            if (axis == 1) {
                val min = if (fromRight) -1f else 0f
                val max = if (fromLeft) 1f else 0f
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    controller.dragH(change.positionChange().x, min, max)
                    change.consume()
                }
                controller.settleH()
            } else {
                // Top edge opens Project (v → +1); bottom edge opens Dev (v → −1).
                val min = if (fromBottom) -1f else 0f
                val max = if (fromTop) 1f else 0f
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    controller.dragV(change.positionChange().y, min, max)
                    change.consume()
                }
                controller.settleV()
            }
        }
    }

/**
 * Pinch (§2/§3): two-finger pinch IN on the thread background draws back to the
 * Tree (the whole conversation at once); pinching OUT on the Tree descends into
 * the thread. Initial pass + consumption once engaged, so list scrolling never
 * fights it. Single-finger gestures pass by.
 */
private fun Modifier.spatialPinch(controller: SpatialController): Modifier =
    pointerInput(controller) {
        awaitEachGesture {
            awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
            // Zoom is only meaningful on the z-axis (home / Tree / Loops), never while
            // an edge room is parked.
            if (abs(controller.h.value) > 0.01f || abs(controller.v.value) > 0.01f) return@awaitEachGesture
            var accumulated = 1f
            var engaged = false
            val base = controller.z.value
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.count { it.pressed }
                if (pressed == 0) break
                if (pressed >= 2) {
                    val zoom = event.calculateZoom()
                    if (!zoom.isNaN() && !zoom.isInfinite() && zoom > 0f) accumulated *= zoom
                    if (!engaged && abs(accumulated - 1f) > 0.04f) engaged = true
                    if (engaged) {
                        // Pinch IN (accumulated < 1) raises z → Tree; pinch OUT lowers
                        // z → Loops. (1 − accumulated) carries the sign for both.
                        controller.dragZTo(base + (1f - accumulated) * 2.2f)
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            if (engaged) controller.settleZ()
        }
    }

/** The parked card: tap or drag it back home. Consumes everything else. */
private fun Modifier.returnDrag(controller: SpatialController): Modifier =
    pointerInput(controller) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val horizontal = abs(controller.h.value) > 0.5f
            var moved = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val delta = change.positionChange()
                if (abs(delta.x) + abs(delta.y) > 0f) moved = true
                if (horizontal) {
                    controller.dragH(delta.x, min = -1f, max = 1f)
                } else {
                    controller.dragV(delta.y, min = -1f, max = 1f)
                }
                change.consume()
            }
            when {
                !moved -> controller.closeAll() // a plain tap restores home
                horizontal -> controller.settleH()
                else -> controller.settleV()
            }
        }
    }
