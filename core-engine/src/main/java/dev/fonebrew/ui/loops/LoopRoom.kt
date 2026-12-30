package dev.fonebrew.ui.loops

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.NodeRunStatus
import dev.fonebrew.domain.loop.RunPhase
import dev.fonebrew.domain.loop.RunView
import dev.fonebrew.domain.loop.EditHistory
import dev.fonebrew.domain.loop.KeptDraft
import dev.fonebrew.domain.loop.printOf
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopParams
import dev.fonebrew.domain.loop.LoopProvenance
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.domain.loop.authoring.GatewayConditionPresenter
import dev.fonebrew.domain.loop.authoring.RunViewAction
import dev.fonebrew.domain.loop.authoring.RunViewStateClass
import dev.fonebrew.domain.docs.DocLoopKeys
import dev.fonebrew.domain.docs.DocPlace
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.ui.docs.PlacesSheet
import androidx.activity.compose.BackHandler
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HyleWordTabs
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.chat.ComposerNotice
import dev.fonebrew.ui.rooms.RoomHeader
import dev.fonebrew.ui.rooms.SettingsNote
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.loop.ToolNodes
import dev.fonebrew.data.loop.LoopEgressMemory
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** Purpose, Steps and Map, in the order of their tabs. Steps is where a loop opens. */
private enum class LoopEditorView { INTENT, STAGE, GRAPH }

/** The document maker, open on [docId] or on the choice of one. */
private data class MakingFrom(val docId: String?)

/**
 * The Loop editor: a free-form **graph** editor on a dot-grid canvas (docs/design/workflow-builder.md).
 * Drag a node to move it; **long-press the canvas to add** a node (Task / Gateway / End) via a
 * radial fan menu anchored at the touch point; **tap** a task/gateway to edit its name,
 * instructions and model; **long-press a node** for its own radial fan (Connect / Edit / Delete).
 * Connect is tap-to-connect (radial → Connect → tap the target). The graph runs via [GraphRunner]
 * (arbitrary graphs, gateway branching on edge labels) and saves as standard BPMN 2.0.
 * Generation/run is owner-verified — no model in CI.
 */
@Composable
fun LoopRoom(
    onClose: () -> Unit,
    /** A search hit's loop id (dev.fonebrew.ui.search.SearchOverlay's "open" action) — loaded
     *  into the builder the moment this loop's saved definition is available, then consumed via
     *  [onInitialLoopConsumed] so re-entering this room later (without a pending id) never
     *  re-loads it over whatever the user is now editing. `null` for every non-search entry
     *  (the tab-bar/spatial-nav path), which is why this whole feature is additive. */
    initialLoopId: String? = null,
    onInitialLoopConsumed: () -> Unit = {},
    /** A document to make a loop from, by id: the maker opens on it straight away. */
    initialDocId: String? = null,
    onInitialDocConsumed: () -> Unit = {},
    /** Starts a chat that answers from a document; null hides the way there. */
    onAskDocument: ((DocRef) -> Unit)? = null,
    /** Opens a chat by where it starts, for a run carried on as one. */
    onOpenChat: ((rootId: String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as FonebrewApp).container
    val runnable = remember { container.modelRegistry.allSpecs().filter { container.engineProvider.isRunnable(it) } }
    val density = LocalDensity.current.density
    val store = container.loopStore
    val savedLoops by store.loops.collectAsState()
    // What was open when this room last closed, or Android closed the app, with the changes nobody saved.
    val drafts = container.loopDrafts
    val shelf by drafts.shelf.collectAsState()
    val first = remember {
        val model = runnable.firstOrNull()?.id
        drafts.shelf.value.open?.let { Placed.kept(it, store::get, density, model) } ?: Placed.blank(density, model)
    }
    val nodes = remember { mutableStateListOf<LoopNode>().apply { addAll(first.now.nodes) } }
    val edges = remember { mutableStateListOf<LoopEdge>().apply { addAll(first.now.edges) } }
    var objective by remember { mutableStateOf(first.now.objective) }
    var loopId by remember { mutableStateOf(first.loopId) }
    var loopName by remember { mutableStateOf(first.name) }
    /** The loop as it is saved, to tell what isn't; null for one that never was. */
    var asSaved by remember { mutableStateOf(first.before) }
    var base by remember { mutableStateOf(first.base) }
    /** What came back with changes in it, so the page can say so until something is done. */
    var cameBack by remember { mutableStateOf(first.now.takeIf { first.changed }) }
    // Loops opens on the list of loops; a loop someone asked for opens straight into the editor.
    var inLibrary by rememberSaveable { mutableStateOf(initialLoopId == null) }

    // The run belongs to the app, not to this room: it goes on when the room closes. What follows reads
    // it only while the loop on screen is the one that ran.
    val work = container.loopRun
    var draftToken by remember { mutableStateOf(first.token) }
    val mine = work.owner == (loopId ?: draftToken)
    val running = work.running && mine
    val graphResult = work.result.takeIf { mine }
    val ranNodeIds = if (mine) work.ranNodeIds else emptySet()
    val runError = work.error.takeIf { mine }
    val liveSteps = if (mine) work.steps else emptyList()
    val runView = if (mine) work.view else RunView.IDLE
    val runBudget = work.budget.takeIf { mine }
    val loggedNote = work.note.takeIf { mine }
    val askToNotify = dev.fonebrew.ui.notice.rememberAskToNotify()
    var savedNote by remember { mutableStateOf<String?>(null) }
    var notKept by remember { mutableStateOf<String?>(null) }
    // P3: run sheet (params + budget) + live streaming step list + a cancellable run job.
    var showRunSheet by remember { mutableStateOf(false) }
    /** What the loop was told, while a trial of it is on screen. */
    var trying by remember { mutableStateOf<Map<String, String>?>(null) }
    var timing by remember { mutableStateOf<Loop?>(null) }
    var showTimings by rememberSaveable { mutableStateOf(false) }
    val timings by container.loopsByThemselves.kept.collectAsState()
    // Live run view: a pure fold over the GraphRunner event stream (RunViewReducer). `nowMs` only
    // exists so elapsed times tick while a run is in flight.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        while (running) { nowMs = System.currentTimeMillis(); delay(200) }
        nowMs = System.currentTimeMillis()
    }

    val egressMemory = remember { LoopEgressMemory(context) }
    val currency by container.pricingStore.currencyCode.collectAsState()
    var configNodeId by remember { mutableStateOf<String?>(null) }
    var menuNodeId by remember { mutableStateOf<String?>(null) }
    var addAt by remember { mutableStateOf<Offset?>(null) }
    var connectingFrom by remember { mutableStateOf<String?>(null) }
    var pendingEdge by remember { mutableStateOf<Pair<String, String>?>(null) } // gateway edge awaiting a label
    var showSave by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showRuns by rememberSaveable { mutableStateOf(false) }
    var describing by rememberSaveable { mutableStateOf(false) }
    // The document maker: open, and on which document if one was already chosen.
    var makingFrom by remember { mutableStateOf(if (initialDocId != null) MakingFrom(initialDocId) else null) }
    LaunchedEffect(initialDocId) { if (initialDocId != null) { makingFrom = MakingFrom(initialDocId); onInitialDocConsumed() } }
    var readingPlaces by remember { mutableStateOf<List<DocPlace>?>(null) }
    var syncNote by remember { mutableStateOf<String?>(null) }
    var showExportPackage by remember { mutableStateOf(false) }
    var showImportPackage by remember { mutableStateOf(false) }
    var packageNote by remember { mutableStateOf<String?>(null) }
    var showTemplates by remember { mutableStateOf(false) }
    var templateImportBytes by remember { mutableStateOf<ByteArray?>(null) }

    var view by rememberSaveable { mutableStateOf(LoopEditorView.STAGE) }
    // Why a step couldn't be moved or added where it was asked for.
    var stageActionNote by remember { mutableStateOf<String?>(null) }
    var stageDeleteTargetId by remember { mutableStateOf<String?>(null) }
    // "objective", or the id of the step whose words are on a page of their own.
    var fullScreenEditTarget by remember { mutableStateOf<String?>(null) }
    // §9 FB-RAT-PHN-008: an edit initiated while a run is active forks the draft first — see
    // forkDraftForEditing/guardEdit below. Cleared whenever a fresh run starts.
    var forkedThisRun by remember { mutableStateOf(false) }
    var runForkNote by remember { mutableStateOf<String?>(null) }
    var autosaveArmed by remember { mutableStateOf(false) }

    // Undo looks at the whole draft, so it covers every way of changing one: menus, dragging, typing.
    val history = remember { EditHistory<LoopDraft>().apply { first.before?.let(::settle); settle(first.now) } }
    var canUndo by remember { mutableStateOf(history.canUndo) }
    var canRedo by remember { mutableStateOf(false) }
    fun draft() = LoopDraft(nodes.toList(), edges.toList(), objective)
    fun show(d: LoopDraft?) {
        if (d != null) { nodes.clear(); nodes.addAll(d.nodes); edges.clear(); edges.addAll(d.edges); objective = d.objective }
        canUndo = history.canUndo; canRedo = history.canRedo
    }
    /** Writes down what is on screen, so it is here next time whatever closes the app. */
    fun keepNow() {
        drafts.keep(draft().keep(loopId ?: draftToken, loopId, loopName, asSaved, System.currentTimeMillis(), base))
    }
    /** Puts another loop in the editor. The one it takes the place of keeps its changes. */
    fun place(p: Placed, keepFirst: Boolean = true) {
        if (keepFirst) keepNow()
        history.startOver(); p.before?.let(history::settle); history.settle(p.now)
        show(p.now)
        loopId = p.loopId; draftToken = p.token; loopName = p.name; asSaved = p.before; base = p.base
        cameBack = p.now.takeIf { p.before != null && p.changed }
        savedNote = null; packageNote = null; notKept = null; inLibrary = false
        if (work.owner != (p.loopId ?: p.token)) work.clear()
    }

    val scope = rememberCoroutineScope()
    val colors = LocalHyleColors.current

    // Shared by both import entry points (SAF-picked and Templates-picked, see showImportPackage
    // and templateImportBytes below) — the review/decode/scan path they run through is already
    // one ImportLoopPackageDialog; this keeps what happens AFTER approval one path too, so the
    // two entry points can't silently drift apart.
    fun applyImportedPackage(graph: BpmnGraph, importedObjective: String, provenanceExt: Map<String, String>) {
        val came = fromBpmnNodes(LoopProvenance.cleaned(graph))
        val ways = fromBpmnEdges(graph)
        // Where it came from goes on its start, and so does the finding about its signature.
        val seal = LoopProvenance.seal(toBpmnGraph("", "", came, ways), importedObjective)
        val start = came.indexOfFirst { it.kind == BpmnNodeKind.START_EVENT }
        val all = came.mapIndexed { i, n -> if (i == start) n.copy(provenanceExt = n.provenanceExt + provenanceExt + (LoopProvenance.SEAL to seal)) else n }
        // Saving gives it an id of this phone's own.
        place(Placed(null, UUID.randomUUID().toString(), graph.name.ifBlank { "Loop from a file" }, LoopDraft(all, ways, importedObjective), null))
        packageNote = "Opened from its file. Read its steps, then save it to keep it."
    }

    fun loadLoop(loop: Loop) {
        // The one in the editor stays as it is, with everything there is to undo.
        if (loop.id == loopId) {
            // Brought in anew since it was opened, and nothing here to lose: show what is saved now.
            if (printOf(loop.bpmnXml) != base && draft() == asSaved) Placed.saved(loop, density)?.let { place(it, keepFirst = false) }
            inLibrary = false; return
        }
        val model = runnable.firstOrNull()?.id
        val p = shelf.of(loop.id)?.takeIf { it.changed }?.let { Placed.kept(it, store::get, density, model) } ?: Placed.saved(loop, density)
        p?.let { place(it) }
    }

    fun openDraft(kept: KeptDraft) {
        if (kept.key == (loopId ?: draftToken)) { inLibrary = false; return }
        Placed.kept(kept, store::get, density, runnable.firstOrNull()?.id)?.let { place(it) }
    }

    /** Lets go of a loop's unsaved changes. When it is the one in the editor, the editor starts afresh. */
    fun letGo(key: String) {
        if (key == (loopId ?: draftToken)) { place(Placed.blank(density, runnable.firstOrNull()?.id), keepFirst = false); inLibrary = true }
        drafts.letGo(key)
    }

    fun pushLoops() {
        syncNote = "Sending"
        scope.launch {
            container.loopSyncRepo.push().fold(
                { n -> syncNote = if (n == 0) "Your Git host already has them all" else if (n == 1) "Sent 1 loop to your Git host" else "Sent $n loops to your Git host" },
                { syncNote = dev.fonebrew.domain.net.Trouble.of(it, "Your loops couldn't be sent. Try again.") },
            )
        }
    }

    fun pullLoops() {
        syncNote = "Getting your loops"
        scope.launch { container.loopSyncRepo.pull().fold({ syncNote = "Got $it from your Git host" }, { syncNote = dev.fonebrew.domain.net.Trouble.of(it, "Your Git host couldn't be read. Try again.") }) }
    }

    // A search hit's loop id arrives before LoopStore's SharedPreferences-backed load necessarily
    // has (both start on composition), so this waits for savedLoops to actually contain it rather
    // than looking it up once and giving up. Runs again only if initialLoopId itself changes —
    // the id is consumed (set back to null upstream) the instant it loads, so this never re-fires
    // on every unrelated savedLoops recomposition (a save elsewhere, a run completing).
    LaunchedEffect(initialLoopId, savedLoops) {
        val target = initialLoopId ?: return@LaunchedEffect
        savedLoops.firstOrNull { it.id == target }?.let { loop ->
            loadLoop(loop)
            onInitialLoopConsumed()
        }
    }
    fun nodeById(id: String) = nodes.firstOrNull { it.id == id }

    // ── §9 FB-RAT-PHN-008: fork before mutating an active run's draft ──────────────────────
    // "Editing the graph while a run is active MUST fork into a new draft revision without
    // mutating the active execution." [startRun] already snapshots its own immutable BpmnGraph
    // before the coroutine starts, so an in-place edit here can never reach back into a run
    // already under way — but leaving that as an implementation accident would not be the
    // EXPLICIT fork the spec calls for. This makes it explicit and legible: the first mutation
    // during a run detaches the on-screen draft from whatever [Loop.id] it came from (so a later
    // Save mints a fresh loop rather than silently overwriting the one that's running), and says
    // so, once, via [runForkNote].
    fun forkDraftForEditing() {
        if (forkedThisRun) return
        if (loopId != null) { loopId = null; draftToken = UUID.randomUUID().toString(); loopName = "$loopName, copy"; asSaved = null }
        forkedThisRun = true
        runForkNote = "You are changing a copy. The run goes on with the loop as it was."
    }
    fun guardEdit() {
        if (StagePresenter.shouldForkBeforeEdit(running)) forkDraftForEditing()
    }

    fun moveNode(id: String, x: Float, y: Float) {
        guardEdit()
        val i = nodes.indexOfFirst { it.id == id }
        if (i >= 0) nodes[i] = nodes[i].copy(xPx = x, yPx = y)
    }
    fun deleteNode(id: String) {
        guardEdit()
        nodes.removeAll { it.id == id }
        edges.removeAll { it.from == id || it.to == id }
    }
    fun addEdge(from: String, to: String, label: String? = null, condition: String? = null) {
        if (from == to) return
        guardEdit()
        if (edges.any { it.from == from && it.to == to }) return
        edges.add(LoopEdge(from, to, label, condition))
    }
    // The one place a source+destination pair becomes either a direct edge or a label prompt --
    // a gateway source needs a branch label (approve/refine/else) before the edge exists,
    // everything else doesn't. Both the tap flow (onTapNode) and drag-a-wire (LoopCanvas's
    // port-drag, via WireDragGesture.release) end here, so there's exactly one edge-creation
    // path for the two gestures to share, not a second one for the new gesture.
    fun connectNodes(from: String, to: String) {
        if (from == to) return
        if (nodeById(from)?.let { it.kind.name.contains("GATEWAY") } == true) pendingEdge = from to to
        else addEdge(from, to)
    }
    fun onTapNode(id: String) {
        val from = connectingFrom
        if (from != null) {
            connectingFrom = null
            connectNodes(from, id)
        } else if (nodeById(id)?.let { !isEvent(it.kind) } == true) {
            configNodeId = id
        }
    }

    fun currentGraph() = toBpmnGraph(loopId ?: "loop", loopName, nodes.toList(), edges.toList())

    // ── §3.2 Stage View editing verbs ───────────────────────────────────────────────────────
    // All route their actual edge/node rewiring through StagePresenter's pure functions (never
    // re-derived here) and, for connections, through the SAME connectNodes/addEdge path every
    // other gesture already shares.

    /** "Add stage": appends a new Task after the current narrative's last stage, connecting it
     *  in — so Stage View's "+" always grows a runnable sequence, not a disconnected node. */
    fun addStageAtEnd() {
        guardEdit()
        val narrativeBefore = StagePresenter.linearize(currentGraph())
        val lastCardId = narrativeBefore.items.lastOrNull { it is StagePresenter.StageNarrativeItem.Card }
            ?.let { (it as StagePresenter.StageNarrativeItem.Card).row.nodeId }
        val anchor = lastCardId?.let(::nodeById)
        val xPx = (anchor?.xPx ?: (nodes.maxOfOrNull { it.xPx } ?: (40f * density))) + 180f * density
        val yPx = anchor?.yPx ?: (150f * density)
        val id = "n-${UUID.randomUUID().toString().take(6)}"
        nodes.add(LoopNode(id, BpmnNodeKind.TASK, newStepName(BpmnNodeKind.TASK), xPx = xPx, yPx = yPx))
        if (lastCardId != null) connectNodes(lastCardId, id)
        configNodeId = id
    }

    /** "Insert before/after": splices a new Task adjacent to [anchorId], where the edge on that
     *  side is single and unambiguous (§3.2's own "where semantics allow" qualifier) — a blocked
     *  attempt names why via [stageActionNote] rather than silently doing nothing. */
    fun insertStage(anchorId: String, position: StagePresenter.InsertPosition) {
        guardEdit()
        val newId = "n-${UUID.randomUUID().toString().take(6)}"
        val outcome = StagePresenter.insertAdjacent(currentGraph(), anchorId, position, newId)
        val newEdges = outcome.edges
        if (newEdges == null) { stageActionNote = outcome.blockedReason; return }
        val anchor = nodeById(anchorId)
        val dx = if (position == StagePresenter.InsertPosition.AFTER) 90f * density else -90f * density
        nodes.add(LoopNode(newId, BpmnNodeKind.TASK, newStepName(BpmnNodeKind.TASK), xPx = (anchor?.xPx ?: 40f * density) + dx, yPx = (anchor?.yPx ?: 150f * density) + 50f * density))
        edges.clear(); edges.addAll(newEdges.map { LoopEdge(it.sourceId, it.targetId, it.name, it.condition) })
        stageActionNote = null
        configNodeId = newId
    }

    /** "Reorder adjacent": swaps [nodeId] with its single neighbor in [direction] (+1 later, -1
     *  earlier); blocked (branchy topology) names why instead of guessing. */
    fun reorderStage(nodeId: String, direction: Int) {
        guardEdit()
        val outcome = StagePresenter.reorderAdjacent(currentGraph(), nodeId, direction)
        val newEdges = outcome.edges
        if (newEdges == null) { stageActionNote = outcome.blockedReason; return }
        edges.clear(); edges.addAll(newEdges.map { LoopEdge(it.sourceId, it.targetId, it.name, it.condition) })
        stageActionNote = null
    }

    /** "Duplicate": a standalone copy near the original — intentionally not auto-wired in, since
     *  guessing where a copy belongs in the narrative would be exactly the kind of silent
     *  decision this surface avoids; Connect wires it in explicitly. */
    fun duplicateStage(nodeId: String) {
        guardEdit()
        val src = nodeById(nodeId) ?: return
        val newId = "n-${UUID.randomUUID().toString().take(6)}"
        nodes.add(src.copy(id = newId, label = "${src.label}, copy", xPx = src.xPx + 40f * density, yPx = src.yPx + 40f * density))
    }

    // A change is written down once the typing or dragging pauses, and again on the way out of the room.
    LaunchedEffect(nodes.toList(), edges.toList(), objective, loopId) {
        if (!autosaveArmed) { autosaveArmed = true; return@LaunchedEffect }
        delay(400)
        history.settle(draft()); canUndo = history.canUndo; canRedo = history.canRedo
        keepNow()
    }
    DisposableEffect(Unit) { onDispose { keepNow() } }
    // After an open step has handed over its words: the last to ask is the first to be told.
    WhenAppGoes(::keepNow)

    /** Starts the loop on screen. [dev.fonebrew.ui.loops.LoopRunner] does the running, so it goes on when this room closes. */
    fun startRun(a: RunAnswers) {
        if (work.running) return
        askToNotify()
        forkedThisRun = false; runForkNote = null // §9: a fresh run gets its own fork-once gate
        // Read once, now: the editor can move on to another loop while this one works.
        container.loopRunner.start(
            LoopAsk(
                owner = loopId ?: draftToken, loopId = loopId, name = loopName, objective = objective, graph = currentGraph(),
                params = a.params, budget = a.budget, noSpendLimit = container.agentChoices.state.value.noSpendLimit, confirmation = a.confirmation, commands = a.commands,
            ),
        )
    }

    // Back leaves the editor for the list, then the list for Chat. The draft stays as it is either way.
    BackHandler { if (makingFrom != null) makingFrom = null else if (inLibrary) onClose() else inLibrary = true }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val making = makingFrom
        if (making != null) {
            DocumentLoopScreen(
                runnable = runnable,
                initialDocId = making.docId,
                onBack = { makingFrom = null },
                onMade = { made ->
                    val kept = made.map(store::save).all { it }
                    makingFrom = null
                    if (made.size == 1) loadLoop(made.first()) else inLibrary = true
                    notKept = (if (made.size == 1) NOT_KEPT else NOT_ALL_KEPT).takeIf { !kept }
                },
                onAsk = onAskDocument?.let { ask -> { doc -> makingFrom = null; ask(doc) } },
                onDescribe = { makingFrom = null; describing = true },
            )
        } else if (describing) {
            DescribeMethodScreen(
                runnable = runnable,
                onBack = { describing = false; makingFrom = MakingFrom(null) },
                onMade = { val kept = store.save(it); describing = false; loadLoop(it); notKept = NOT_KEPT.takeIf { !kept } },
            )
        } else if (trying != null) {
            LoopTrialScreen(loopName, remember { currentGraph() }, objective, trying.orEmpty(), onBack = { trying = null })
        } else if (inLibrary && showTimings) {
            LoopTimingsScreen(onChange = { timing = it }, onBack = { showTimings = false })
        } else if (inLibrary && showRuns) {
            dev.fonebrew.ui.rooms.RunsScreen(onBack = { showRuns = false }, onOpenChat = onOpenChat)
        } else if (inLibrary) {
            LoopLibrary(
                loops = savedLoops.sortedByDescending { it.updatedAt },
                drafts = shelf.unsaved, onDraft = ::openDraft, onDropDraft = { letGo(it.key) },
                canDistill = runnable.isNotEmpty(),
                syncNote = notKept.takeIf { it == NOT_ALL_KEPT } ?: syncNote,
                runningId = work.owner.takeIf { work.running },
                onOpen = ::loadLoop,
                onDuplicate = { store.duplicate(it.id) },
                onDelete = { letGo(it.id); store.delete(it.id); container.loopsByThemselves.remove(it.id); container.loopCommandYes.forget(it.id) },
                onFromDocument = { makingFrom = MakingFrom(null) },
                onBlank = { place(Placed.blank(density, runnable.firstOrNull()?.id)) },
                onTemplate = { showTemplates = true },
                onImport = { showImportPackage = true },
                onPush = ::pushLoops,
                onPull = ::pullLoops,
                onPastRuns = { showRuns = true },
                question = work.question, onAnswer = work::answer,
                timings = timings.filter { it.on }.associate { it.loopId to dev.fonebrew.domain.loop.LoopSchedule.line(it) },
                onTry = { loadLoop(it); trying = emptyMap() },
                onTiming = { timing = it },
                onTimings = { showTimings = true }, commandYes = container.loopCommandYes,
            )
        } else {
            Column(Modifier.fillMaxSize()) {
                val here = draft()
                RoomHeader(
                    loopName, subtitle = if (here != asSaved) "Not saved yet" else null,
                    onBack = { inLibrary = true },
                    actions = {
                        if (canUndo || canRedo) HyleGlyphButton(HyleGlyph.UNDO, "Undo", { guardEdit(); show(history.undo(draft())) }, enabled = canUndo)
                        if (canRedo) HyleGlyphButton(HyleGlyph.REDO, "Redo", { guardEdit(); show(history.redo(draft())) })
                        HyleGlyphButton(HyleGlyph.MORE, "More for this loop", { showMore = true })
                    },
                )
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HyleWordTabs(
                        listOf("Purpose", "Steps", "Map"),
                        LoopEditorView.entries.indexOf(view),
                        { view = LoopEditorView.entries[it] },
                        Modifier.weight(1f),
                    )
                    if (running) {
                        if (RunViewAction.CANCEL in StagePresenter.legalRunActions(RunViewStateClass.Running)) {
                            HylePill("Stop", { work.stop() }, secondary = true, glyph = HyleGlyph.STOP)
                        }
                    } else {
                        HylePill(
                            "Run",
                            { showRunSheet = true },
                            enabled = !work.running && objective.isNotBlank() && runnable.isNotEmpty() && nodes.any { it.kind == BpmnNodeKind.START_EVENT },
                            glyph = HyleGlyph.PLAY,
                        )
                    }
                }
                if (work.running && !mine) ComposerNotice("${work.name.ifBlank { "Another loop" }} is running. One runs at a time.", "Stop it") { work.stop() }
                work.question?.takeIf { mine }?.let { q -> Box(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) { LoopQuestionPanel(q, work::answer) } }
                val start = nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.provenanceExt.orEmpty()
                val signed = if ("importedLoopId" in start) LoopProvenance.signed(toBpmnGraph("", "", nodes.toList(), edges.toList()), objective) else null
                val notes = listOfNotNull(
                    notKept, savedNote.takeIf { here == asSaved }, packageNote,
                    signed?.let { LoopWords.fromFile(start, it) { key -> container.loopKeys.known.value[key] ?: "key " + dev.fonebrew.domain.loop.LoopSigning.short(key) } },
                    LoopWords.madeFrom(start),
                    "Your changes are still here. Undo goes back to the saved loop.".takeIf { loopId != null && cameBack == here },
                    runForkNote, stageActionNote,
                )
                notes.forEach { SettingsNote(it, Modifier.padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite }) }

                if (runnable.isEmpty()) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            "To run loops, download a model or add a cloud provider in Settings, Models.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                } else {
                    val status: Map<String, NodeStatus> = when {
                        // Live: straight from the event fold — the node being worked on right now is ACTIVE.
                        running -> runView.nodeStatus.mapNotNull { (id, st) ->
                            when (st) {
                                NodeRunStatus.ACTIVE -> id to NodeStatus.ACTIVE
                                NodeRunStatus.DONE -> id to NodeStatus.DONE
                                else -> null
                            }
                        }.toMap()
                        graphResult != null -> ranNodeIds.associateWith { NodeStatus.DONE }
                        else -> emptyMap()
                    }
                    if (view == LoopEditorView.GRAPH) Box(Modifier.weight(1f).fillMaxWidth()) {
                        LoopCanvas(
                            nodes = nodes,
                            edges = edges,
                            modelName = { id -> runnable.firstOrNull { it.id == id }?.displayName },
                            status = status,
                            connectingFrom = connectingFrom,
                            dotColor = colors.hairline.copy(alpha = 0.35f),
                            edgeColor = colors.textMid.copy(alpha = 0.55f),
                            accentEdge = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            onMove = ::moveNode,
                            onTapNode = ::onTapNode,
                            onConnect = ::connectNodes,
                            onLongPressNode = { menuNodeId = it },
                            onAddAt = { o -> if (connectingFrom != null) connectingFrom = null else addAt = o },
                        )
                        val caption = when {
                            connectingFrom != null -> "Tap the step that follows ${nodeById(connectingFrom!!)?.label}. Tap anywhere else to stop."
                            running -> RunLiveFormat.header(runView, nowMs)
                            graphResult != null -> LoopWords.ended(graphResult.stoppedBecause)
                            else -> "Tap a step to change it. Hold to add or connect."
                        }
                        Text(caption, style = MaterialTheme.typography.bodySmall, color = colors.textMid, modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 24.dp, vertical = 8.dp))

                        // Only while there is no saved loop and nothing on the map.
                        if (dev.fonebrew.domain.loop.LoopEmptyStatePresenter.shouldShow(savedLoops.size, nodes.size)) {
                            LoopEmptyStateCard(
                                onBrowseTemplates = { showTemplates = true },
                                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                            )
                        }

                        // Both fans open where the finger was, in this box's own space, which is the map's too.
                        addAt?.let { at ->
                            AddStepMenu(at, hasStart = nodes.any { it.kind == BpmnNodeKind.START_EVENT }, onDismiss = { addAt = null }) { kind ->
                                guardEdit()
                                val id = "n-${UUID.randomUUID().toString().take(6)}"
                                // A tool starts as the one that only looks on this phone: nothing reaches out until someone picks that.
                                val ext = if (kind == BpmnNodeKind.SERVICE_TASK) ToolNodes.toExt("search_workspace", emptyMap()) else emptyMap()
                                nodes.add(LoopNode(id, kind, newStepName(kind), xPx = at.x, yPx = at.y, provenanceExt = ext))
                                if (!isEvent(kind)) configNodeId = id
                            }
                        }
                        menuNodeId?.let { id ->
                            val node = nodeById(id)
                            StepMenu(
                                node?.let { Offset(it.xPx, it.yPx) } ?: Offset.Zero, canEdit = node != null && !isEvent(node.kind), onDismiss = { menuNodeId = null },
                                onConnect = { connectingFrom = id }, onEdit = { configNodeId = id }, onDelete = { deleteNode(id) },
                            )
                        }
                    } else if (view == LoopEditorView.STAGE) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val stageNarrative = StagePresenter.linearize(currentGraph(), runnable)
                            StageView(
                                narrative = stageNarrative,
                                onTapNode = ::onTapNode,
                                onJumpToGraph = { view = LoopEditorView.GRAPH },
                                onAddStage = ::addStageAtEnd,
                                onInsertBefore = { insertStage(it, StagePresenter.InsertPosition.BEFORE) },
                                onInsertAfter = { insertStage(it, StagePresenter.InsertPosition.AFTER) },
                                onDuplicate = ::duplicateStage,
                                // §7's tap connection grammar lives on the Graph canvas — Connect
                                // from Stage View switches there with the source pre-armed.
                                onConnectFrom = { id -> connectingFrom = id; view = LoopEditorView.GRAPH },
                                onReorder = { id, dir -> reorderStage(id, dir) },
                                onRequestDelete = { stageDeleteTargetId = it },
                                placesOf = { id -> nodeById(id)?.provenanceExt?.get(DocLoopKeys.PLACES) },
                                onOpenPlaces = { id ->
                                    nodeById(id)?.let { n ->
                                        val doc = n.provenanceExt[DocLoopKeys.DOC_ID] ?: return@let
                                        scope.launch {
                                            val labels = container.documentStore.search(doc)?.document?.sections.orEmpty()
                                            readingPlaces = DocLoopKeys.sections(n.provenanceExt).sorted().map {
                                                DocPlace(doc, n.provenanceExt[DocLoopKeys.DOC_TITLE].orEmpty(), it, labels.getOrNull(it)?.label.orEmpty())
                                            }.ifEmpty { null }
                                        }
                                    }
                                },
                            )
                        }
                    } else {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val graph = currentGraph()
                            IntentView(
                                objective = objective,
                                onObjectiveChange = { objective = it },
                                onExpandObjective = { fullScreenEditTarget = "objective" },
                                inputParams = LoopParams.scan(graph, objective),
                                validation = StagePresenter.validationSummary(graph, objective),
                                envelope = StagePresenter.authorityEnvelope(graph, runnable),
                                lastRunBudget = runBudget,
                                money = { m -> dev.fonebrew.domain.format.LocaleFormat.currencyMinor(m, currency, java.util.Locale.getDefault()) },
                            )
                        }
                    }

                    // Purpose holds this. The other two only say when it is missing, since Run waits for it.
                    if (view != LoopEditorView.INTENT && objective.isBlank()) {
                        ComposerNotice("Run waits for what this should do.", "Say it") { view = LoopEditorView.INTENT }
                    }
                }

                if (liveSteps.isNotEmpty() || runError != null || graphResult != null || runView.phase != RunPhase.IDLE) {
                    RunResults(
                        view = runView, nowMs = nowMs, result = graphResult, error = runError, kept = loggedNote, budget = runBudget, steps = liveSteps, currency = currency,
                        nameOf = { id -> nodeById(id)?.label?.ifBlank { null } },
                        // The runner numbers the ways between steps in the order they are kept here.
                        wayOf = { eid -> eid.removePrefix("edge-").toIntOrNull()?.let(edges::getOrNull)?.let { LoopWords.wayName(it.label) } },
                    )
                }
            }
        }
    }

    timing?.let { LoopTimingSheet(it, onDismiss = { timing = null }) }

    // The last look before a run: what it needs, what it reaches, what it may spend.
    if (showRunSheet) {
        RunSheet(
            name = loopName, loopId = loopId, graph = remember { currentGraph() }, objective = objective,
            lastConfirmedHosts = egressMemory.lastConfirmed(loopId),
            imported = nodes.any { it.provenanceExt.containsKey("importedFrom") },
            onDismiss = { showRunSheet = false },
            onTry = { params -> showRunSheet = false; trying = params },
            onRun = { a -> showRunSheet = false; startRun(a) },
        )
    }

    // Every way out of a choice is drawn here and nowhere else, whether it was tapped or dragged.
    pendingEdge?.let { (from, to) ->
        fun title(id: String) = nodeById(id)?.label?.ifBlank { null } ?: "a step"
        WaySheet(
            fromId = from, toId = to, to = title(to),
            others = edges.filter { it.from == from }.map { WayOut(title(it.to), GatewayConditionPresenter.CandidateEdge("${it.from}->${it.to}", it.label, it.condition)) },
            onDismiss = { pendingEdge = null },
            onAdd = { label, condition -> addEdge(from, to, label, condition); pendingEdge = null },
        )
    }

    // What a step is, does and is told. What was typed is kept when the sheet closes, if it changed anything.
    fun changeNode(id: String, change: (LoopNode) -> LoopNode) {
        val i = nodes.indexOfFirst { it.id == id }
        if (i < 0) return
        val now = change(nodes[i])
        if (now != nodes[i]) { guardEdit(); nodes[i] = now }
    }
    configNodeId?.let { id ->
        val node = nodeById(id) ?: return@let
        if (node.isTool) {
            ToolStepSheet(
                node,
                onChange = { name, tool ->
                    changeNode(id) { n -> n.copy(label = name.ifBlank { n.label }, provenanceExt = n.provenanceExt.filterKeys { it != ToolNodes.EXT_TOOL && !it.startsWith(ToolNodes.ARG_PREFIX) } + tool) }
                },
                onDismiss = { configNodeId = null }, onConnect = { configNodeId = null; connectingFrom = id }, onDelete = { configNodeId = null; deleteNode(id) },
            )
        } else {
            StepSheet(
                node, runnable, connections = LoopWords.connections(id, edges) { nodeById(it)?.label?.ifBlank { null } ?: "a step" },
                onChange = { name, told, model, notes ->
                    changeNode(id) { n -> n.copy(label = name.ifBlank { n.label }, systemPrompt = told, modelId = model, provenanceExt = n.provenanceExt.filterKeys { it !in STEP_NOTE_KEYS } + notes) }
                },
                onDismiss = { configNodeId = null }, onWriteLarge = { configNodeId = null; fullScreenEditTarget = id },
                onConnect = { configNodeId = null; connectingFrom = id }, onDelete = { configNodeId = null; deleteNode(id) },
            )
        }
    }

    stageDeleteTargetId?.let { id ->
        val impact = StagePresenter.deleteImpact(currentGraph(), id)
        LoopConfirmSheet(
            "Delete ${impact.nodeTitle}?", "Delete", onYes = { deleteNode(id); stageDeleteTargetId = null }, onBack = { stageDeleteTargetId = null },
            notes = LoopWords.deleting(impact.removedEdgeDescriptions.size, impact.orphanedNodeTitles),
        )
    }

    // A long text on a page of its own. A step's sheet opens again after it, with what was written.
    fullScreenEditTarget?.let { target ->
        val node = nodeById(target)
        when {
            target == "objective" -> FullScreenTextEditDialog("What it is for", objective, { objective = it }, onDone = { fullScreenEditTarget = null })
            node != null -> FullScreenTextEditDialog(
                "What ${node.label} should do", node.systemPrompt, { told -> changeNode(target) { it.copy(systemPrompt = told) } }, onDone = { fullScreenEditTarget = null; configNodeId = target },
            )
            else -> fullScreenEditTarget = null
        }
    }

    if (showSave) {
        SaveLoopSheet(
            initialName = loopName,
            onDismiss = { showSave = false },
            onSave = { called ->
                // It was changed somewhere else since it was opened, so this is saved beside it and not over it.
                val apart = loopId?.let(store::get)?.let { base != null && printOf(it.bpmnXml) != base } == true
                val was = loopId
                val id = was?.takeIf { !apart } ?: UUID.randomUUID().toString()
                val name = if (apart && store.get(was.orEmpty())?.name == called) "$called, my changes" else called
                val withObjective = nodes.map { if (it.kind == BpmnNodeKind.START_EVENT) it.copy(provenanceExt = it.provenanceExt + (EXT_OBJECTIVE to objective)) else it }
                val xml = BpmnArchive.write(toBpmnGraph(id, name, withObjective, edges.toList()))
                val now = System.currentTimeMillis()
                val existing = store.get(id)
                val kept = store.save(
                    Loop(
                        id = id, name = name, bpmnXml = xml,
                        state = existing?.state ?: LoopState.UNUSED,
                        createdAt = existing?.createdAt ?: now, updatedAt = now, lastRunAt = existing?.lastRunAt,
                    ),
                )
                // The draft stays when the loop couldn't be kept.
                notKept = NOT_KEPT.takeIf { !kept }
                if (!kept) { showSave = false; return@SaveLoopSheet }
                drafts.letGo(loopId ?: draftToken)
                if (work.owner == draftToken) work.owner = id // the run follows its draft into the name it was saved under
                loopId = id; loopName = name; asSaved = draft(); base = printOf(xml); showSave = false
                savedNote = if (apart) "Saved as \"$name\", because the other one was changed on another phone meanwhile" else "Saved"
                keepNow()
            },
        )
    }

    if (showMore) {
        val close = { showMore = false }
        ChatSheet(close) {
            SheetRow("Save", HyleGlyph.CHECK, if (objective.isBlank()) "Say what it should do first" else null, enabled = objective.isNotBlank(), onClick = { close(); showSave = true })
            // Changing it while it runs makes a copy anyway; this does it before anything is changed.
            if (running && !forkedThisRun) SheetRow("Edit a copy while it runs", HyleGlyph.EDIT, onClick = { close(); forkDraftForEditing() })
            asSaved?.takeIf { loopId != null && it != draft() }?.let { was ->
                SheetRow("Go back to how it was saved", HyleGlyph.UNDO, "Undo brings your changes back", onClick = { close(); guardEdit(); history.settle(draft()); show(was) })
            }
            SheetRow("Share as a file", HyleGlyph.UP, if (nodes.isEmpty()) "It has no steps yet" else null, enabled = nodes.isNotEmpty(), onClick = { close(); showExportPackage = true })
        }
    }

    readingPlaces?.let { PlacesSheet(container.documentStore, it) { readingPlaces = null } }

    if (showExportPackage) {
        val exportGraph = toBpmnGraph(loopId ?: "loop", loopName, nodes.toList(), edges.toList())
        val suggestedId = loopName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "loop" }
        ExportLoopPackageDialog(
            graph = exportGraph, objective = objective, suggestedLoopId = suggestedId,
            onDismiss = { showExportPackage = false },
            onExported = { fileName -> packageNote = "Saved as $fileName"; showExportPackage = false },
        )
    }

    if (showImportPackage) {
        ImportLoopPackageDialog(
            localModels = runnable,
            onDismiss = { showImportPackage = false },
            onImported = { graph, importedObjective, provenanceExt ->
                applyImportedPackage(graph, importedObjective, provenanceExt)
                showImportPackage = false
            },
        )
    }

    // A template goes through the same look as a file from anywhere else.
    if (showTemplates) {
        LoopTemplatesDialog(
            templates = dev.fonebrew.domain.loop.LoopTemplateCatalog.ALL,
            onDismiss = { showTemplates = false },
            onPick = { template ->
                showTemplates = false
                runCatching { dev.fonebrew.data.LoopTemplateAssets(context).read(template.assetName) }.fold(
                    onSuccess = { bytes -> templateImportBytes = bytes },
                    // Templates are chosen from the list, so the list is where this is said.
                    onFailure = { syncNote = "${template.displayName} couldn't be opened" },
                )
            },
        )
    }
    templateImportBytes?.let { bytes ->
        ImportLoopPackageDialog(
            localModels = runnable,
            initialBytes = bytes,
            sourceDescription = "bundled template",
            onDismiss = { templateImportBytes = null },
            onImported = { graph, importedObjective, provenanceExt ->
                applyImportedPackage(graph, importedObjective, provenanceExt)
                templateImportBytes = null
            },
        )
    }
}

private const val NOT_KEPT = "This phone couldn't keep it, so it isn't saved yet. Make some room and save it again"
private const val NOT_ALL_KEPT = "This phone couldn't keep all of them. Make some room and make them from the document again."
