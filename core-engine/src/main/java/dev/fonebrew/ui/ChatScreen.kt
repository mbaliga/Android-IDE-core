@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package dev.fonebrew.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.m3.Markdown
import dev.fonebrew.domain.markdown.StreamingMarkdown
import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.bridge.BridgeCodec
import dev.fonebrew.domain.bridge.SummaryBridge
import dev.fonebrew.domain.cloud.Source
import dev.fonebrew.domain.gesture.ComposerQuote
import dev.fonebrew.domain.image.PictureMakers
import dev.fonebrew.domain.instrument.Confidence
import dev.fonebrew.domain.prompt.LintSeverity
import dev.fonebrew.domain.prompt.PromptLinter
import dev.fonebrew.domain.provenance.MadeWhere
import dev.fonebrew.domain.tree.Attachments
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.CutShort
import dev.fonebrew.domain.tree.PathView
import dev.fonebrew.domain.tree.Sources
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.FileImage
import com.asystemofcells.hyle.cells.HyleRadialMenu
import com.asystemofcells.hyle.cells.HyleRadialMenuItem
import com.asystemofcells.hyle.cells.HyleSealedLens
import com.asystemofcells.hyle.cells.rememberHyleHaptics
import dev.fonebrew.ui.components.MentionPopup
import dev.fonebrew.ui.components.MentionTarget
import dev.fonebrew.ui.components.SlashCommand
import dev.fonebrew.ui.components.SlashCommandPopup
import dev.fonebrew.ui.components.SummaryNodeCard
import dev.fonebrew.ui.components.applyMention
import dev.fonebrew.ui.components.isShellEscape
import dev.fonebrew.ui.components.matchMentions
import dev.fonebrew.ui.components.matchSlashCommands
import dev.fonebrew.ui.curation.RoundtableRequest
import dev.fonebrew.ui.curation.RoundtableSlot
import dev.fonebrew.ui.search.InChatFindBar
import dev.fonebrew.ui.search.InChatFindPresenter
import dev.fonebrew.ui.state.CostLinePresenter
import dev.fonebrew.ui.state.TurnCostMetadata
import dev.fonebrew.ui.state.TurnProvenance
import com.asystemofcells.hyle.theme.LocalHyleColors
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePillTone
import dev.fonebrew.ui.theme.ModelMark
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocPlace
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.text.Thinking
import dev.fonebrew.ui.chat.AddSheet
import dev.fonebrew.ui.docs.AddingLine
import dev.fonebrew.ui.voice.VoiceScreen
import dev.fonebrew.ui.docs.ChatDocuments
import dev.fonebrew.ui.docs.DocumentsSheet
import dev.fonebrew.ui.docs.PlacesFooter
import dev.fonebrew.ui.docs.PlacesSheet
import dev.fonebrew.ui.docs.chatAsDocument
import dev.fonebrew.ui.docs.ref
import dev.fonebrew.ui.loops.firstWords
import dev.fonebrew.ui.docs.rememberDocumentAdder
import dev.fonebrew.ui.chat.ChatComposer
import dev.fonebrew.ui.chat.ChatHeader
import dev.fonebrew.ui.chat.ComposerModes
import dev.fonebrew.ui.chat.cloudAnswerers
import dev.fonebrew.ui.chat.ComposerNotice
import dev.fonebrew.ui.chat.ConversationSheet
import dev.fonebrew.ui.chat.ModelLine
import dev.fonebrew.ui.chat.ModelSheet
import dev.fonebrew.ui.chat.ModelSizes
import dev.fonebrew.ui.chat.RunningSheet
import dev.fonebrew.ui.chat.RunningStrip
import dev.fonebrew.ui.chat.TurnActionsSheet
import dev.fonebrew.ui.chat.appendSpoken
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.modelLine
import dev.fonebrew.ui.chat.modelName
import dev.fonebrew.ui.chat.rememberDictation
import dev.fonebrew.ui.chat.runningLine

/**
 * The home room of the spatial shell: the active thread. No app chrome beyond a
 * model badge top-right — navigation is spatial (edge drags, bottom overscroll,
 * pinch — wired by SpatialRoot through [threadModifier]). The thesis axes stay
 * progressively disclosed: instruments in a collapsible strip, per-turn actions
 * behind long-press, the council and image generation as composer modes.
 */
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    threadModifier: Modifier = Modifier,
    onOpenModels: () -> Unit = {},
    onOpenChats: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** asoc-reachability audit (2026-09-15) item 1b: the Tree (pinch-in only, no tappable
     *  entry) — a header affordance beside the existing Chats/Settings corner buttons. Defaults
     *  to a no-op so ChatScreen stays usable stand-alone (previews, tests) without a controller,
     *  same as [onOpenChats]/[onOpenSettings] above. */
    onOpenTree: () -> Unit = {},
    /** TurnActionsSheet's "Convert → Task" confirmation snackbar's "Open" affordance (lane A3):
     *  [taskId] is the just-created task's id, meant to flow into
     *  [dev.fonebrew.ui.rooms.ProductRoomFree]'s `highlightTaskId` exactly the way a search
     *  hit's "open" action already does — see that room's own KDoc. Defaults to a no-op, same
     *  as [onOpenChats]/[onOpenSettings]/[onOpenTree] above, so ChatScreen stays usable
     *  stand-alone; wiring it to the Projects room from the spatial/Regular shells is a named
     *  follow-up for whichever lane next touches those room-host files — outside this lane's
     *  disjoint-files scope this pass, not a silent fake (the callback fires with the real id
     *  either way). */
    onOpenProjects: (taskId: String?) -> Unit = {},
    /** S9 continuity: text carried in from an app-wide search result. Opens the find bar
     *  pre-filled and scrolls to the first hit. Consumed once, via [onFindRequestConsumed], so
     *  reopening the bar later doesn't resurrect a stale query. */
    findRequest: String? = null,
    onFindRequestConsumed: () -> Unit = {},
    /** Reverse continuity: promote what's in the find bar to the app-wide search overlay. */
    onSearchAllChats: (String) -> Unit = {},
    /** The spatial shell's `controller.atHome` fact. Gates two things: the ThreadRail hides
     *  whenever a room is open (THREAD_TOPOLOGY_PLAN.md WP5 — avoids colliding with an open
     *  room's edge peek / parked card), and the tab-reset BackHandler below disarms so Back
     *  closes the open room first instead of silently switching this screen's lens. Defaults
     *  true so ChatScreen stays usable stand-alone (previews, tests) without a controller. */
    atHome: Boolean = true,
    /** A home-screen widget asked for the composer (Quick start → New chat, or the Model widget):
     *  switch this screen's lens back to Chat once, then [onComposerRequestConsumed]. */
    composerRequest: Boolean = false,
    onComposerRequestConsumed: () -> Unit = {},
    /** The one terminal lives in Develop; the chat's "/terminal" command goes there. */
    onOpenTerminal: () -> Unit = {},
    /** To where a run of this kind ("loop", "agent", "agent-project") asks its question; null where there is no way there. */
    onOpenWork: ((kind: String) -> Unit)? = null,
    /** Opens the loop maker on a document, by its id; null where there is no Loops room to go to. */
    onLoopFromDocument: ((String) -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsState()
    val entropyColoring by viewModel.entropyColoring.collectAsState()
    val chatNames by viewModel.chatNames.collectAsState()
    // The Conversation Instrument (STUDIO_UX_SPEC.md §4-5): verdicts/bookmarks/versions/
    // compaction directives keyed by message id, for the per-bubble controls + curation sheet.
    val verdicts by viewModel.verdicts.collectAsState()
    val messageBookmarks by viewModel.messageBookmarks.collectAsState()
    val compactionDirectives by viewModel.compactionDirectives.collectAsState()
    // W1 (vision input): photos picked/captured but not yet sent. State lives on ChatViewModel
    // (not a bare remember{} here — same class of bug as the composer-draft-text bug this
    // codebase already fixed once).
    val pendingAttachments by viewModel.pendingAttachments.collectAsState()
    // Kept as it is typed, and for each chat by itself, so nothing half-written is lost with the app.
    val draftKey by viewModel.draftKey.collectAsState()
    var input by remember(draftKey) { mutableStateOf(viewModel.draft()) }
    LaunchedEffect(draftKey, input) { viewModel.keepDraft(draftKey, input) }
    val unanswered by viewModel.unanswered.collectAsState()
    val givenBack by viewModel.givenBack.collectAsState()
    val open = rememberSaveable(saver = OpenInChat.Saver) { OpenInChat() }
    val appContext = LocalContext.current.applicationContext
    val documentStore = remember { (appContext as dev.fonebrew.FonebrewApp).container.documentStore }
    val documents by documentStore.documents.collectAsState()
    val documentAdder = rememberDocumentAdder(documentStore) { viewModel.addDocument(it.ref()) }
    // W1: gallery pick needs no runtime permission (Android Photo Picker); camera capture writes
    // full-res into AttachmentStore's dir via the FileProvider agent wired in the manifest, so it
    // also needs no storage permission.
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { viewModel.addPendingAttachmentFromUri(it) }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { viewModel.attachVideo(it) }
    }
    val pendingVideo by viewModel.pendingVideo.collectAsState()
    val videoJobs by viewModel.videoJobs.collectAsState()
    // The contract only returns success/failure, not the Uri — ChatViewModel remembers which
    // path it handed out (survives rotation; the ViewModel outlives this composition).
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        viewModel.onCameraCaptureResult(success)
    }
    var speakingStepId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // S9: find-in-chat (WP14) — row-level, not sub-string highlighting; see InChatFind.kt's
    // KDoc for why (the message body renders through the mikepenz Markdown composable, which
    // owns its own text layout).
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findOptions by remember { mutableStateOf(InChatFindPresenter.FindOptions()) }
    var findIndex by remember { mutableStateOf(-1) }
    val findResult = remember(state.steps, findQuery, findOptions) {
        InChatFindPresenter.find(state.steps.map { it.node.id to it.node.content }, findQuery, findOptions)
    }
    // Also when another chat has come up under the same words, or its messages have only now arrived.
    LaunchedEffect(findQuery, findOptions, state.steps.firstOrNull()?.node?.id, findResult.hits.isEmpty()) { findIndex = if (findResult.hits.isEmpty()) -1 else 0 }
    // S9 continuity: a search result was opened — carry its text into this chat's find bar.
    LaunchedEffect(findRequest) {
        val incoming = findRequest?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        findQuery = incoming
        findOptions = InChatFindPresenter.FindOptions(anyWord = true)
        findOpen = true
        onFindRequestConsumed()
    }
    val currentFindHit = findResult.hits.getOrNull(findIndex)
    val ctx0 = LocalContext.current
    val container0 = (ctx0.applicationContext as dev.fonebrew.FonebrewApp).container
    // Lane A3: "Read aloud" — on-device TextToSpeech only (binding rule 2, no network TTS; see
    // OnDeviceReadAloud's own KDoc). One engine for this screen's whole lifetime; `ttsAvailable`
    // starts `null` ("not known yet") and resolves to true/false from the engine's own one-shot
    // init callback — TurnActionsSheet reads it to decide disabled-with-reason vs enabled (never
    // guesses true so a genuinely-absent engine looks like a silent no-op tap).
    var ttsAvailable by remember { mutableStateOf<Boolean?>(null) }
    val readAloud = remember {
        dev.fonebrew.service.OnDeviceReadAloud(ctx0) { available -> ttsAvailable = available }
    }
    DisposableEffect(Unit) {
        onDispose { readAloud.destroy() }
    }

    // docs/design/objects-3d.md §1's "3D file…" SAF import — the picker itself lives here
    // (ChatScreen owns activity-result launchers); the read/store/mint work is ChatViewModel's.
    val object3dPickerLauncher = rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { viewModel.importObject3d(it, queryDisplayName(ctx0, it)) } }

    // THREAD_TOPOLOGY_PLAN.md WP4: Settings → Gestures — every switch OFF collapses
    // Modifier.messageGestures back to nothing but the always-available long-press (parity rule,
    // binding constraint 4: gestures are additive sugar, never the only way in).
    val gestureToggles = gestureToggles(container0)

    // Lane G / owner ruling 2026-09-06 (open-ux-decisions.md item G, G1-MODIFIED): the per-turn
    // inline cost line only renders when this Settings toggle is on (default off — see
    // SessionStore.perTurnCostInChat's own KDoc). currencyCode is the same display-currency
    // preference the Provider-pricing form and every ledger view already use — CostLinePresenter
    // never invents its own number or its own currency.
    val perTurnCostVisible by container0.sessionStore.perTurnCostInChat.collectAsState()
    val costCurrencyCode by container0.pricingStore.currencyCode.collectAsState()
    val costLocale = java.util.Locale.getDefault()

    val spending = spendingOfTheChat(viewModel, state, costCurrencyCode, costLocale)

    // Slash commands: a keyboard-driven shortcut to the same actions the header chips, "+" sheet,
    // and composer-mode row already expose — nothing here reaches for a navigation hook the
    // screen doesn't already have.
    val slashCommands = remember(onOpenChats, onOpenSettings, onOpenTree, onOpenTerminal) {
        listOf(
            SlashCommand("/new", "Start a new chat") { viewModel.newChat() },
            SlashCommand("/models", "Change the model") { open.models = true },
            SlashCommand("/voices", "Choose who answers") { open.participants = true },
            SlashCommand("/image", "Make an image") { if (!viewModel.startImage()) open.makingImage = true },
            SlashCommand("/video", "Make a video") { open.makingVideo = true },
            SlashCommand("/running", "See what is running") { open.running = true },
            SlashCommand("/tree", "See this chat's branches") { onOpenTree() },
            SlashCommand("/chats", "Go to Chats") { onOpenChats() },
            SlashCommand("/terminal", "Go to the terminal") { onOpenTerminal() },
            SlashCommand("/settings", "Go to Settings") { onOpenSettings() },
        )
    }
    val slashMatches = matchSlashCommands(input, slashCommands)

    // @ mentions: direct a message at one council participant by name — the same "@" convention
    // as every mention-capable chat tool, not a Fonebrew invention. Picking one inserts "@Name "
    // into the composer; ChatViewModel.sendCouncil resolves a *leading* "@Name" (via
    // domain.council.CouncilRouting) and narrows the fan-out to that one voice for the turn —
    // this popup only handles the composer-insertion half.
    val participants by container0.councilStore.participants.collectAsState()
    val mentionTargets = remember(participants) {
        participants.filter { it.on }.map { p -> MentionTarget(p.name, "Ask just this voice", "@${p.name} ") }
    }
    val mentionMatches = matchMentions(input, mentionTargets)

    val onOrAfterVersionTip = versionSpine(viewModel, state)

    LaunchedEffect(currentFindHit) {
        val hit = currentFindHit ?: return@LaunchedEffect
        val stepIndex = state.steps.indexOfFirst { it.node.id == hit.nodeId }
        if (stepIndex >= 0) listState.animateScrollToItem(stepIndex)
    }

    LaunchedEffect(composerRequest) {
        if (composerRequest) onComposerRequestConsumed()
    }

    // A 3D object a service was still making when the connection went.
    val screenOwner = LocalLifecycleOwner.current
    DisposableEffect(screenOwner) {
        val seen = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.carryOn3d() }
        screenOwner.lifecycle.addObserver(seen)
        onDispose { screenOwner.lifecycle.removeObserver(seen) }
    }

    // §7: text shared in / selected elsewhere arrives here — prefill the input, and land on
    // the lens that has a composer (the share could arrive while Terminal/Tasks is up).
    val intake by viewModel.intake.collectAsState()
    val settled by viewModel.settled.collectAsState()
    LaunchedEffect(intake, settled) {
        if (settled) intake?.let { given ->
            // What was typed already stays, with this under it.
            given.text?.takeIf { it.isNotBlank() }?.let { input = if (input.isBlank()) it else input.trimEnd() + "\n\n" + it }
            given.imageUri?.let(viewModel::addSharedPicture)
            given.fileUri?.let { documentAdder.take(android.net.Uri.parse(it)) }
            viewModel.consumeIntake()
        }
    }

    val end = followTheEnd(viewModel, state, listState)

    val dictation = rememberDictation(
        onText = { input = appendSpoken(input, it) },
        onProblem = { problem -> scope.launch { snackbar.showSnackbar(problem) } },
    )
    fun readAloud(step: PathView.Step) {
        val text = dev.fonebrew.domain.markdown.SpeechText.plain(Thinking.answer(step.node.content))
        when {
            speakingStepId == step.node.id -> { readAloud.stop(); speakingStepId = null }
            text.isBlank() || !readAloud.isAvailable() ->
                scope.launch { snackbar.showSnackbar("This phone has no offline voice installed.") }
            else -> {
                speakingStepId = step.node.id
                readAloud.speak(text) { if (speakingStepId == step.node.id) speakingStepId = null }
            }
        }
    }
    fun copy(text: String) {
        clipboard.setText(AnnotatedString(Thinking.answer(text)))
        scope.launch { snackbar.showSnackbar("Copied") }
    }
    val sizes: @Composable (Modifier, String) -> Unit = { modifier, title ->
        val downloads by viewModel.modelDownloads.collectAsState()
        ModelSizes(
            choices = viewModel.modelSizes, preselected = viewModel.preselectedSize, device = viewModel.device,
            downloads = downloads, onDownload = viewModel::downloadModel, onPause = viewModel::pauseDownload,
            onResume = viewModel::resumeDownload, onCancel = viewModel::cancelDownload,
            onUseKey = { open.models = false; container0.ownKeyWanted.value = true; onOpenModels() }, onAddFile = { open.models = false; onOpenModels() },
            cloud = state.cloudOffer?.name, onUseCloud = { state.cloudOffer?.let { viewModel.switchModel(it.modelId) }; open.models = false },
            modifier = modifier, title = title,
        )
    }

    // Turn failures surface as a snackbar; when the path ends on an unanswered
    // user turn, Retry regenerates in place.
    LaunchedEffect(state.error) {
        val message = state.error ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(
            message = dev.fonebrew.domain.net.Trouble.words(message),
            actionLabel = if (state.canRegenerate) "Retry" else null,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.regenerate()
        viewModel.clearError()
    }

    ApartFromIt {
        Box(Modifier.fillMaxSize()) {
            // SpatialRoot's outer Box already reserves the nav-bar with systemBarsPadding(); a plain
            // imePadding() here would stack on top of that and leave a nav-bar-sized gap between the
            // composer and the keyboard, so exclude what's already reserved.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
            ) {
                ChatHeader(
                    title = state.steps.firstOrNull()?.node?.id?.let { chatNames[it] } ?: state.steps.firstOrNull { it.node.role == Role.USER }
                        ?.node?.content?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(60) ?: "New chat",
                    line = modelLine(state),
                    status = headerStatus(state),
                    showMenu = true,
                    onMe = { open.me = true },
                    onModel = { if (!state.isGenerating) open.models = true },
                    onMenu = { open.conversation = true },
                )
                Column(Modifier.weight(1f)) {
                RunningNow(viewModel, state, container0, open, onOpenWork)
                if (findOpen) {
                    InChatFindBar(
                        query = findQuery,
                        onQueryChange = { findQuery = it },
                        options = findOptions,
                        onOptionsChange = { findOptions = it },
                        statusText = when {
                            findResult.error != null -> findResult.error
                            findQuery.isBlank() -> ""
                            findResult.hits.isEmpty() -> "No matches"
                            else -> "${findIndex + 1} of ${findResult.hits.size}"
                        },
                        hasHits = findResult.hits.isNotEmpty(),
                        onPrevious = { findIndex = InChatFindPresenter.step(findResult.hits.size, findIndex, forward = false) },
                        onNext = { findIndex = InChatFindPresenter.step(findResult.hits.size, findIndex, forward = true) },
                        onClose = { findOpen = false; findQuery = "" },
                        onSearchAllChats = { onSearchAllChats(findQuery) },
                    )
                }
                Box(modifier = Modifier.weight(1f).then(threadModifier)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 1.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        if (state.steps.isEmpty() && state.genPhase == GenPhase.IDLE) {
                            item("start") {
                                Box(Modifier.fillParentMaxHeight(0.86f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                    if (state.offersModel) sizes(Modifier, "Pick a size to start") else NewChatHint(modelLine(state))
                                }
                            }
                        }
                        items(state.steps, key = { it.node.id }) { step ->
                            // THREAD_TOPOLOGY_PLAN.md WP2: a bridge node (interaction-model switch or
                            // Spawn) carries a decodable structural payload — render SummaryNodeCard
                            // instead of the plain bubble when it does.
                            val bridge = step.node.metadata[BridgeCodec.BRIDGE_PAYLOAD_KEY]?.let(BridgeCodec::decode)
                            val srcRoot = step.node.metadata["lineage.srcRoot"]
                            // Fixed per audit (WP2 known defect): confirmInteractionChange()'s bridge
                            // stamps only lineage.srcNode (same-root branch, not a cross-root lineage
                            // pointer) — try the cross-root path first, same as before, and fall back
                            // to an in-place scroll to the pre-switch turn for a same-root bridge.
                            val srcNode = step.node.metadata["lineage.srcNode"]
                            MessageTurn(
                                step = step,
                                enabled = !state.isGenerating,
                                showPerTurnCost = perTurnCostVisible,
                                costCurrencyCode = costCurrencyCode,
                                costLocale = costLocale,
                                costSince = container0.pricingStore.moneySince.value,
                                onSwitch = { dir -> viewModel.switchAlternative(step.node.id, dir) },
                                onLongPress = { open.step = step },
                                isLast = step.node.id == state.steps.lastOrNull()?.node?.id,
                                readingAloud = speakingStepId == step.node.id,
                                onCopy = { copy(step.node.content) },
                                onReadAloud = { readAloud(step) },
                                onOpenPlaces = { open.places = it },
                                onTryAgain = { viewModel.tryAgain(step.node.id) },
                                videoCard = { id ->
                                    val job = videoJobs[id]
                                    val file = remember(id, job?.state) { viewModel.videoFile(id) }
                                    dev.fonebrew.ui.video.VideoTurnCard(job, file, { viewModel.stopVideo(id) }, { viewModel.lookAgainForVideo(id) })
                                },
                                onCompare = { viewModel.openCompare(step.node.id) },
                                onChooseForMe = { viewModel.chooseForMe(step.node.id) },
                                chooseForMeEnabled = state.genPhase == GenPhase.IDLE,
                                onOpenObject3d = { path, format -> open.object3d = path to format },
                                bridge = bridge,
                                onViewFullPrior = {
                                    if (srcRoot != null) {
                                        viewModel.openConversation(srcRoot)
                                    } else if (srcNode != null) {
                                        val idx = state.steps.indexOfFirst { it.node.id == srcNode }
                                        if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                                    }
                                },
                                highlighted = findOpen && currentFindHit?.nodeId == step.node.id,
                                verdict = verdicts[step.node.id],
                                directive = compactionDirectives[step.node.id],
                                isOnVersionSpine = onOrAfterVersionTip.contains(step.node.id),
                                bookmarked = messageBookmarks[step.node.id]?.any { it.ref.blockIndex == null } == true,
                                // Chevron tap = one detent step per tap, cycling to a clear on the
                                // third: null -> +1 -> +2 -> null (and the mirror for down). Tapping
                                // the opposite chevron while the other polarity is set jumps to that
                                // polarity's first detent, matching "the current judgment always
                                // reflects the last chevron pressed."
                                onVerdictUp = {
                                    val next = when (verdicts[step.node.id]?.grade) {
                                        1 -> 2
                                        2 -> null
                                        else -> 1
                                    }
                                    if (next == null) viewModel.clearVerdict(step.node.id) else viewModel.setVerdict(step.node.id, next)
                                },
                                onVerdictDown = {
                                    val next = when (verdicts[step.node.id]?.grade) {
                                        -1 -> -2
                                        -2 -> null
                                        else -> -1
                                    }
                                    if (next == null) viewModel.clearVerdict(step.node.id) else viewModel.setVerdict(step.node.id, next)
                                },
                                onToggleBookmark = { viewModel.toggleMessageBookmark(step.node.id) },
                                // THREAD_TOPOLOGY_PLAN.md WP4: message drag gestures — the pure
                                // MessageDragLogic classifier decides WHAT happened; everything below
                                // is just "what to do about it," identical to what the equivalent
                                // tappable control already does (TurnActionsSheet / VerdictBookmarkRow
                                // chevrons), so gesture and tap stay two doors to the same action.
                                gestureToggles = gestureToggles,
                                onVerdictDragCommit = { grade ->
                                    val previous = verdicts[step.node.id]
                                    viewModel.setVerdict(step.node.id, grade)
                                    scope.launch {
                                        val result = snackbar.showSnackbar(
                                            message = "Marked ${verdictLabel(grade)}",
                                            actionLabel = "Undo",
                                        )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            if (previous != null) {
                                                viewModel.setVerdict(step.node.id, previous.grade)
                                            } else {
                                                viewModel.clearVerdict(step.node.id)
                                            }
                                        }
                                    }
                                },
                                onReplyDrag = { input = ComposerQuote.reply(input, step.node.content) },
                                onQuoteDrag = { input = ComposerQuote.quote(input, step.node.content) },
                                onBranchDrag = { viewModel.branchFrom(step.node.id) },
                                onForkDrag = { viewModel.forkFrom(step.node.id) },
                                onSpawnDrag = { viewModel.spawnFrom(step.node.id) },
                            )
                        }
                        // Single streaming bubble — only when not in a council fan-out.
                        if (state.genPhase != GenPhase.IDLE && state.councilCards.isEmpty()) {
                            item("streaming") {
                                StreamingBubble(
                                    phase = state.genPhase,
                                    tokens = state.streamingTokens,
                                    entropyColoring = entropyColoring,
                                    making = if (state.imageMode) PictureMakers.making(state.pictureMaker) else null,
                                    object3dMode = state.object3dMode,
                                    watched = state.answeringInCloud,
                                    deciding = state.deciding,
                                    summarizing = state.summarizing,
                                )
                            }
                        }

                        // Council panel: the lateral set of voices held simultaneously (§4b).
                        if (state.councilCards.isNotEmpty()) {
                            itemsIndexed(state.councilCards, key = { i, it -> "council-$i-${it.agent}" }) { _, card ->
                                CouncilCardView(
                                    card = card,
                                    enabled = state.genPhase == GenPhase.IDLE,
                                    onContinue = { card.nodeId?.let { viewModel.branchFrom(it) } },
                                    onOpenPlaces = { open.places = it },
                                )
                            }
                            item("council-actions") {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (state.genPhase != GenPhase.IDLE) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("They are answering", style = MaterialTheme.typography.bodyMedium)
                                    } else {
                                        HylePill("Merge the answers", { viewModel.autoMergeCouncil() }, secondary = true)
                                    }
                                }
                            }
                        }
                        // Always last, so the end of the chat can be asked for before it has been measured.
                        item("end") { Spacer(Modifier.height(1.dp)) }
                    }

                    if (!end.following && listState.canScrollForward) {
                        HyleGlyphButton(
                            HyleGlyph.DOWN, "Go to the latest",
                            onClick = { scope.launch { end.following = true; listState.animateScrollToItem(listState.layoutInfo.totalItemsCount - 1) } },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                            fill = LocalHyleColors.current.inset,
                        )
                    }

                    if (atHome) RailOfTheChat(viewModel, state, listState, Modifier.align(Alignment.CenterEnd))
                }

                // On-demand prompt rewrite suggestion (§6b).
                state.promptSuggestion?.let { SuggestedWording(it, { input = it; viewModel.clearSuggestion() }, viewModel::clearSuggestion) }

                if (slashMatches.isNotEmpty()) {
                    SlashCommandPopup(slashMatches) { cmd -> cmd.run(); input = "" }
                } else if (mentionMatches.isNotEmpty()) {
                    MentionPopup(mentionMatches) { target -> input = applyMention(input, target) }
                }

                ModesOfTheChat(viewModel, state, open)

                // "!cmd" runs locally instead of going to a model (Jupyter/IPython convention) —
                // flag it before Send so it's never a silent surprise which path a message takes.
                if (isShellEscape(input)) {
                    Text(
                        "This runs as a command on this phone. You see it whole before it does.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
                    )
                }

                // W1 (vision input): photos picked/captured but not yet sent. State lives on
                // ChatViewModel, not a bare remember{} here (see the composer-draft-text bug this
                // deliberately doesn't repeat) — cleared on successful send.
                ChatDocuments(state.documents, cloudAnswerers(state), { open.documents = true }, viewModel::removeDocument)
                AddingLine(documentAdder)
                if (pendingAttachments.isNotEmpty()) {
                    PendingAttachmentStrip(
                        attachments = pendingAttachments,
                        onRemove = viewModel::removePendingAttachment,
                    )
                }

                pendingVideo?.let {
                    Text(
                        it.line, style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                }

                when {
                    state.offersModel && !state.standInChosen && state.steps.isNotEmpty() ->
                        state.cloudOffer.let { offer ->
                            if (offer == null) ComposerNotice("There is no model on this phone to answer.", "Get one") { open.models = true }
                            else ComposerNotice("There is no model on this phone to answer. ${offer.name} is in the cloud, with your key.", "Use it") { viewModel.switchModel(offer.modelId) }
                        }
                    state.genPhase == GenPhase.IDLE && state.context?.fits == false -> if (!state.newestTooLong)
                        ComposerNotice("This chat is longer than the model can read at once.", "Shorten it") { viewModel.openCompactionPreview() }
                        else ComposerNotice("This is longer than the model can read at once. Send less of it, or use one that reads more.", "Choose another model") { open.models = true }
                    state.beingMade && state.genPhase == GenPhase.IDLE ->
                        ComposerNotice("Your 3D object is still being made. Looking again costs nothing.", "Look now") { viewModel.carryOn3d(tell = true) }
                    state.canRegenerate && state.answered && unanswered != state.steps.lastOrNull()?.node?.id -> ComposerNotice("This was answered already. What you write now starts another way on.", "Show the answer") { viewModel.showAnswer() }
                    state.canRegenerate && state.engineAvailable && !state.imageMode && !state.object3dMode ->
                        ComposerNotice(if (unanswered == state.steps.lastOrNull()?.node?.id) "The app was closed before this was answered." else "This has no answer yet.", "Ask again") { viewModel.answerNow() }
                    cutShort(state) != null && !state.imageMode && !state.object3dMode -> ComposerNotice(cutShort(state).orEmpty(), "Go on") { viewModel.goOn() }
                    state.unavailableReason != null ->
                        ComposerNotice(state.unavailableReason.orEmpty(), "Choose another model") { open.models = true }
                    spending.notice != null -> ComposerNotice(spending.notice, if (spending.reached) "Choose" else "Change") { open.limit = true }
                }
                ChatComposer(
                    state = state,
                    text = input,
                    onText = { input = it },
                    dictation = dictation,
                    onAdd = { open.plus = true },
                    onSend = {
                        // The words stay in the box until there is an answer to where they may go.
                        if (spending.reached) open.limit = true
                        else if (state.imageMode && state.pictureMaker == null) open.makingImage = true
                        else {
                            viewModel.send(input)
                            // Kept too when the message waits for a video to be read.
                            if (pendingVideo?.note != null || pendingVideo == null) input = ""
                        }
                    },
                    onStop = { viewModel.stopGeneration() },
                    onTalk = { readAloud.stop(); speakingStepId = null; open.talking = true },
                )
                }
            }

            SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp))

            // Loading a GGUF into memory is genuinely obstructive — typing or switching rooms
            // mid-load races the engine's init, so the surface goes untouchable until it settles.
            if (state.genPhase == GenPhase.LOADING) {
                // Shown, not said: the ground goes out of reach and keeps moving, because
                // the load genuinely is running. The words survive only for a screen reader.
                HyleSealedLens("Loading model…")
            }
        }
    }

    ApartFromIt {
        if (open.models) {
            ModelSheet(
                state = state,
                onSelect = { viewModel.switchModel(it); open.models = false },
                onManage = { open.models = false; onOpenModels() },
                onDismiss = { open.models = false },
                download = { sizes(Modifier, "Get a model") },
            )
        }

        LaunchedEffect(givenBack) { givenBack?.let { back -> if (input.isBlank()) input = back else if (back.trim() !in input) input = back.trimEnd() + "\n\n" + input; viewModel.tookBack() } }

        if (open.talking) VoiceScreen(viewModel, onClose = { open.talking = false })

        if (open.documents) {
            DocumentsSheet(
                documents = documents,
                inUse = state.documents.mapTo(HashSet()) { it.id },
                onUse = { viewModel.addDocument(it.ref()); open.documents = false },
                onAdd = { open.documents = false; documentAdder.pick() },
                onMakeLoop = onLoopFromDocument?.let { make -> { doc -> open.documents = false; make(doc.id) } },
                onDelete = { doc -> viewModel.removeDocument(doc.id); scope.launch { documentStore.remove(doc.id) } },
                onDismiss = { open.documents = false },
            )
        }
        open.places?.let { PlacesSheet(documentStore, it) { open.places = null } }

        if (open.plus) {
            AddSheet(
                state = state,
                draft = input,
                rewriteHint = remember(input) {
                    PromptLinter.lint(input).findings.firstOrNull { it.severity == LintSeverity.SUGGESTION }?.message
                },
                onDocument = { open.plus = false; open.documents = true },
                onPhoto = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    open.plus = false
                },
                onCamera = {
                    try { cameraLauncher.launch(viewModel.newCameraCaptureUri()) } catch (_: android.content.ActivityNotFoundException) {
                        viewModel.onCameraCaptureResult(false)
                        scope.launch { snackbar.showSnackbar("There is no camera app on this phone. Add a photo instead.") }
                    }
                    open.plus = false
                },
                onMakeImage = { open.plus = false; if (!viewModel.startImage()) open.makingImage = true },
                onVideo = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    open.plus = false
                },
                onMakeVideo = { open.plus = false; open.makingVideo = true },
                onMake3d = { open.plus = false; open.object3dChooser = true },
                onOpen3dFile = { open.plus = false; object3dPickerLauncher.launch(arrayOf("*/*")) },
                onWebSearch = { viewModel.toggleWebSearch() },
                onRewrite = { open.plus = false; viewModel.refinePrompt(input) },
                onDismiss = { open.plus = false },
            )
        }

        val videoAgain by viewModel.videoAgain.collectAsState()
        LaunchedEffect(videoAgain) { if (videoAgain) { open.makingVideo = true; viewModel.videoPageOpened() } }
        if (open.makingVideo) {
            val providers by container0.videoProviderStore.providers.collectAsState()
            dev.fonebrew.ui.video.VideoMakeSheet(
                providers = providers.filter { container0.videoProviderStore.hasKey(it.id) },
                draft = input,
                picture = pendingAttachments.firstOrNull()?.let { it.path to it.mime },
                onMake = { who, ask -> open.makingVideo = false; input = ""; viewModel.makeVideo(who, ask) },
                onAddProvider = { open.makingVideo = false; onOpenModels() },
                onDismiss = { open.makingVideo = false },
            )
        }

        val named = remember { NamedVersionsState() }
        if (open.conversation) {
            val close = { open.conversation = false }
            ConversationSheet(
                state = state,
                colourWords = entropyColoring,
                onNewChat = { close(); viewModel.newChat() },
                onIncognito = { close(); container0.openIncognito() },
                onFind = { close(); findOpen = true },
                onTree = { close(); onOpenTree() },
                onLoop = onLoopFromDocument?.let { make ->
                    {
                        close()
                        scope.launch {
                            val name = chatNames[state.steps.firstOrNull()?.node?.id] ?: firstWords(state.steps.firstOrNull()?.node?.content.orEmpty())
                            when (val r = documentStore.add(chatAsDocument(name, state.steps.map { it.node }))) {
                                is AddResult.Added -> make(r.record.id)
                                is AddResult.Failed -> snackbar.showSnackbar(r.reason)
                            }
                        }
                    }
                },
                onVoices = { close(); open.participants = true },
                versions = named.all.size,
                onVersions = { close(); named.open = true },
                onCompact = { close(); viewModel.openCompactionPreview() },
                onInstruments = { close(); open.instruments = true },
                spend = spending.line,
                onSpend = { close(); open.limit = true },
                onColourWords = viewModel::setEntropyColoring,
                onDismiss = close,
            )
        }

        NamedVersions(named, viewModel, reading = open.conversation)

        if (open.makingImage) MakerOfTheImage(viewModel, spending, onOpenModels) { open.makingImage = false }

        if (open.limit) LimitOfTheChat(viewModel, state, container0, spending, costCurrencyCode) { open.limit = false }

        PagesOfTheChat(viewModel, state, container0, open)

        SheetsOfTheChat(viewModel, state)

        open.step?.let { step ->
            val close = { open.step = null }
            TurnActionsSheet(
                step = step,
                bookmarked = messageBookmarks[step.node.id]?.any { it.ref.blockIndex == null } == true,
                grade = verdicts[step.node.id]?.grade,
                directive = compactionDirectives[step.node.id],
                readingAloud = speakingStepId == step.node.id,
                // Still null while the engine starts; only a certain "no" turns the row off.
                readAloudAvailable = ttsAvailable != false,
                onVersions = state.steps.getOrNull(state.steps.indexOfFirst { it.node.id == step.node.id } - 1)
                    ?.takeIf { it.isBranchPoint }?.let { from -> { open.step = null; viewModel.openCompare(from.node.id) } },
                onReadAloud = { readAloud(step) },
                onStopReadAloud = {
                    readAloud.stop()
                    speakingStepId = null
                },
                onQuote = { input = ComposerQuote.quote(input, step.node.content); close() },
                onReply = { input = ComposerQuote.reply(input, step.node.content); close() },
                onConvertToTask = {
                    scope.launch {
                        val created = try { viewModel.convertToTask(step.node.id, step.node.content) } catch (e: java.lang.RuntimeException) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            close(); snackbar.showSnackbar(dev.fonebrew.domain.net.Trouble.of(e, "It couldn't be added to your to-dos. Try again.")); return@launch
                        }
                        close()
                        val result = snackbar.showSnackbar(message = "Added to your to-dos", actionLabel = "Open")
                        if (result == SnackbarResult.ActionPerformed) onOpenProjects(created.id)
                    }
                },
                onRate = { g -> if (g == null) viewModel.clearVerdict(step.node.id) else viewModel.setVerdict(step.node.id, g) },
                onToggleBookmark = { viewModel.toggleMessageBookmark(step.node.id) },
                onAskDifferently = { viewModel.askDifferently(step.node.id); close() },
                onBranch = { viewModel.branchFrom(step.node.id); close() },
                onFork = { viewModel.forkFrom(step.node.id); close() },
                onSpawn = { viewModel.spawnFrom(step.node.id); close() },
                onRewind = { viewModel.rewindFrom(step.node.id); close() },
                onReRunWithModels = { open.roundtable = RoundtableRequest(originMsgId = step.node.id); close() },
                onMarkVersion = { open.nameVersion = step; close() },
                onMarkChapter = { open.nameChapter = step; close() },
                onStartSessionHere = { viewModel.markSessionStart(step.node.id); close() },
                onCompactFromHere = { viewModel.openCompactionPreview(step.node.id); close() },
                onSetFidelity = { fidelity ->
                    viewModel.setCompactionDirective(step.node.id, compactionDirectives[step.node.id]?.mustInclude ?: false, fidelity)
                },
                // Resolves the turn's current level first, so switching this on never lowers it.
                onToggleMustInclude = { viewModel.toggleMustInclude(step.node.id) },
                onFlag = { open.flag = step; close() },
                onDismiss = close,
            )
        }

        open.roundtable?.let { request ->
            RoundtableSlot.content?.let { installed ->
                Dialog(
                    onDismissRequest = { open.roundtable = null },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        installed(request) { open.roundtable = null }
                    }
                }
            }
        }

        if (open.instruments) InstrumentsOfTheChat(state, container0) { open.instruments = false }

        open.flag?.let { step ->
            FlagOutputDialog(
                content = step.node.content,
                modelId = step.node.modelId,
                onDismiss = { open.flag = null },
            )
        }

        open.nameVersion?.let { step ->
            NameDialog("Name this branch as a version", "Name", "The shorter plan", { viewModel.markVersion(step.node.id, it) }) { open.nameVersion = null }
        }

        open.nameChapter?.let { step ->
            NameDialog("Start a chapter here", "Name", "Choosing the route", { viewModel.markChapter(step.node.id, it) }) { open.nameChapter = null }
        }
    }
}

// ChatScreen is split into the parts below because Android gives one function 255 easy places to keep
// things in, and refuses to open a screen that is compiled past what it can check. The tour on the
// simulated phone opens this screen, so it finds out first.

/**
 * Draws [content] in a function of its own. Boxes, columns and rows are copied into the function that
 * uses them, a dozen or more places each, so a screen written in one piece fills up without looking long.
 */
@Composable
private fun ApartFromIt(content: @Composable () -> Unit) = content()

@Composable
private fun SuggestedWording(suggestion: String, onUse: () -> Unit, onKeepMine: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .background(LocalHyleColors.current.raised, RoundedCornerShape(24.dp)).padding(18.dp),
    ) {
        Text("Clearer wording", style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid)
        Text(suggestion, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
        Row {
            HylePill("Use this", onUse)
            HylePill("Keep mine", onKeepMine, tone = HylePillTone.TEXT)
        }
    }
}

/** Which sheet or page of the chat is open, and for which turn. Kept together so that [ChatScreen] itself stays small. */
private class OpenInChat(me: Boolean = false, makingVideo: Boolean = false) {
    var models by mutableStateOf(false)
    var plus by mutableStateOf(false)
    /** Not picked up again after the app was closed: a microphone should never open by itself. */
    var talking by mutableStateOf(false)
    var documents by mutableStateOf(false)
    var places by mutableStateOf<List<DocPlace>?>(null)
    var makingVideo by mutableStateOf(makingVideo)
    var makingImage by mutableStateOf(false)
    var object3dChooser by mutableStateOf(false)
    /** The 3D object being looked at: its file and its format. */
    var object3d by mutableStateOf<Pair<String, String>?>(null)
    var participants by mutableStateOf(false)
    var conversation by mutableStateOf(false)
    var running by mutableStateOf(false)
    var limit by mutableStateOf(false)
    var instruments by mutableStateOf(false)
    var me by mutableStateOf(me)
    /** The turn whose menu is open, and the turns being reported, named as a version or made a chapter. */
    var step by mutableStateOf<PathView.Step?>(null)
    var flag by mutableStateOf<PathView.Step?>(null)
    var nameVersion by mutableStateOf<PathView.Step?>(null)
    var nameChapter by mutableStateOf<PathView.Step?>(null)
    /** The race "Ask other models the same" hands over to, where a paid layer put one in [RoundtableSlot]. */
    var roundtable by mutableStateOf<RoundtableRequest?>(null)

    companion object {
        val Saver = androidx.compose.runtime.saveable.listSaver<OpenInChat, Boolean>({ listOf(it.me, it.makingVideo) }, { OpenInChat(it[0], it[1]) })
    }
}

/** Whether the list keeps to the newest words. */
private class AtTheEnd { var following by mutableStateOf(true) }

@Composable
private fun followTheEnd(viewModel: ChatViewModel, state: ChatUiState, listState: androidx.compose.foundation.lazy.LazyListState): AtTheEnd {
    // Follow the newest words only while the reader is at the end. Scrolling up to reread stops it;
    // coming back to the end, or sending something, starts it again.
    val end = remember { AtTheEnd() }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) return@LaunchedEffect
        if (!listState.canScrollForward) end.following = true else if (listState.lastScrolledBackward) end.following = false
    }
    // Asked for with the next measure and not as a scroll now: the list hasn't measured what was just
    // added, so a scroll would find nothing below and leave the new words out of sight.
    var returnTo by remember { mutableStateOf(viewModel.placeToReturnTo()) }
    LaunchedEffect(state.steps.size, state.steps.firstOrNull()?.node?.id) {
        val place = returnTo?.takeIf { state.steps.isNotEmpty() }?.also { returnTo = null }
        val at = place?.let { p -> state.steps.indexOfFirst { it.node.id == p.nodeId } } ?: -1
        if (at >= 0) { end.following = false; listState.requestScrollToItem(at, place!!.offset); return@LaunchedEffect }
        end.following = true
        if (state.steps.isNotEmpty()) listState.requestScrollToItem(PAST_THE_END)
    }
    // Somebody who can't see the screen was told that it is thinking, so they are told that it is done.
    val view = androidx.compose.ui.platform.LocalView.current
    var wrote by remember { mutableStateOf(false) }
    LaunchedEffect(state.isGenerating) {
        if (wrote && !state.isGenerating && state.steps.lastOrNull()?.node?.role == Role.ASSISTANT) @Suppress("DEPRECATION") view.announceForAccessibility("The answer is ready")
        wrote = state.isGenerating
    }
    LaunchedEffect(state.streamingTokens.size, state.genPhase, state.councilCards.size) {
        if (end.following && state.steps.isNotEmpty()) listState.requestScrollToItem(PAST_THE_END)
    }
    LaunchedEffect(listState) {
        snapshotFlow { if (end.following || listState.isScrollInProgress) null else listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { at -> if (!listState.isScrollInProgress && returnTo == null) viewModel.keepPlace(at?.let { viewModel.uiState.value.steps.getOrNull(it.first)?.node?.id }, at?.second ?: 0) }
    }
    // The keyboard opening takes half the list away; the newest words stay in the half that is left.
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.viewportSize.height }.collect {
            if (end.following && !listState.isScrollInProgress && listState.layoutInfo.totalItemsCount > 2) listState.requestScrollToItem(PAST_THE_END)
        }
    }
    return end
}

/** The dash minimap over the active path. It isn't there until there is something to map. */
@Composable
private fun RailOfTheChat(viewModel: ChatViewModel, state: ChatUiState, listState: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    // THREAD_TOPOLOGY_PLAN.md WP5: ThreadRail — the dash minimap over the active path.
    val verdicts by viewModel.verdicts.collectAsState()
    val messageBookmarks by viewModel.messageBookmarks.collectAsState()
    val versionsByTip by viewModel.versionsByTip.collectAsState()
    val compactionDirectives by viewModel.compactionDirectives.collectAsState()
    val threadMarkers by viewModel.threadMarkers.collectAsState()
    val railView = remember(state.steps, verdicts, messageBookmarks, versionsByTip, compactionDirectives, threadMarkers, state.genPhase, state.answeringInCloud, state.models) {
        // Provenance per turn, resolved the same way every other provenance-tagged surface in
        // this app does (ModelOption.watched — binding rule 2's own "watched object" flag);
        // a user/system turn ran no model at all, so it's trivially LOCAL (nothing left the
        // device), same reasoning ChatViewModel's own private `provenanceFor` uses.
        val modelsById = state.models.associateBy { it.id }
        val provenanceOf: (dev.fonebrew.domain.MessageNode) -> dev.fonebrew.domain.provenance.ProvenanceState = { node ->
            val modelId = node.modelId
            when {
                modelId == null -> dev.fonebrew.domain.provenance.ProvenanceState.LOCAL
                modelsById[modelId]?.watched == true -> dev.fonebrew.domain.provenance.ProvenanceState.CLOUD
                modelsById[modelId] != null -> dev.fonebrew.domain.provenance.ProvenanceState.LOCAL
                MadeWhere.cloud(modelId) != null -> if (MadeWhere.cloud(modelId) == true) dev.fonebrew.domain.provenance.ProvenanceState.CLOUD else dev.fonebrew.domain.provenance.ProvenanceState.LOCAL
                else -> dev.fonebrew.domain.provenance.ProvenanceState.UNKNOWN // a model no longer in the catalog — honest, not guessed
            }
        }
        val live = if (state.genPhase != GenPhase.IDLE) {
            dev.fonebrew.ui.state.ThreadRailPresenter.LiveGeneration(watched = state.answeringInCloud)
        } else null
        dev.fonebrew.ui.state.ThreadRailPresenter.present(
            steps = state.steps,
            verdicts = verdicts,
            bookmarks = messageBookmarks,
            versionsByTip = versionsByTip,
            directives = compactionDirectives,
            markersByAnchor = threadMarkers,
            provenanceOf = provenanceOf,
            live = live,
        )
    }
    if (!railView.isEmpty) dev.fonebrew.ui.components.ThreadRail(
        dashes = railView.dashes, modifier = modifier,
        onJump = { nodeId ->
            val at = state.steps.indexOfFirst { it.node.id == nodeId }
            if (at >= 0) scope.launch { listState.animateScrollToItem(at) }
        },
    )
}

/** The turns up to the last named version, so that what a drag says it would keep agrees with the minimap. */
@Composable
private fun versionSpine(viewModel: ChatViewModel, state: ChatUiState): Set<String> {
    val versionsByTip by viewModel.versionsByTip.collectAsState()
    return remember(state.steps, versionsByTip) {
        val ids = HashSet<String>()
        var seenTip = false
        for (i in state.steps.indices.reversed()) {
            if (versionsByTip.containsKey(state.steps[i].node.id)) seenTip = true
            if (seenTip) ids += state.steps[i].node.id
        }
        ids
    }
}

@Composable
private fun gestureToggles(container: dev.fonebrew.di.AppContainer): MessageGestureToggles {
    val gestureVerdictDrag by container.sessionStore.gestureVerdictDragEnabled.collectAsState()
    val gestureQuoteReply by container.sessionStore.gestureQuoteReplyEnabled.collectAsState()
    val gestureRadialFan by container.sessionStore.gestureRadialFanEnabled.collectAsState()
    return remember(gestureVerdictDrag, gestureQuoteReply, gestureRadialFan) {
        MessageGestureToggles(gestureVerdictDrag, gestureQuoteReply, gestureRadialFan)
    }
}

/** What the next message will do differently, and where to change it. */
@Composable
private fun ModesOfTheChat(viewModel: ChatViewModel, state: ChatUiState, open: OpenInChat) = ComposerModes(
    state,
    onLeaveMode = viewModel::leaveMaking,
    onChooseMaker = { open.makingImage = true },
    onChooseVoices = { open.participants = true },
    onWebSearchOff = { viewModel.toggleWebSearch() },
)

/** The newest answer ended before it was done, and the model that would go on with it is there. */
private fun cutShort(state: ChatUiState): String? =
    if (state.genPhase != GenPhase.IDLE || !state.engineAvailable) null else state.steps.lastOrNull()?.node?.let { CutShort.notice(it.metadata) }

private class Spending(val spend: ChatViewModel.ChatSpend, val notice: String?, val reached: Boolean, val line: String)

@Composable
private fun spendingOfTheChat(viewModel: ChatViewModel, state: ChatUiState, currency: String, locale: java.util.Locale): Spending {
    val spend by viewModel.chatSpend.collectAsState()
    val money: (Long) -> String = { dev.fonebrew.domain.format.LocaleFormat.currencyMinor(it, currency, locale) }
    // Only a cloud answer can be held back by it; a model on this phone always goes ahead.
    val notice = if (dev.fonebrew.ui.chat.nextIsCloud(state)) dev.fonebrew.domain.cost.ChatLimits.notice(spend.use, spend.limit, money) else null
    val reached = notice != null && spend.state == dev.fonebrew.domain.cost.ChatLimits.State.REACHED
    val used = dev.fonebrew.domain.cost.ChatLimits.used(spend.use, spend.limit, money)
    return Spending(spend, notice, reached, if (spend.limit == null) "Used $used. No limit" else "Used $used")
}

@Composable
private fun LimitOfTheChat(viewModel: ChatViewModel, state: ChatUiState, container: dev.fonebrew.di.AppContainer, spending: Spending, currency: String, onClose: () -> Unit) {
    val makers by viewModel.pictureMakers.collectAsState()
    // What could carry on here is whatever does the same thing, so for an image it is an image model.
    val maker = makers.firstOrNull { !it.cloud }
    val here = state.models.firstOrNull { !it.watched && !it.standIn && it.runnable }.takeIf {
        // Changing the chat's model would leave the other cloud voices where they are.
        !state.imageMode && !state.object3dMode && (!state.councilEnabled || state.cloudVoices.all { it.modelId == state.activeModelId })
    }
    val spec = container.modelRegistry.byId(state.activeModelId)
    val asked = if (state.councilEnabled) state.cloudVoices.mapNotNull { container.modelRegistry.byId(it.modelId) } else listOfNotNull(spec)
    dev.fonebrew.ui.chat.ChatLimitSheet(
        spend = spending.spend, notice = spending.notice, reached = spending.reached, currency = currency,
        unpriced = asked.firstOrNull { !(state.onFree && it.id == spec?.id) && !container.isPriced(it) }?.let { modelName(it.displayName) },
        here = if (state.imageMode) maker?.name else here?.let { modelName(it.displayName) },
        onHere = { if (state.imageMode) maker?.let(viewModel::makeImagesWith) else here?.let { viewModel.switchModel(it.id) }; onClose() },
        onSave = { limit, every -> viewModel.setChatLimit(limit, every); onClose() },
        onDismiss = { onClose() },
    )
}

@Composable
private fun MakerOfTheImage(viewModel: ChatViewModel, spending: Spending, onOpenModels: () -> Unit, onClose: () -> Unit) {
    val makers by viewModel.pictureMakers.collectAsState()
    dev.fonebrew.ui.chat.PictureMakerSheet(
        makers, limited = spending.spend.limit?.isSet == true,
        onPick = { viewModel.makeImagesWith(it); onClose() }, onOpenModels = { onClose(); onOpenModels() }, onDismiss = onClose,
    )
}

/** The line that says what is running, and the sheet it opens. */
@Composable
private fun RunningNow(viewModel: ChatViewModel, state: ChatUiState, container: dev.fonebrew.di.AppContainer, open: OpenInChat, onOpenWork: ((kind: String) -> Unit)?) {
    val activeDownloads by container.downloadCenter.active.collectAsState()
    val backgroundJobs by container.backgroundJobs.jobs.collectAsState()
    LaunchedEffect(Unit) {
        while (true) {
            container.backgroundJobs.prune()
            kotlinx.coroutines.delay(60_000)
        }
    }
    RunningStrip(
        // The new chat already shows its own download; say it once.
        line = runningLine(if (state.steps.isEmpty() && state.offersModel) emptyList() else activeDownloads.values, backgroundJobs),
        onOpen = { open.running = true },
    )
    if (open.running) {
        RunningSheet(
            downloads = activeDownloads.values, jobs = backgroundJobs, nameOf = viewModel::downloadName,
            onPause = viewModel::pauseDownload, onResume = viewModel::resumeDownload, onCancel = viewModel::cancelDownload,
            onAnswer = onOpenWork?.let { go -> { job ->
                open.running = false
                // The question stands on that project's own agent page.
                if (job.kind == "agent-project") container.projectAgentWork.state.value.ask?.let { container.projectDesk.open(it.project, dev.fonebrew.domain.project.ProjectPart.AGENT) }
                go(job.kind)
            } },
            onDismiss = { open.running = false },
        )
    }
}

/** What covers the chat: you, who answers, and 3D objects. */
@Composable
private fun PagesOfTheChat(viewModel: ChatViewModel, state: ChatUiState, container: dev.fonebrew.di.AppContainer, open: OpenInChat) {
    if (open.me) {
        Dialog(
            onDismissRequest = { open.me = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                dev.fonebrew.ui.rooms.MeScreen(onClose = { open.me = false })
            }
        }
    }

    if (open.object3dChooser) {
        Object3dScopeChooserDialog(
            onPick = { scope, service -> viewModel.enterObject3dMode(scope, service); open.object3dChooser = false },
            onDismiss = { open.object3dChooser = false },
        )
    }

    open.object3d?.let { Object3dViewer(it, container.object3dStore) { open.object3d = null } }

    if (open.participants) {
        Dialog(
            onDismissRequest = { open.participants = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                dev.fonebrew.ui.rooms.ParticipantsScreen(
                    onClose = { open.participants = false },
                    conversationId = state.steps.firstOrNull()?.node?.id,
                    currentMode = state.composerMode,
                    onModeChange = viewModel::requestComposerMode,
                )
            }
        }
    }
}

/** What the chat itself asks for: who may answer, a change of who answers, versions, and shortening. */
@Composable
private fun SheetsOfTheChat(viewModel: ChatViewModel, state: ChatUiState) {
    val cloudSuggestion by viewModel.cloudSuggestion.collectAsState()
    cloudSuggestion?.let { s ->
        dev.fonebrew.ui.chat.CloudSuggestionSheet(s, onGo = viewModel::acceptCloud, onStay = viewModel::stayHere, onDismiss = viewModel::dropSuggestion)
    }
    val command by viewModel.commandAsked.collectAsState()
    command?.let { dev.fonebrew.ui.chat.CommandAskSheet(dev.fonebrew.ui.components.shellEscapeCommand(it).orEmpty(), onRun = viewModel::runCommand, onDismiss = viewModel::dropCommand) }

    // Who answers is settled once a chat starts (IA §B4): changing it carries on in a new branch.
    val pendingMode by viewModel.pendingInteractionChange.collectAsState()
    pendingMode?.let { mode ->
        ChatSheet({ viewModel.cancelInteractionChange() }) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    when (mode) {
                        ComposerMode.MODELS -> "Carry on with several models?"
                        ComposerMode.PERSONAS -> "Carry on with your voices?"
                        else -> "Carry on with one model?"
                    },
                    style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh, textAlign = TextAlign.Center,
                )
                Text(
                    "This starts a new branch with a summary of the chat so far. The chat itself stays as it is.",
                    style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textMid, textAlign = TextAlign.Center,
                )
                HylePill("Start the branch", { viewModel.confirmInteractionChange() }, height = 56.dp)
                HylePill("Take me back", { viewModel.cancelInteractionChange() }, tone = HylePillTone.TEXT)
            }
        }
    }

    // Every version of one turn, reached from the row that steps through them and from a turn's own menu.
    val compareSheet by viewModel.compareSheet.collectAsState()
    compareSheet?.let { compare ->
        val notes by viewModel.branchNotes.collectAsState()
        val writing by viewModel.summingUp.collectAsState()
        dev.fonebrew.ui.chat.VersionsSheet(
            compare = compare,
            nameOf = { id -> modelName(state.models.find { it.id == id }?.displayName ?: id.substringAfter(':')) },
            notes = notes, writing = writing, onSumUp = viewModel::sumUpBranch,
            onContinue = { leafId -> viewModel.branchFrom(leafId); viewModel.closeCompare() },
            onDismiss = { viewModel.closeCompare() },
        )
    }

    val compactionPreview by viewModel.compactionPreview.collectAsState()
    val compactionRunning by viewModel.compactionRunning.collectAsState()
    compactionPreview?.let { rows ->
        CompactionSheet(
            rows = rows,
            running = compactionRunning, done = viewModel.compactionDone.collectAsState().value, onStop = viewModel::stopCompaction,
            onRun = { viewModel.runCompaction() },
            onDismiss = { viewModel.closeCompactionPreview() },
        )
    }
    val compactionFailure by viewModel.compactionFailure.collectAsState()
    compactionFailure?.let { violations ->
        val many = violations.size
        dev.fonebrew.ui.chat.SaySheet(
            "The chat wasn't shortened",
            (if (many == 1) "One message that had to stay word for word came back changed" else "$many messages that had to stay word for word came back changed") +
                ", so nothing was kept. The chat is as it was.",
            { viewModel.dismissCompactionFailure() },
        )
    }
}

/** Opens a 3D object once its bytes are read, and says so when it can't. */
@Composable
private fun Object3dViewer(target: Pair<String, String>, store: dev.fonebrew.data.Object3dStore, onClose: () -> Unit) {
    var content by remember { mutableStateOf<dev.fonebrew.ui.object3d.ObjectViewerContent?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    // §3: loads the tapped object3d node's bytes off the main thread and decodes them into
    // whatever ObjectViewerRoom needs — a real model file, or (for the on-device DSL path) the
    // scene JSON text via ProceduralSceneCodec. Re-runs whenever a different node is tapped.
    LaunchedEffect(target) {
        content = null
        loadError = null
        val (relativePath, format) = target
        runCatching {
            val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                store.readBytes(relativePath)
            }
            if (format == dev.fonebrew.data.Object3dNodeMeta.DSL_JSON_FORMAT) {
                val scene = dev.fonebrew.domain.object3d.ProceduralSceneCodec.fromJsonString(String(bytes, Charsets.UTF_8))
                dev.fonebrew.ui.object3d.ObjectViewerContent.Procedural(scene)
            } else {
                dev.fonebrew.ui.object3d.ObjectViewerContent.Model(bytes, dev.fonebrew.domain.object3d.Object3dFormat.valueOf(format))
            }
        }.fold(
            onSuccess = { content = it },
            onFailure = { loadError = dev.fonebrew.domain.net.Trouble.of(it, "This object can't be opened. The file may be damaged.") },
        )
    }
    val shown = content
    val problem = loadError
    when {
        shown != null -> dev.fonebrew.ui.object3d.ObjectViewerRoom(
            content = shown,
            onClose = onClose,
        )
        problem != null -> dev.fonebrew.ui.chat.SaySheet("Couldn't open this 3D object", problem, onClose)
        else -> Dialog(onDismissRequest = onClose) {
            Surface(shape = MaterialTheme.shapes.large) {
                Box(Modifier.padding(32.dp)) { CircularProgressIndicator() }
            }
        }
    }
}

/** The reading of this chat: what the model was given, how sure it was, and what it used. */
@Composable
private fun InstrumentsOfTheChat(state: ChatUiState, container: dev.fonebrew.di.AppContainer, onDismiss: () -> Unit) {
    val ledgerEntries by remember { container.ledgerStore.entries() }.collectAsState(initial = emptyList())
    val chatId = state.steps.firstOrNull()?.node?.id
    val ledgerTotals = remember(ledgerEntries, chatId) {
        dev.fonebrew.domain.instrument.InstrumentsAssembly.totalsForChat(ledgerEntries, chatId ?: "")
    }
    val (tokenScores, tokenAvailability) = remember(state.lastTurnTokens) {
        dev.fonebrew.domain.instrument.InstrumentsAssembly.tokenScores(state.lastTurnTokens)
    }
    val currencyCode by container.pricingStore.currencyCode.collectAsState()
    InstrumentsPanel(
        assembled = state.instrumentsAssembly,
        tokenScores = tokenScores,
        tokenAvailability = tokenAvailability,
        tokenNote = state.steps.lastOrNull { it.node.role == Role.ASSISTANT && it.node.modelId != null }.let { last ->
            val spec = state.models.find { it.id == last?.node?.modelId }?.let { container.modelRegistry.byId(it.id) }
            dev.fonebrew.domain.inspect.ConfidenceWords.note(
                tokenAvailability, spec?.runtime, spec?.providerId?.let { container.providerStore.byId(it)?.kind }, spec?.displayName,
            )
        },
        ledgerTotals = ledgerTotals,
        delegationCounts = state.delegationCounts,
        locale = java.util.Locale.getDefault(),
        currencyCode = currencyCode,
        onDismiss = onDismiss,
    )
}

@Composable
private fun NameDialog(title: String, label: String, example: String, onName: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    dev.fonebrew.ui.chat.ChatSheet(onDismiss) {
        dev.fonebrew.ui.chat.SheetTitle(title)
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            HyleField(value = name, onValueChange = { name = it }, label = label, singleLine = true, placeholder = example, modifier = Modifier.fillMaxWidth())
            HylePill("Mark", { onName(name.trim()); onDismiss() }, enabled = name.isNotBlank())
        }
    }
}

/** Far enough to reach the end of any thread in one go; a scroll stops at the end by itself. */
private const val PAST_THE_END = 1_000_000

/**
 * The one extra fact the header can carry (Settings, "Header fact"), about this conversation only.
 * Null for "None", which is the default, and until there is something to say.
 */
@Composable
private fun headerStatus(state: ChatUiState): String? {
    val container = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container
    val mode by container.sessionStore.headerIndicator.collectAsState()
    val first = state.steps.firstOrNull()?.node ?: return null
    return when (mode) {
        "SOVEREIGNTY" -> {
            val entries by remember { container.ledgerStore.entries() }.collectAsState(initial = emptyList())
            val split = remember(entries, first.id) {
                dev.fonebrew.domain.ledger.LedgerAggregations.provenanceSplit(entries.filter { it.chatId == first.id })
            }
            if (split.onDeviceTokens + split.cloudTokens <= 0L) null
            else "${(split.sovereigntyRatio * 100).roundToInt()}% stayed here"
        }
        "QUOTA" -> {
            val usage by container.freeTierUsageStore.usage.collectAsState()
            LaunchedEffect(Unit) { container.freeTierUsageStore.today() }
            usage.values.sumOf { it.requestsToday }.takeIf { it > 0 }?.let { "$it sent today" }
        }
        "TIME" -> dev.fonebrew.ui.rooms.relativeTime(first.createdAt)
        else -> null
    }
}

/** A new chat with a model ready: says who will answer and where, then gets out of the way. */
@Composable
private fun NewChatHint(line: ModelLine) {
    val c = LocalHyleColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Ask anything", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium, color = c.textHigh)
        Text(
            when (line.cloud) {
                true -> "A cloud model will answer, so what you send leaves this phone."
                false -> "The model runs on this phone. Nothing you write leaves it."
                null -> "This test build only repeats your message back."
            },
            style = MaterialTheme.typography.bodyLarge, color = c.textMid,
        )
    }
}

/**
 * docs/design/objects-3d.md §1's mini-chooser: On-device / Cloud · watched, cloud opt-in per use
 * (binding rule 2). [dev.fonebrew.ui.components.ProvenanceBadge] gives each option the same
 * glyph+label dual-channel identity every other provenance surface in this app uses — colour is
 * never the sole carrier of "this would leave your device."
 */
@Composable
private fun Object3dScopeChooserDialog(onPick: (Object3dGenScope, String?) -> Unit, onDismiss: () -> Unit) {
    val store = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container.object3dProviderStore
    val services = store.providers.collectAsState().value.filter { store.hasApiKey(it.id) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Make a 3D object", style = MaterialTheme.typography.titleSmall)
                Object3dScopeRow(
                    title = "On this phone",
                    subtitle = "Your chat model describes the shapes. Nothing leaves this phone.",
                    provenance = dev.fonebrew.domain.provenance.ProvenanceState.LOCAL,
                    onClick = { onPick(Object3dGenScope.ON_DEVICE, null) },
                )
                if (services.isEmpty()) Object3dScopeRow(
                    title = "In the cloud",
                    subtitle = "With Meshy or Tripo, once you set one up in Settings, Models.",
                    provenance = dev.fonebrew.domain.provenance.ProvenanceState.CLOUD,
                    onClick = { onPick(Object3dGenScope.CLOUD, null) },
                )
                services.forEach { s ->
                    Object3dScopeRow(
                        title = "With ${s.displayName}",
                        subtitle = "In the cloud, on your account there. For this one only.",
                        provenance = dev.fonebrew.domain.provenance.ProvenanceState.CLOUD,
                        onClick = { onPick(Object3dGenScope.CLOUD, s.id) },
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    HylePill("Cancel", onDismiss, tone = HylePillTone.TEXT)
                }
            }
        }
    }
}

@Composable
private fun Object3dScopeRow(
    title: String,
    subtitle: String,
    provenance: dev.fonebrew.domain.provenance.ProvenanceState,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        dev.fonebrew.ui.components.ProvenanceBadge(provenance, modifier = Modifier.padding(start = 8.dp))
    }
}

/** The picked file's own name, or null when its provider doesn't give one. */
private fun queryDisplayName(context: android.content.Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

/**
 * W1 (vision input): photos picked/captured but not yet sent, above the composer field. Each
 * thumbnail reuses [FileImage] (same decoder as the persisted-turn render branch) with a small
 * ✕ to drop it before send — matching this codebase's text-glyph convention rather than a
 * Material icon (no icon library is imported here today).
 */
@Composable
private fun PendingAttachmentStrip(attachments: List<PendingAttachment>, onRemove: (String) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(attachments, key = { it.id }) { attachment ->
            Box(modifier = Modifier.size(64.dp)) {
                FileImage(
                    path = attachment.path,
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                )
                Box(
                    Modifier.align(Alignment.TopEnd).size(48.dp).clickable(onClickLabel = "Take this picture off", role = androidx.compose.ui.semantics.Role.Button) { onRemove(attachment.id) }
                        .semantics { contentDescription = "Take this picture off" },
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Surface(
                        modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.surface, shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) { Box(contentAlignment = Alignment.Center) { Text("✕", style = MaterialTheme.typography.labelSmall) } }
                }
            }
        }
    }
}

/**
 * THREAD_TOPOLOGY_PLAN.md WP3's Compaction preview sheet (STUDIO_UX_SPEC.md §5.2): every row's
 * fate is resolved by [dev.fonebrew.domain.curation.CompactionPreviewPresenter] with NO model call —
 * nothing is generated or sent anywhere until [onRun] is tapped, which is
 * [dev.fonebrew.ui.ChatViewModel.runCompaction] actually calling the agent and mechanically
 * verifying F3 before anything is persisted (a violation surfaces as the sheet's sibling loud
 * dialog in [ChatScreen], never silently here).
 */
@Composable
private fun CompactionSheet(
    rows: List<dev.fonebrew.domain.curation.CompactionPreviewPresenter.Row>,
    running: Boolean,
    done: Pair<Int, Int>?,
    onStop: () -> Unit,
    onRun: () -> Unit,
    onDismiss: () -> Unit,
) {
    val nothing = rows.all { it.fate == dev.fonebrew.domain.curation.MessageFate.KEPT_VERBATIM }
    dev.fonebrew.ui.chat.ChatSheet({ if (!running) onDismiss() }) {
        val c = LocalHyleColors.current
        dev.fonebrew.ui.chat.SheetTitle("Shorten this chat")
        Text(
            if (nothing) "There is nothing to shorten yet. The last few messages always stay word for word, and so does what you marked to keep."
            else (if (rows.size == 1) "One message" else "${rows.size} messages") + ", and what happens to each. Your model gets them once you say so. Every message stays in the chat; only what the model reads gets shorter.",
            style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.padding(horizontal = 24.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(vertical = 12.dp)) {
            items(rows, key = { it.msgId }) { row ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(row.excerpt, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(
                        fateWords(row.fate), style = MaterialTheme.typography.bodySmall,
                        color = if (row.resolution.isFailureTombstone) MaterialTheme.colorScheme.error else c.textMid,
                    )
                }
            }
        }
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(done?.let { (n, of) -> "Shortening it, ${minOf(n + 1, of)} of $of" } ?: "Shortening it", style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.weight(1f))
                HylePill("Stop", onStop, tone = HylePillTone.TEXT)
            } else {
                HylePill("Shorten it", onClick = onRun, enabled = !nothing)
                HylePill("Take me back", onDismiss, tone = HylePillTone.TEXT)
            }
        }
    }
}

private fun fateWords(f: dev.fonebrew.domain.curation.MessageFate): String = when (f) {
    dev.fonebrew.domain.curation.MessageFate.KEPT_VERBATIM -> "Word for word"
    dev.fonebrew.domain.curation.MessageFate.FAITHFUL -> "In detail"
    dev.fonebrew.domain.curation.MessageFate.GIST -> "One line"
    dev.fonebrew.domain.curation.MessageFate.DROPPED -> "Left out"
    dev.fonebrew.domain.curation.MessageFate.TOMBSTONE -> "Failed before, noted"
}

private class NamedVersionsState {
    var all by mutableStateOf<List<dev.fonebrew.ui.chat.NamedVersion>>(emptyList())
    var open by mutableStateOf(false)
}

/** Reads them when the chat's own sheet opens, which says how many there are, and shows them when asked. */
@Composable
private fun NamedVersions(s: NamedVersionsState, viewModel: ChatViewModel, reading: Boolean) {
    LaunchedEffect(reading) { if (reading) s.all = viewModel.namedVersions() }
    if (s.open) NamedVersionsSheet(s.all, chosen = { viewModel.branchFrom(it); s.open = false }) { s.open = false }
}

/** The versions a person named in this chat, newest first. Choosing one puts the chat back on it. */
@Composable
private fun NamedVersionsSheet(versions: List<dev.fonebrew.ui.chat.NamedVersion>, chosen: (tip: String) -> Unit, onDismiss: () -> Unit) = dev.fonebrew.ui.chat.ChatSheet(onDismiss) {
    dev.fonebrew.ui.chat.SheetTitle("Versions you named")
    versions.forEach { v ->
        dev.fonebrew.ui.chat.SheetRow(
            v.name, HyleGlyph.BOOKMARK, listOf(dev.fonebrew.ui.rooms.relativeTime(v.at), firstWords(v.ends)).filter { it.isNotBlank() }.joinToString("  ·  "),
            trailing = if (v.here) { { com.asystemofcells.hyle.cells.HyleGlyphIcon(HyleGlyph.CHECK, LocalHyleColors.current.textHigh) } } else null,
            onClick = { chosen(v.tip) },
        )
    }
}

/**
 * THREAD_TOPOLOGY_PLAN.md WP7 — the Instruments panel: the full "what does the model see /
 * how sure was it / what did it cost" view behind the InstrumentsStrip's collapsed summary
 * line. Purely compositional — every card here already exists and was previously unmounted
 * (see the plan's "what already exists" inventory); this dialog is the first caller:
 *
 *  - `BudgetMeter` (`dev.fonebrew.ui.components.StateComponents`) over `assembled.meter` — the
 *    plan's named standalone budget-bar composable, mounted here for the first time anywhere
 *    in the app (repo-wide, it had zero callers before this WP). Shown as its own headline
 *    reading, ahead of [ScopeInspector]'s fuller included/cut ledger (whose own inline bar is
 *    a separate, pre-existing rendering of the same meter and is left as is — out of this
 *    WP's scope to touch that already-shipped component).
 *  - [ScopeInspector] over [assembled] — Doc 03's context-assembly floor ledger
 *    ([dev.fonebrew.domain.scope.ContextAssembly], wired to a real conversation for the first
 *    time by [dev.fonebrew.domain.instrument.InstrumentsAssembly] — see that object's KDoc for
 *    the honest caveat on what "included/cut" means for chat today).
 *  - [InputOutputCard] over [ledgerTotals] — the on-device usage ledger (Doc 07 "Myself"),
 *    folded down to this one conversation instead of the whole-account view.
 *  - [TokenHeatmap] over the last completed turn's per-token entropy, honest about
 *    [tokenAvailability] when the figures are an estimate or the model gave none.
 *
 * "Change scope" has nowhere to go yet: chat has no project-scope *picker* UI at all — this
 * WP wires the ledger reader, not a new scope-selection surface — so it is a documented
 * no-op rather than a pre-build of a feature this WP doesn't own.
 */
@Composable
private fun InstrumentsPanel(
    assembled: dev.fonebrew.domain.scope.ContextAssembly.Assembled?,
    tokenScores: List<dev.fonebrew.domain.inspect.TokenScore>,
    tokenAvailability: dev.fonebrew.domain.inspect.Availability,
    tokenNote: String?,
    ledgerTotals: dev.fonebrew.domain.ledger.LedgerAggregations.Totals,
    /** THREAD_TOPOLOGY_PLAN.md WP8's descriptive "delegated N · kept N · reverted N" card. */
    delegationCounts: dev.fonebrew.domain.thread.DelegationCounts.Counts,
    locale: java.util.Locale,
    /** The user's own display-currency preference (Cost epic, last mile) — see
     *  [dev.fonebrew.domain.cost.CurrencyPref]; never a fetched exchange rate. */
    currencyCode: String,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
            Column(
                Modifier
                    .padding(16.dp)
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Instruments",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    HylePill("Close", onDismiss, tone = HylePillTone.TEXT)
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))

                if (assembled != null) {
                    dev.fonebrew.ui.components.BudgetMeter(meter = assembled.meter)
                    Spacer(Modifier.height(12.dp))
                    dev.fonebrew.ui.components.ScopeInspector(
                        assembled = assembled,
                        onChangeScope = {}, // see class KDoc: no scope picker exists yet.
                    )
                } else {
                    Text(
                        "No active conversation yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))

                dev.fonebrew.ui.components.InputOutputCard(ledgerTotals, locale, currencyCode, showCost = true)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))

                Text("How sure the last answer was, word by word", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                dev.fonebrew.ui.components.TokenHeatmap(
                    cells = dev.fonebrew.domain.inspect.TokenInspector.heatmap(tokenScores),
                    availability = tokenAvailability,
                    summary = dev.fonebrew.domain.inspect.TokenInspector.summary(tokenScores, tokenAvailability),
                    note = tokenNote,
                )

                // THREAD_TOPOLOGY_PLAN.md WP8: "delegated N · kept N · reverted N" — purely
                // descriptive, no interpretation (binding constraint 3 / CLAUDE.md rule 4).
                // Hidden with nothing delegated yet rather than showing an all-zero row.
                if (delegationCounts.total > 0) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    dev.fonebrew.ui.components.DelegationCountsRow(delegationCounts)
                }
            }
        }
    }
}

/**
 * The reply as it arrives, in the same place and size it will keep. Tokens can be tinted by the
 * model's own certainty; words it reported nothing about stay in the ordinary ink.
 */
@Composable
private fun StreamingBubble(
    phase: GenPhase,
    tokens: List<GeneratedToken>,
    entropyColoring: Boolean,
    /** What is said while an image is made; null for anything else. */
    making: String?,
    object3dMode: Boolean = false,
    watched: Boolean = false,
    deciding: Boolean = false,
    summarizing: Boolean = false,
) {
    val c = LocalHyleColors.current
    val said = remember(tokens.size) { Thinking.split(tokens.joinToString("") { it.text }) }
    // One ramp of strength in one hue, so it reads without telling red from green.
    val low = c.textMid.copy(alpha = 0.55f)
    val waiting = when {
        making != null -> making
        object3dMode -> "Making the 3D object"
        summarizing -> "Writing the summary"
        deciding -> "Choosing who answers"
        phase == GenPhase.LOADING -> "Getting the model ready. The first time takes longest"
        tokens.isEmpty() -> "Thinking"
        said.open -> "Working it out"
        else -> null
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (watched) CloudLine(webSearch = false)
        if (waiting != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.textMid)
                Text(waiting, style = MaterialTheme.typography.bodyLarge, color = c.textMid)
            }
        } else {
            val annotated: AnnotatedString = buildAnnotatedString {
                // Reasoning written out before the answer stays folded away; the answer streams.
                var hidden = if (said.thought.isEmpty()) 0 else tokens.sumOf { it.text.length } - said.answer.length
                for (t in tokens) {
                    if (hidden > 0) { hidden -= t.text.length; continue }
                    val confidence = if (entropyColoring) Confidence.fromEntropy(t.entropy) else null
                    val color = if (confidence == null) c.textHigh else lerp(low, c.violet, confidence)
                    withStyle(SpanStyle(color = color)) { append(t.text) }
                }
            }
            Text(annotated, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** How the model got to its answer, for whoever wants it: closed until asked for. */
@Composable
private fun ThoughtFold(thought: String) {
    val c = LocalHyleColors.current
    var open by rememberSaveable(thought) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button) { open = !open }.heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(if (open) "Hide how it worked this out" else "How it worked this out", style = MaterialTheme.typography.bodyMedium, color = c.textMid)
            HyleGlyphIcon(if (open) HyleGlyph.UP else HyleGlyph.DOWN, c.textMid, size = 16.dp)
        }
        if (open) Text(thought, style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.padding(bottom = 12.dp))
    }
}

/** Shown on every reply that left the phone; a reply made here needs no mark. */
@Composable
private fun CloudLine(webSearch: Boolean, free: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ModelMark(cloud = true)
        Text(
            (if (webSearch) "From the cloud, could search the web" else "From the cloud") + (free?.let { ". $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = LocalHyleColors.current.textMid,
        )
    }
}

/**
 * One turn: the bubble plus its branch controls. The alternative pager (‹ 1/3 ›)
 * stays inline — it is navigation state at a real fork, not an action — while
 * actions live behind a long-press.
 */
@Composable
private fun MessageTurn(
    step: PathView.Step,
    enabled: Boolean,
    onSwitch: (Int) -> Unit,
    onLongPress: () -> Unit,
    isLast: Boolean = false,
    readingAloud: Boolean = false,
    onCopy: () -> Unit = {},
    onReadAloud: () -> Unit = {},
    onOpenPlaces: (List<DocPlace>) -> Unit = {},
    onTryAgain: () -> Unit = {},
    /** Draws the video a turn stands for, by its job. */
    videoCard: @Composable (String) -> Unit = {},
    /** Lane G / owner ruling 2026-09-06 (open-ux-decisions.md item G, G1-MODIFIED) — the three
     *  inputs [CostLinePresenter.resolve] needs to decide this turn's inline cost line. Defaults
     *  match the toggle's own default-off shape, so this composable stays backward compatible. */
    showPerTurnCost: Boolean = false,
    costCurrencyCode: String = dev.fonebrew.domain.cost.CurrencyPref.DEFAULT,
    costLocale: java.util.Locale = java.util.Locale.getDefault(),
    costSince: Long = 0,
    highlighted: Boolean = false,
    verdict: dev.fonebrew.domain.curation.Verdict? = null,
    bookmarked: Boolean = false,
    onVerdictUp: () -> Unit = {},
    onVerdictDown: () -> Unit = {},
    onToggleBookmark: () -> Unit = {},
    /** STUDIO_UX_SPEC.md §4.6: this turn's explicit compaction directive (must-include / fidelity
     *  dial), if the curation sheet ever set one — null means "use the default fidelity," same
     *  contract [dev.fonebrew.domain.curation.CompactionDirective] documents. Renders as a small
     *  persistent glyph on the bubble so the state stays visible without reopening the sheet. */
    directive: dev.fonebrew.domain.curation.CompactionDirective? = null,
    /** THREAD_TOPOLOGY_PLAN.md WP5/WP4: true when this step sits on or before a named [Version]'s
     *  tip on the active path — the same fact ThreadRail derives via its own backward pass over
     *  `versionsByTip`, reused here so the verdict-drag ribbon's capture-importance preview agrees
     *  with what ThreadRail shows for this node. */
    isOnVersionSpine: Boolean = false,
    /** THREAD_TOPOLOGY_PLAN.md WP2: non-null for a bridge node (interaction-model switch or
     *  Spawn) — [SummaryNodeCard] replaces the plain [MessageBubble] when set. */
    bridge: SummaryBridge? = null,
    onViewFullPrior: () -> Unit = {},
    /** "Compare alternatives" on the pager row — only ever shown when [PathView.Step.isBranchPoint]. */
    onCompare: () -> Unit = {},
    /** THREAD_TOPOLOGY_PLAN.md WP8: "Choose for me" beside the pager — [dev.fonebrew.ui.ChatViewModel.chooseForMe].
     *  Separate from [enabled] because a choose-for-me call runs a real model turn (`genPhase`),
     *  which [enabled] (driven by the streaming flag) doesn't reflect on its own. */
    onChooseForMe: () -> Unit = {},
    chooseForMeEnabled: Boolean = enabled,
    /** THREAD_TOPOLOGY_PLAN.md WP4: message drag gestures — see [MessageBubble]'s own KDoc for
     *  what each one does; all default to the toggles-off/no-op shape so every other MessageTurn
     *  caller (there are none today, but the parity with MessageBubble's own defaults matters)
     *  keeps compiling unchanged. */
    gestureToggles: MessageGestureToggles = MessageGestureToggles(),
    onVerdictDragCommit: (Int) -> Unit = {},
    onReplyDrag: () -> Unit = {},
    onQuoteDrag: () -> Unit = {},
    onBranchDrag: () -> Unit = {},
    onForkDrag: () -> Unit = {},
    onSpawnDrag: () -> Unit = {},
    /** docs/design/objects-3d.md §1: tapping an object3d node opens ObjectViewerRoom — the
     *  callback carries the node's (relativePath, format) metadata straight through. */
    onOpenObject3d: (relativePath: String, format: String) -> Unit = { _, _ -> },
) {
    val fromUser = step.node.role == Role.USER
    // costMinor is only ever recorded for a watched-cloud turn that reported usage — the single
    // provenance signal, reused below for both the header glyph and CostLinePresenter's decision
    // rather than adding a second source of truth for the same fact.
    val videoId = step.node.metadata[dev.fonebrew.data.video.VideoJobs.KEY_JOB]
    val watchedTurn = step.node.metadata["costMinor"] != null || videoId != null || MadeWhere.cloud(step.node.modelId) == true
    Column(modifier = Modifier.fillMaxWidth()) {
        if (bridge != null) {
            SummaryNodeCard(bridge = bridge, onViewFullPrior = onViewFullPrior)
        } else {
            MessageBubble(
                role = step.node.role,
                content = step.node.content,
                imagePath = step.node.metadata[Conversations.IMAGE_KEY],
                // W1: user-node photo attachments — a different metadata key and visual slot from
                // the assistant-generated-image branch above (they're never both present on one node).
                attachments = Attachments.decode(step.node.metadata[Conversations.ATTACHMENTS_KEY]),
                object3dPath = step.node.metadata[dev.fonebrew.data.Object3dNodeMeta.KEY_FILE],
                video = videoId?.let { { videoCard(it) } },
                object3dFormat = step.node.metadata[dev.fonebrew.data.Object3dNodeMeta.KEY_FORMAT],
                onOpenObject3d = {
                    val path = step.node.metadata[dev.fonebrew.data.Object3dNodeMeta.KEY_FILE]
                    val format = step.node.metadata[dev.fonebrew.data.Object3dNodeMeta.KEY_FORMAT]
                    if (path != null && format != null) onOpenObject3d(path, format)
                },
                cut = CutShort.line(step.node.metadata),
                // costMinor is only ever recorded for a watched-cloud turn that reported usage
                // (LedgerComponents.kt) — reuse it as the provenance signal rather than adding a
                // second source of truth for the same fact.
                watched = watchedTurn,
                isLast = isLast,
                enabled = enabled,
                readingAloud = readingAloud,
                onCopy = onCopy,
                onReadAloud = onReadAloud,
                onTryAgain = onTryAgain,
                // Lane G / owner ruling 2026-09-06 (G1-MODIFIED): CostLinePresenter is the one
                // place the toggle x provenance x metadata-presence decision gets made — this
                // composable just renders whatever comes back, never re-derives it.
                costLineText = CostLinePresenter.resolve(
                    showPerTurnCost = showPerTurnCost,
                    provenance = if (watchedTurn) TurnProvenance.CLOUD else TurnProvenance.ON_DEVICE,
                    metadata = TurnCostMetadata.from(
                        step.node.metadata["costMinor"],
                        step.node.metadata["tokensIn"],
                        step.node.metadata["tokensOut"],
                        step.node.metadata[TurnCostMetadata.EXACT_KEY],
                    ).takeIf { step.node.createdAt >= costSince }, // what came before was in another currency
                    currencyCode = costCurrencyCode,
                    locale = costLocale,
                ),
                // W2: web-search provenance — "webSearch" records the model was allowed to search
                // this turn (the watched-object fact) independent of whether any source came back;
                // "sources" is only ever non-empty when the provider's tool actually returned one.
                webSearch = step.node.metadata[Conversations.WEB_SEARCH_KEY] == "true",
                free = step.node.metadata[Conversations.FREE_KEY],
                chosen = step.node.metadata[Conversations.CHOSEN_KEY],
                searchPaused = step.node.metadata[Conversations.SEARCH_PAUSED_KEY] == "true",
                sources = Sources.decode(step.node.metadata[Conversations.SOURCES_KEY]),
                places = DocMetadata.decodePlaces(step.node.metadata[DocMetadata.PLACES_KEY]),
                missingDocuments = DocMetadata.decodeRefs(step.node.metadata[DocMetadata.MISSING_KEY]),
                onOpenPlaces = onOpenPlaces,
                onLongPress = onLongPress,
                highlighted = highlighted,
                verdict = verdict,
                bookmarked = bookmarked,
                directive = directive,
                isOnVersionSpine = isOnVersionSpine,
                onVerdictUp = onVerdictUp,
                onVerdictDown = onVerdictDown,
                onToggleBookmark = onToggleBookmark,
                gestureToggles = gestureToggles,
                onVerdictDragCommit = onVerdictDragCommit,
                onReplyDrag = onReplyDrag,
                onQuoteDrag = onQuoteDrag,
                onBranchDrag = onBranchDrag,
                onForkDrag = onForkDrag,
                onSpawnDrag = onSpawnDrag,
            )
        }
        if (step.isBranchPoint) {
            // Fixed per audit: five controls (‹, n/m, ›, "Compare alternatives", "Choose for me")
            // in one fixed-width Row clip/overflow on a phone-width screen — the same
            // horizontalScroll fix applied to every other packed control row in this file.
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = if (fromUser) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HyleGlyphButton(HyleGlyph.BACK, "Previous version", { onSwitch(-1) }, enabled = enabled, size = 44.dp, glyphSize = 18.dp)
                Text("${step.activeAlternative} of ${step.alternativeCount}", style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textMid)
                HyleGlyphButton(HyleGlyph.FORWARD, "Next version", { onSwitch(+1) }, enabled = enabled, size = 44.dp, glyphSize = 18.dp)
                HylePill("Versions", onCompare, enabled = enabled, tone = HylePillTone.TEXT, height = 44.dp)
                HylePill("Choose for me", onChooseForMe, enabled = chooseForMeEnabled, tone = HylePillTone.TEXT, height = 44.dp)
            }
        }
    }
}

/** The four verdict detents' human labels (STUDIO_UX_SPEC.md §4.2) — shared by the chevron row's
 *  inline label and, since THREAD_TOPOLOGY_PLAN.md WP4, the verdict-drag commit's snackbar. */
private fun verdictLabel(grade: Int): String = when (grade) {
    2 -> "reference-grade"
    1 -> "useful"
    -1 -> "off"
    -2 -> "wrong"
    else -> "cleared"
}

/** One council voice (§4b): agent label, its answer, and a "continue with this". */
@Composable
private fun CouncilCardView(card: CouncilCard, enabled: Boolean, onContinue: () -> Unit, onOpenPlaces: (List<DocPlace>) -> Unit) {
    val c = LocalHyleColors.current
    Column(
        Modifier.fillMaxWidth().background(c.raised, RoundedCornerShape(24.dp)).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(card.agent, style = MaterialTheme.typography.titleSmall, color = c.textHigh)
        Text(
            card.text.ifBlank { if (card.done) "No answer" else "Thinking" },
            style = MaterialTheme.typography.bodyLarge,
            color = if (card.text.isBlank()) c.textMid else c.textHigh,
        )
        card.cut?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMid) }
        if (card.places.isNotEmpty() || card.missing.isNotEmpty()) PlacesFooter(card.places, card.missing, onOpenPlaces)
        if (card.done && card.nodeId != null) HylePill("Continue with this", onContinue, enabled = enabled, secondary = true)
    }
}

/** docs/design/objects-3d.md §1/§3: the in-bubble affordance for a 3D-object turn — no inline
 *  WebGL render inside the message list (that's what the locked-down ObjectViewerRoom is for),
 *  just an honest label naming the format and a button to open it. */
@Composable
private fun Object3dTurnCard(path: String, format: String?, onOpen: () -> Unit) {
    val store = (LocalContext.current.applicationContext as dev.fonebrew.FonebrewApp).container.object3dStore
    val file = remember(path) { java.io.File(store.dir, path.substringAfterLast('/')) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "3D object" + (format?.let { ", $it" } ?: ""),
            style = MaterialTheme.typography.bodyLarge,
        )
        HylePill("Open it", onOpen, secondary = true, glyph = HyleGlyph.SOLID)
        if (file.isFile) dev.fonebrew.ui.components.KeepOrShare(file)
    }
}

@Composable
private fun MessageBubble(
    role: Role,
    content: String,
    imagePath: String?,
    /** W1: user-node photo attachments — a different metadata key and slot from the assistant-
     *  generated-image branch ([imagePath]); the two are never both present on one node. */
    attachments: List<Attachments.Attachment> = emptyList(),
    /** How it ended before it was done, in words, or null when it was finished. */
    cut: String?,
    /** costMinor is only ever recorded for a watched-cloud turn that reported usage — reused as
     *  the provenance signal for the "☁"/"⌂" header glyph and Hyle's Radiant/Reflective pulse. */
    watched: Boolean = false,
    /** The newest turn on the path: the only one that can be asked again. */
    isLast: Boolean = false,
    enabled: Boolean = true,
    readingAloud: Boolean = false,
    onCopy: () -> Unit = {},
    onReadAloud: () -> Unit = {},
    onTryAgain: () -> Unit = {},
    /** Lane G / owner ruling 2026-09-06 (open-ux-decisions.md item G, G1-MODIFIED): the exact
     *  line to render, already resolved by [CostLinePresenter.resolve] (toggle state x
     *  provenance x metadata presence) — `null` renders nothing. This composable never sees the
     *  raw costMinor/tokensIn/tokensOut strings or the Settings toggle itself; it only renders
     *  what the presenter decided, which is what keeps it thin. */
    costLineText: String? = null,
    // W2: web search provenance. webSearch = the model was allowed to search this turn (the
    // watched-object fact, recorded regardless of whether it actually searched); sources = the
    // results the provider's tool actually surfaced, if any; searchPaused = the server-side
    // search loop hit its round cap mid-turn.
    webSearch: Boolean = false,
    /** Set on an answer that used a free allowance: who was asked and why. */
    free: String? = null,
    /** Set on an answer from a model that this phone chose: how it came to that. */
    chosen: String? = null,
    searchPaused: Boolean = false,
    sources: List<Source> = emptyList(),
    /** Where in the chat's documents this reply was given to read. */
    places: List<DocPlace> = emptyList(),
    missingDocuments: List<DocRef> = emptyList(),
    onOpenPlaces: (List<DocPlace>) -> Unit = {},
    onLongPress: () -> Unit,
    highlighted: Boolean = false,
    /** docs/design/objects-3d.md §1/§8 — non-null exactly on an object3d turn ([object3dFormat]
     *  is the sibling `object3d.format` value: an [dev.fonebrew.domain.object3d.Object3dFormat]
     *  name, or [dev.fonebrew.data.Object3dNodeMeta.DSL_JSON_FORMAT] for an on-device scene).
     *  [onOpenObject3d] opens the viewer; a no-op default keeps every other call site compiling. */
    object3dPath: String? = null,
    object3dFormat: String? = null,
    /** A video's place in the chat, in place of the text. */
    video: (@Composable () -> Unit)? = null,
    onOpenObject3d: () -> Unit = {},
    /** Curation Instrument additions (STUDIO_UX_SPEC.md §4.2/§4.3) — all optional/no-op by
     *  default so every other [MessageBubble] call site (StreamingBubble etc. don't call this
     *  composable, but any future one) keeps compiling unchanged. */
    verdict: dev.fonebrew.domain.curation.Verdict? = null,
    bookmarked: Boolean = false,
    onVerdictUp: () -> Unit = {},
    onVerdictDown: () -> Unit = {},
    onToggleBookmark: () -> Unit = {},
    /** STUDIO_UX_SPEC.md §4.6 — see [MessageTurn]'s own KDoc for this param; null (the default)
     *  renders no glyph, same as every turn before this WP had. */
    directive: dev.fonebrew.domain.curation.CompactionDirective? = null,
    /** See [MessageTurn]'s own KDoc — feeds [VerdictDragRibbon]'s capture-importance preview. */
    isOnVersionSpine: Boolean = false,
    /**
     * THREAD_TOPOLOGY_PLAN.md WP4 — the drag gestures this bubble now arbitrates via
     * `Modifier.messageGestures` (`MessageGestures.kt`), on top of the plain tap controls above:
     * hold 150ms then pull up/down = the verdict ribbon (annotation only — patent design-around,
     * see [dev.fonebrew.domain.gesture.MessageDragLogic]'s KDoc); pull left = reply-quote into the
     * composer; pull right + release = quote into the composer; pull right + hold ≥400ms = the
     * Branch/Fork/Spawn radial fan (Owner decision 1); 500ms stationary = [onLongPress] (same
     * TurnActionsSheet the plain long-press already opens); double-tap = [onToggleBookmark] (same
     * as before — now routed through the same classifier instead of `combinedClickable`). All
     * default to no-ops so this composable's shape is backward compatible.
     */
    gestureToggles: MessageGestureToggles = MessageGestureToggles(),
    onVerdictDragCommit: (Int) -> Unit = {},
    onReplyDrag: () -> Unit = {},
    onQuoteDrag: () -> Unit = {},
    onBranchDrag: () -> Unit = {},
    onForkDrag: () -> Unit = {},
    onSpawnDrag: () -> Unit = {},
) {
    val fromUser = role == Role.USER
    val haptics = rememberHyleHaptics()
    var dragPreviewGrade by remember { mutableStateOf<Int?>(null) }
    var draggingVertical by remember { mutableStateOf(false) }
    var horizontalHint by remember { mutableStateOf<HorizontalDragDirection?>(null) }
    var radialAnchor by remember { mutableStateOf<Offset?>(null) }

    val c = LocalHyleColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (fromUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A reply carries its own row of actions; your own message needs one quiet way to the same sheet.
        if (fromUser) HyleGlyphButton(HyleGlyph.MORE, "Message actions", onLongPress, size = 44.dp, glyphSize = 18.dp, tint = c.textMid)
        Column(
            modifier = if (fromUser) Modifier.weight(1f, fill = false) else Modifier.fillMaxWidth(),
            horizontalAlignment = if (fromUser) Alignment.End else Alignment.Start,
        ) {
            // Wraps just the Card (not the whole turn) so the radial fan's anchor Offset — which
            // messageGestures reports relative to THIS Box's own pointerInput node — lines up with
            // where HyleRadialMenu draws it, with no cross-composable coordinate conversion.
            ApartFromIt { Box {
                val shape = if (fromUser) USER_SHAPE else RoundedCornerShape(12.dp)
                Column(
                    modifier = Modifier
                        .then(if (fromUser) Modifier else Modifier.fillMaxWidth())
                        .messageGestures(
                            enabled = true,
                            toggles = gestureToggles,
                            haptics = haptics,
                            callbacks = MessageGestureCallbacks(
                                // Fixed per audit: [enabled] gates the whole gesture channel (it
                                // has to, to keep reply/quote/radial/long-press role-agnostic per
                                // this file's own KDoc above), so the verdict-drag callbacks need
                                // their own per-role no-op here — a user's own message has no
                                // tappable verdict equivalent (VerdictBookmarkRow's showVerdict
                                // below is already assistant-only), so a vertical drag on one must
                                // not be able to commit a Verdict either.
                                onVerdictPreview = { grade ->
                                    if (role == Role.ASSISTANT) {
                                        draggingVertical = true
                                        dragPreviewGrade = grade
                                    }
                                },
                                onCommitVerdict = { grade ->
                                    if (role == Role.ASSISTANT) {
                                        draggingVertical = false
                                        dragPreviewGrade = null
                                        onVerdictDragCommit(grade)
                                    }
                                },
                                onReply = {
                                    horizontalHint = null
                                    onReplyDrag()
                                },
                                onQuote = {
                                    horizontalHint = null
                                    onQuoteDrag()
                                },
                                onHorizontalPreview = { direction -> horizontalHint = direction },
                                onOpenRadial = { anchor -> radialAnchor = anchor },
                                onLongPress = onLongPress,
                                onDoubleTap = onToggleBookmark,
                                onGestureEnded = {
                                    draggingVertical = false
                                    dragPreviewGrade = null
                                    horizontalHint = null
                                },
                            ),
                        )
                        .semantics {
                            // Binding constraint 4 / STUDIO_UX_SPEC.md §4: every gesture ships a
                            // TalkBack custom action with the same name as its tappable control.
                            customActions = buildList {
                                if (role == Role.ASSISTANT) {
                                    add(CustomAccessibilityAction("Rate up") { onVerdictUp(); true })
                                    add(CustomAccessibilityAction("Rate down") { onVerdictDown(); true })
                                }
                                add(CustomAccessibilityAction(if (bookmarked) "Remove bookmark" else "Bookmark message") { onToggleBookmark(); true })
                                // STUDIO_UX_SPEC.md §4.6: "TalkBack exposes each [directive glyph]
                                // as a named action" — both open the same TurnActionsSheet the
                                // corner glyph itself has no tap target of its own, mirroring how
                                // "Open message actions" below already does the same for long-press.
                                if (directive?.mustInclude == true) {
                                    add(CustomAccessibilityAction("Must-include: open to change") { onLongPress(); true })
                                }
                                if (directive != null) {
                                    add(CustomAccessibilityAction("Fidelity ${directive.fidelity.name}: open to change") { onLongPress(); true })
                                }
                                add(CustomAccessibilityAction("Reply") { onReplyDrag(); true })
                                add(CustomAccessibilityAction("Quote in composer") { onQuoteDrag(); true })
                                add(CustomAccessibilityAction("Branch from here") { onBranchDrag(); true })
                                add(CustomAccessibilityAction("Fork from here") { onForkDrag(); true })
                                add(CustomAccessibilityAction("Spawn from here") { onSpawnDrag(); true })
                                add(CustomAccessibilityAction("Open message actions") { onLongPress(); true })
                            }
                        }
                        // S9: the current find-in-chat hit gets an outline, a shape cue as well as a colour.
                        .then(if (highlighted) Modifier.border(2.dp, c.textHigh, shape) else Modifier)
                        .then(if (fromUser) Modifier.background(c.inset, shape).padding(horizontal = 18.dp, vertical = 12.dp) else Modifier),
                ) {
                    ApartFromIt {
                        Column(if (highlighted && !fromUser) Modifier.padding(10.dp) else Modifier) {
                            if (watched) {
                                CloudLine(webSearch, free)
                                Spacer(Modifier.height(if (chosen == null) 8.dp else 2.dp))
                            }
                            if (chosen != null) {
                                Text(chosen, style = MaterialTheme.typography.bodySmall, color = c.textMid)
                                Spacer(Modifier.height(8.dp))
                            }
                            // W1: user-node photo attachments render as a thumbnail row above the
                            // text — a different metadata key and slot from the assistant-generated-
                            // image branch below.
                            if (attachments.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(attachments) { a ->
                                        FileImage(
                                            path = a.path,
                                            modifier = Modifier.size(120.dp).clip(RoundedCornerShape(16.dp)),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                            when {
                                // An image turn: the node's payload is the generated file (§6).
                                imagePath != null -> dev.fonebrew.ui.components.MadePicture(imagePath)
                                // A 3D-object turn (docs/design/objects-3d.md §1/§8): no inline
                                // render (WebGL needs the locked-down ObjectViewerRoom, §3) — a
                                // tappable card opens it.
                                video != null -> video()
                                object3dPath != null -> Object3dTurnCard(object3dPath, format = object3dFormat, onOpen = onOpenObject3d)
                                role == Role.SYSTEM -> Text(content, style = MaterialTheme.typography.bodyMedium, color = c.textMid)
                                fromUser -> Text(content, style = MaterialTheme.typography.bodyLarge)
                                // Persisted model turns render as markdown (legibility); the
                                // live stream keeps per-token entropy colouring instead. We run
                                // the text through the JVM-tested StreamingMarkdown.reconcile so a
                                // turn that was stopped mid-fence (a dangling ``` that would swallow
                                // the rest of the bubble) renders cleanly; it's idempotent on
                                // well-formed markdown, so a complete turn passes through unchanged.
                                else -> {
                                    val said = remember(content) { Thinking.split(content) }
                                    if (said.thought.isNotEmpty()) ThoughtFold(said.thought)
                                    Markdown(content = StreamingMarkdown.reconcile(said.answer).text)
                                }
                            }
                            ApartFromIt {
                                if (cut != null || costLineText != null || sources.isNotEmpty() || searchPaused || places.isNotEmpty() || missingDocuments.isNotEmpty()) {
                                    Spacer(Modifier.height(10.dp))
                                    PlacesFooter(places, missingDocuments, onOpenPlaces)
                                    // Cost (G1-MODIFIED, Lane G): a small, subdued per-turn line — only
                                    // ever present when CostLinePresenter.resolve found the Settings
                                    // toggle on, a CLOUD turn, and recorded metadata all at once. Quiet
                                    // by design (label-typography only, no hue-only semantics — the owner
                                    // is red-green colorblind): this reads as a footnote, not a badge.
                                    if (costLineText != null) {
                                        Text(
                                            costLineText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.textMid,
                                        )
                                    }
                                    if (cut != null) {
                                        Text(cut, style = MaterialTheme.typography.bodySmall, color = c.textMid)
                                    }
                                    // W2: sources footer — each row opens the link via ACTION_VIEW;
                                    // runCatching covers the no-app-can-handle-this case (e.g. a device
                                    // with no browser), surfacing a toast on that failure so the tap
                                    // doesn't silently do nothing.
                                    if (sources.isNotEmpty()) {
                                        val context = LocalContext.current
                                        for (source in sources) {
                                            Text(
                                                source.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = c.violet,
                                                textDecoration = TextDecoration.Underline,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 40.dp)
                                                    .clickable {
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.url)))
                                                        }.onFailure {
                                                            Toast.makeText(context, "No app to open this link", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                    .padding(vertical = 2.dp),
                                            )
                                        }
                                    }
                                    // v1, no auto-resume: just the visible note (plan §Capturing sources).
                                    if (searchPaused) {
                                        Text(
                                            "The search stopped at its limit. Send \"continue\" to go on.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.textMid,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                // Fixed per audit: STUDIO_UX_SPEC.md §4.6's compaction-directive glyph — a pin for
                // Must-include plus 0-3 fidelity dots — used to exist only inside TurnActionsSheet;
                // this is its persistent, always-visible trace on the bubble itself.
                if (directive != null) {
                    CompactionDirectiveGlyph(
                        directive = directive,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                    )
                }
                // Owner decision 1 / plan's "Gesture arbitration": pull right + hold ≥400ms fans
                // Branch/Fork/Spawn at the drag's anchor point. Glyphs are plain DrawScope
                // primitives (no icon asset needed for three items); HyleHaptics.tap() on each
                // pick is HyleRadialMenu's own built-in feedback, not duplicated here.
                radialAnchor?.let { anchor ->
                    HyleRadialMenu(
                        visible = true,
                        anchor = anchor,
                        items = listOf(
                            HyleRadialMenuItem(
                                label = "Branch",
                                glyph = { tint -> drawLine(tint, center.copy(y = 0f), center, strokeWidth = 3f) },
                                onClick = onBranchDrag,
                            ),
                            HyleRadialMenuItem(
                                label = "Fork",
                                glyph = { tint -> drawCircle(tint, radius = size.minDimension / 3f) },
                                onClick = onForkDrag,
                            ),
                            HyleRadialMenuItem(
                                label = "Spawn",
                                glyph = { tint -> drawRect(tint, topLeft = center * 0.4f, size = size * 0.5f) },
                                onClick = onSpawnDrag,
                            ),
                        ),
                        onDismiss = { radialAnchor = null },
                    )
                }
            } }
            // The judgment ribbon while a vertical drag is live (§4.2), and a lighter hint for the
            // horizontal reply/quote channel — both purely additive to the tappable row below,
            // never a replacement for it.
            if (draggingVertical) {
                VerdictDragRibbon(
                    visible = true,
                    grade = dragPreviewGrade,
                    bookmarked = bookmarked,
                    // Fixed per audit: was hardcoded false ("not plumbed to the bubble in this
                    // WP") — now the caller-computed fact (see [MessageTurn]'s KDoc for how it's
                    // derived), so the "would keep: …" preview agrees with ThreadRail.
                    isOnVersionSpine = isOnVersionSpine,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            HorizontalDragHint(direction = horizontalHint, modifier = Modifier.padding(top = 4.dp))
            if (role == Role.ASSISTANT) {
                ReplyActions(
                    text = object3dPath == null && imagePath == null && video == null, canRetry = isLast && video == null, enabled = enabled,
                    readingAloud = readingAloud, bookmarked = bookmarked, grade = verdict?.grade,
                    onCopy = onCopy, onReadAloud = onReadAloud, onTryAgain = onTryAgain,
                    onToggleBookmark = onToggleBookmark, onMore = onLongPress,
                )
            } else if (bookmarked) {
                HyleGlyphIcon(HyleGlyph.BOOKMARK, c.textMid, Modifier.padding(top = 4.dp).semantics { contentDescription = "Bookmarked" }, size = 16.dp, solid = true)
            }
        }
    }
}

/**
 * STUDIO_UX_SPEC.md §4.6: "Compaction directives show as tiny edge glyphs on the bubble (pin
 * glyph for must-include; 0–3 fidelity dots)." A pin when [CompactionDirective.mustInclude], plus
 * a 3-dot ladder mirroring TurnActionsSheet's own F0..F3 fidelity dial — so an explicit directive
 * stays visible on the thread itself, not just inside the sheet that set it.
 */
@Composable
private fun CompactionDirectiveGlyph(
    directive: dev.fonebrew.domain.curation.CompactionDirective,
    modifier: Modifier = Modifier,
) {
    val c = LocalHyleColors.current
    val filledDots = when (directive.fidelity) {
        dev.fonebrew.domain.curation.Fidelity.F0 -> 0
        dev.fonebrew.domain.curation.Fidelity.F1 -> 1
        dev.fonebrew.domain.curation.Fidelity.F2 -> 2
        dev.fonebrew.domain.curation.Fidelity.F3 -> 3
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.raised.copy(alpha = 0.92f))
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (directive.mustInclude) {
            Text(
                "📌",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(end = 3.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            repeat(3) { i ->
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (i < filledDots) c.violet else c.hairline),
                )
            }
        }
    }
}

private val USER_SHAPE = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomEnd = 6.dp, bottomStart = 24.dp)

/** What people do with a reply, one tap each; rating, branching and the rest are behind More. */
@Composable
private fun ReplyActions(
    text: Boolean,
    canRetry: Boolean,
    enabled: Boolean,
    readingAloud: Boolean,
    bookmarked: Boolean,
    grade: Int?,
    onCopy: () -> Unit,
    onReadAloud: () -> Unit,
    onTryAgain: () -> Unit,
    onToggleBookmark: () -> Unit,
    onMore: () -> Unit,
) {
    val c = LocalHyleColors.current
    Row(
        // Lines the first glyph up with the text above it.
        Modifier.fillMaxWidth().offset(x = (-12).dp).padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (text) {
            HyleGlyphButton(HyleGlyph.COPY, "Copy", onCopy, size = 44.dp, glyphSize = 20.dp, tint = c.textMid)
            HyleGlyphButton(
                if (readingAloud) HyleGlyph.STOP else HyleGlyph.SPEAK, if (readingAloud) "Stop reading" else "Read aloud",
                onReadAloud, size = 44.dp, glyphSize = 20.dp, tint = if (readingAloud) c.textHigh else c.textMid,
            )
        }
        if (canRetry) HyleGlyphButton(HyleGlyph.RETRY, "Try again", onTryAgain, enabled = enabled, size = 44.dp, glyphSize = 20.dp, tint = c.textMid)
        HyleGlyphButton(
            HyleGlyph.BOOKMARK, if (bookmarked) "Remove bookmark" else "Bookmark", onToggleBookmark,
            size = 44.dp, glyphSize = 20.dp, tint = if (bookmarked) c.textHigh else c.textMid, solid = bookmarked,
        )
        HyleGlyphButton(HyleGlyph.MORE, "More actions", onMore, size = 44.dp, glyphSize = 20.dp, tint = c.textMid)
        if (grade != null) {
            Text(verdictLabel(grade).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = c.textMid)
        }
    }
}
