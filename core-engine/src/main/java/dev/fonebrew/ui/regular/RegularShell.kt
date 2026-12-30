package dev.fonebrew.ui.regular

import dev.fonebrew.ui.rooms.SettingsTab
import dev.fonebrew.ui.develop.DEVELOP_TAB_TERMINAL
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.asystemofcells.hyle.cells.HyleRoomBar
import com.asystemofcells.hyle.cells.HyleTabSpec
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.ui.docs.PlacesSheet
import dev.fonebrew.ui.ChatScreen
import dev.fonebrew.ui.ChatViewModel
import dev.fonebrew.ui.develop.DEVELOP_TAB_AGENT
import dev.fonebrew.ui.develop.DevelopRoom
import dev.fonebrew.ui.loops.LoopRoom
import dev.fonebrew.ui.rooms.ChatsRoom
import dev.fonebrew.ui.rooms.ProductRoomFree
import dev.fonebrew.ui.rooms.SettingsRoom
import dev.fonebrew.ui.rooms.TreeRoom
import dev.fonebrew.ui.search.SearchOverlay
import dev.fonebrew.ui.search.SearchViewModel
import dev.fonebrew.ui.spatial.ProjectRoomSlot
import dev.fonebrew.widget.WidgetDestination

/**
 * The Regular shell (bifurcation wave 1, lane R; owner ruling 2026-09-15): a conventional
 * [androidx.compose.material3.Scaffold]-shaped stance over the SAME room composables
 * [dev.fonebrew.ui.spatial.SpatialRoot] mounts spatially — a bottom tab bar (the existing
 * [HyleRoomBar] idiom, same component every room's own internal tab row already uses) with
 * five destinations: Chat (home), Chats, Projects, Develop, Settings. Rooms keep their own
 * internal tab bars (e.g. Chats' All/Text/Image/Starred/Projects, Develop's Hardware/Agent/
 * Terminal/Audit) — this shell only ever switches between the five top-level destinations.
 *
 * Tree and Loops are NOT tab destinations: Tree opens from Chat's header affordance (the same
 * one lane Q added, reused verbatim — [dev.fonebrew.ui.ChatScreen]'s `onOpenTree`), Loops from
 * Develop's entry (`onOpenLoops`), each as a full-screen overlay above the tab content — matching
 * how neither is a peer room in [dev.fonebrew.ui.spatial.SpatialRoot]'s own semantic-zoom framing
 * either. `GraphRoom` stays reachable via TreeRoom's own "Graph" tab, unchanged.
 *
 * Deliberately **no** edge-drag/pinch handlers here — Regular's whole premise is that everything
 * is reachable by tap; message-bubble gestures still work when explicitly turned on in Settings
 * (see [dev.fonebrew.domain.mode.GestureModeDefaults] for why they default OFF here specifically).
 *
 * System Back: pops to the Chat tab first, then falls through to the system default (exits) —
 * the conventional bottom-nav contract; see [RegularShellPresenter.backTargetsChat]. Composable
 * rendering/feel (tab-bar geometry, the overlay transitions) is owner-verified only — no device
 * or emulator in this build environment; [RegularShellPresenter] carries the decision logic this
 * file follows, and that part IS JVM-tested.
 */
@Composable
fun RegularShell() {
    val context = LocalContext.current
    val container = (context.applicationContext as FonebrewApp).container
    val chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.Factory)
    val searchViewModel: SearchViewModel = viewModel(factory = SearchViewModel.Factory)

    var destination by rememberSaveable { mutableStateOf(RegularDestination.CHAT) }
    // Tree/Loops: full-screen overlays above the tab content, not destinations of their own —
    // see this file's own KDoc above for why.
    var showTree by rememberSaveable { mutableStateOf(false) }
    var showLoops by rememberSaveable { mutableStateOf(false) }

    // Search: the same SearchOverlay SpatialRoot mounts, reachable here from the Chats tab's
    // search pill, ChatScreen's in-chat find ("search all chats"), and Ctrl+K on a hardware
    // keyboard. Each hit kind hands its target to the destination that consumes it, then is
    // cleared by that destination — identical continuity to SpatialRoot's pending* state.
    val rooms = rememberSaveableStateHolder()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var pendingFind by remember { mutableStateOf<String?>(null) }
    var pendingLoopId by remember { mutableStateOf<String?>(null) }
    var pendingDocId by remember { mutableStateOf<String?>(null) }
    var pendingTaskId by remember { mutableStateOf<String?>(null) }

    // Home-screen widget taps (docs/widgets.md): the same destinations SpatialRoot handles, mapped
    // onto this shell's tabs and overlays. Consumed once.
    var composerRequest by remember { mutableStateOf(false) }
    var developTabRequest by remember { mutableStateOf<Int?>(null) }
    var settingsTabRequest by remember { mutableStateOf<SettingsTab?>(null) }
    var highlightTaskId by remember { mutableStateOf<String?>(null) }
    val widgetRoute by container.widgetRoutes.pending.collectAsState()
    LaunchedEffect(widgetRoute) {
        val route = container.widgetRoutes.consume() ?: return@LaunchedEffect
        showTree = false
        showLoops = false
        searchOpen = false
        when (route.destination) {
            WidgetDestination.NEW_CHAT -> {
                chatViewModel.newChat()
                destination = RegularDestination.CHAT
                composerRequest = true
            }
            WidgetDestination.CHAT -> {
                destination = RegularDestination.CHAT
                composerRequest = true
            }
            WidgetDestination.CHATS -> destination = RegularDestination.CHATS
            WidgetDestination.TASKS -> {
                highlightTaskId = route.taskId
                destination = RegularDestination.PROJECTS
            }
            WidgetDestination.AGENT_REVIEW -> {
                developTabRequest = DEVELOP_TAB_AGENT
                destination = RegularDestination.DEVELOP
            }
            WidgetDestination.PROJECTS -> {
                developTabRequest = dev.fonebrew.ui.develop.DEVELOP_TAB_PROJECT
                destination = RegularDestination.DEVELOP
            }
            WidgetDestination.LOOPS -> showLoops = true
            WidgetDestination.MODELS -> {
                settingsTabRequest = SettingsTab.MODELS
                destination = RegularDestination.SETTINGS
            }
            WidgetDestination.SETTINGS -> {
                settingsTabRequest = SettingsTab.GENERAL
                destination = RegularDestination.SETTINGS
            }
        }
    }

    // Something shared from another app lands in the chat's box.
    val intake by chatViewModel.intake.collectAsState()
    LaunchedEffect(intake) {
        if (intake != null) { searchOpen = false; showTree = false; showLoops = false; destination = RegularDestination.CHAT }
    }

    // Back precedence is decided by RegularShellPresenter.backAction (JVM-tested); one
    // BackHandler per action, enabled only when it is THE action, so they never contend.
    val backAction = RegularShellPresenter.backAction(searchOpen, showTree || showLoops, destination)
    BackHandler(enabled = backAction == RegularShellPresenter.BackAction.CLOSE_SEARCH) { searchOpen = false }
    BackHandler(enabled = backAction == RegularShellPresenter.BackAction.CLOSE_OVERLAY) {
        showTree = false
        showLoops = false
    }
    BackHandler(enabled = backAction == RegularShellPresenter.BackAction.GO_CHAT) {
        destination = RegularDestination.CHAT
    }

    // Hardware Ctrl+K toggles the same SearchOverlay (SpatialRoot's one intercepted chord).
    // The root is a focus target; "a descendant has focus" (a text field) means the keystroke is
    // that field's, so the shortcut stands down — see RegularSearchShortcut.
    val rootFocus = remember { FocusRequester() }
    var rootIsFocused by remember { mutableStateOf(false) }
    var rootHasFocus by remember { mutableStateOf(false) }
    // Initial focus, and again after the overlay closes (its field held focus until it left).
    LaunchedEffect(searchOpen) { if (!searchOpen) runCatching { rootFocus.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(com.asystemofcells.hyle.theme.LocalHyleColors.current.ink)
            .systemBarsPadding()
            .onFocusChanged { rootIsFocused = it.isFocused; rootHasFocus = it.hasFocus }
            .focusRequester(rootFocus)
            .focusTarget()
            .onPreviewKeyEvent { event ->
                val action = RegularSearchShortcut.decide(
                    isKeyDown = event.type == KeyEventType.KeyDown,
                    ctrl = event.isCtrlPressed,
                    isK = event.key == Key.K,
                    repeatCount = event.nativeKeyEvent.repeatCount,
                    descendantHasFocus = rootHasFocus && !rootIsFocused,
                )
                if (action == RegularSearchShortcut.Action.ToggleSearch) searchOpen = !searchOpen
                RegularSearchShortcut.consumes(action)
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                // Each destination keeps its tab and scroll while another one is showing.
                rooms.SaveableStateProvider(destination.name) { when (destination) {
                    RegularDestination.CHAT -> ChatScreen(
                        viewModel = chatViewModel,
                        onOpenModels = { settingsTabRequest = SettingsTab.MODELS; destination = RegularDestination.SETTINGS },
                        onOpenChats = { destination = RegularDestination.CHATS },
                        onOpenSettings = { destination = RegularDestination.SETTINGS },
                        onOpenTree = { showTree = true },
                        onOpenProjects = { taskId ->
                            pendingTaskId = taskId
                            destination = RegularDestination.PROJECTS
                        },
                        onOpenTerminal = {
                            developTabRequest = DEVELOP_TAB_TERMINAL
                            destination = RegularDestination.DEVELOP
                        },
                        onOpenWork = { kind ->
                            if (kind == "loop") showLoops = true
                            else { developTabRequest = (if (kind == "agent") dev.fonebrew.ui.develop.DEVELOP_TAB_AGENT else dev.fonebrew.ui.develop.DEVELOP_TAB_PROJECT); destination = RegularDestination.DEVELOP }
                        },
                        findRequest = pendingFind,
                        onFindRequestConsumed = { pendingFind = null },
                        onSearchAllChats = { query ->
                            searchViewModel.onQueryChange(query)
                            searchOpen = true
                        },
                        atHome = true,
                        composerRequest = composerRequest,
                        onComposerRequestConsumed = { composerRequest = false },
                        onLoopFromDocument = { id -> pendingDocId = id; showLoops = true },
                    )
                    RegularDestination.CHATS -> ChatsRoom(
                        viewModel = chatViewModel,
                        onClose = { destination = RegularDestination.CHAT },
                        onOpenSearch = { searchOpen = true },
                        onLoopFromDocument = { id -> pendingDocId = id; showLoops = true },
                    )
                    // Same Studio seam SpatialRoot uses (docs/design/agentic-ide.md): the paid
                    // layer installs the real Project room; core falls back to the free To-do
                    // floor. Neither shell references Studio's type directly.
                    // A task hit's highlight reaches only the free floor (the Studio-installed
                    // content signature is fixed at (onClose) -> Unit), same as SpatialRoot.
                    RegularDestination.PROJECTS -> (
                        ProjectRoomSlot.content ?: { onClose ->
                            ProductRoomFree(
                                onClose,
                                // Two sources, one highlight: a search hit (pendingTaskId) or a widget tap.
                                highlightTaskId = pendingTaskId ?: highlightTaskId,
                                onHighlightConsumed = { pendingTaskId = null; highlightTaskId = null },
                            )
                        }
                    )(
                        { destination = RegularDestination.CHAT },
                    )
                    RegularDestination.DEVELOP -> DevelopRoom(
                        onClose = { destination = RegularDestination.CHAT },
                        onOpenLoops = { showLoops = true },
                        tabRequest = developTabRequest,
                        onTabRequestConsumed = { developTabRequest = null },
                        onOpenChat = { root -> chatViewModel.openConversation(root); destination = RegularDestination.CHAT },
                    )
                    RegularDestination.SETTINGS -> SettingsRoom(
                        onShowSpatialMap = { container.sessionStore.setSpatialMapSeen(false) },
                        tabRequest = settingsTabRequest,
                        onTabRequestConsumed = { settingsTabRequest = null },
                        onOpenTerminal = {
                            developTabRequest = DEVELOP_TAB_TERMINAL
                            destination = RegularDestination.DEVELOP
                        },
                    )
                } }
            }
            HyleRoomBar(
                tabs = RegularTabSpecs,
                selected = RegularShellPresenter.indexForDestination(destination),
                onSelect = { index ->
                    RegularShellPresenter.destinationForIndex(index)?.let { destination = it }
                },
            )
        }

        if (showTree) {
            Box(Modifier.fillMaxSize().background(com.asystemofcells.hyle.theme.LocalHyleColors.current.ink)) {
                TreeRoom(viewModel = chatViewModel, onNodeChosen = { showTree = false })
            }
        }
        if (showLoops) {
            Box(Modifier.fillMaxSize()) {
                LoopRoom(
                    onClose = { showLoops = false },
                    initialLoopId = pendingLoopId,
                    onInitialLoopConsumed = { pendingLoopId = null },
                    initialDocId = pendingDocId,
                    onInitialDocConsumed = { pendingDocId = null },
                    onAskDocument = { doc -> chatViewModel.askAbout(doc); showLoops = false; destination = RegularDestination.CHAT },
                    onOpenChat = { root -> chatViewModel.openConversation(root); showLoops = false; destination = RegularDestination.CHAT },
                )
            }
        }

        if (searchOpen) {
            SearchOverlay(
                viewModel = searchViewModel,
                onOpenConversation = { rootId, findText ->
                    // While an answer is being written its chat stays open, and so there is nothing to find in it.
                    if (chatViewModel.openConversation(rootId, words = findText)) pendingFind = findText.takeIf { it.isNotBlank() }
                    searchOpen = false
                    showTree = false
                    showLoops = false
                    (RegularShellPresenter.landingFor(RegularShellPresenter.SearchLanding.CONVERSATION)
                        as? RegularShellPresenter.RegularLanding.Tab)?.let { destination = it.destination }
                },
                onOpenMessage = { rootId, messageId ->
                    chatViewModel.openConversation(rootId, messageId)
                    searchOpen = false
                    showTree = false
                    showLoops = false
                    destination = RegularDestination.CHAT
                },
                onOpenPlace = { source, close -> PlacesSheet(container.documentStore, Grounding.places(listOf(source.passage)), close) },
                onOpenLoop = { loopId ->
                    pendingLoopId = loopId
                    searchOpen = false
                    showTree = false
                    showLoops = true
                },
                onOpenTask = { taskId ->
                    pendingTaskId = taskId
                    searchOpen = false
                    showTree = false
                    showLoops = false
                    (RegularShellPresenter.landingFor(RegularShellPresenter.SearchLanding.TASK)
                        as? RegularShellPresenter.RegularLanding.Tab)?.let { destination = it.destination }
                },
                // The same ThreadGraphProjector path GraphRoom uses, via the chat view model —
                // never a second projection (see SpatialRoot's identical wiring).
                onLoadThreadGraph = { chatViewModel.loadThreadGraph() },
                onDismiss = { searchOpen = false },
            )
        }
    }
}

// One HyleTabSpec per RegularDestination, in RegularShellPresenter.destinations order — plain
// abstract glyphs in the same hand-drawn Canvas idiom every other room's own HyleTabSpec list
// already uses (see e.g. ChatsRoom.kt's ChatsTabSpecs, DevelopRoom.kt's per-tab glyphs).
private val RegularTabSpecs: List<HyleTabSpec> = listOf(
    HyleTabSpec("Chat") { tint -> regularChatGlyph(tint) },
    HyleTabSpec("Chats") { tint -> regularChatsGlyph(tint) },
    HyleTabSpec("To-do") { tint -> regularProjectsGlyph(tint) },
    HyleTabSpec("Develop") { tint -> regularDevelopGlyph(tint) },
    HyleTabSpec("Settings") { tint -> regularSettingsGlyph(tint) },
)

private fun DrawScope.regularChatGlyph(tint: Color) {
    val w = size.width; val h = size.height
    val stroke = Stroke(width = w * 0.09f)
    drawRoundRect(
        tint,
        topLeft = Offset(w * 0.12f, h * 0.16f),
        size = Size(w * 0.76f, h * 0.54f),
        cornerRadius = CornerRadius(w * 0.14f),
        style = stroke,
    )
    val tail = Path().apply {
        moveTo(w * 0.30f, h * 0.70f)
        lineTo(w * 0.22f, h * 0.90f)
        lineTo(w * 0.46f, h * 0.70f)
        close()
    }
    drawPath(tail, tint)
}

private fun DrawScope.regularChatsGlyph(tint: Color) {
    val w = size.width; val h = size.height
    val sw = w * 0.09f
    drawLine(tint, Offset(w * 0.16f, h * 0.28f), Offset(w * 0.68f, h * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.16f, h * 0.50f), Offset(w * 0.84f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.16f, h * 0.72f), Offset(w * 0.56f, h * 0.72f), strokeWidth = sw, cap = StrokeCap.Round)
}

private fun DrawScope.regularProjectsGlyph(tint: Color) {
    val w = size.width; val h = size.height
    val stroke = Stroke(width = w * 0.09f)
    drawRoundRect(
        tint,
        topLeft = Offset(w * 0.12f, h * 0.18f),
        size = Size(w * 0.34f, h * 0.64f),
        cornerRadius = CornerRadius(w * 0.06f),
        style = stroke,
    )
    drawRoundRect(
        tint,
        topLeft = Offset(w * 0.54f, h * 0.18f),
        size = Size(w * 0.34f, h * 0.40f),
        cornerRadius = CornerRadius(w * 0.06f),
        style = stroke,
    )
}

private fun DrawScope.regularDevelopGlyph(tint: Color) {
    val w = size.width; val h = size.height
    val sw = w * 0.09f
    drawLine(tint, Offset(w * 0.38f, h * 0.24f), Offset(w * 0.16f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.16f, h * 0.50f), Offset(w * 0.38f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.62f, h * 0.24f), Offset(w * 0.84f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(tint, Offset(w * 0.84f, h * 0.50f), Offset(w * 0.62f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
}

private fun DrawScope.regularSettingsGlyph(tint: Color) {
    val w = size.width; val h = size.height
    val sw = w * 0.09f
    val stroke = Stroke(width = sw)
    drawCircle(tint, radius = w * 0.30f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
    drawCircle(tint, radius = w * 0.08f, center = Offset(w * 0.5f, h * 0.5f))
}
