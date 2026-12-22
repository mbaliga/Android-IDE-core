package dev.fonebrew.ui.loops

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.asystemofcells.hyle.component.HyleContextMenu
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.loop.GraphRunLedger
import dev.fonebrew.domain.loop.GraphRunLog
import dev.fonebrew.domain.loop.GraphRunner
import dev.fonebrew.domain.loop.NodeRunStatus
import dev.fonebrew.domain.loop.RunPhase
import dev.fonebrew.domain.loop.RunProgress
import dev.fonebrew.domain.loop.RunView
import dev.fonebrew.domain.loop.RunViewReducer
import dev.fonebrew.domain.loop.EditHistory
import dev.fonebrew.domain.loop.GraphStep
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopParams
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.domain.loop.RecordingGatewayPolicy
import dev.fonebrew.domain.loop.StepTokens
import dev.fonebrew.domain.loop.authoring.ConnectionDraftState
import dev.fonebrew.domain.loop.authoring.DraftLifecycleMachine
import dev.fonebrew.domain.loop.authoring.DraftLifecycleState
import dev.fonebrew.domain.loop.authoring.DraftEditJournal
import dev.fonebrew.domain.loop.authoring.contentIdempotencyKey
import dev.fonebrew.domain.loop.authoring.shouldShowRecoveryBanner
import dev.fonebrew.domain.loop.authoring.GatewayConditionPresenter
import dev.fonebrew.domain.loop.authoring.RunViewAction
import dev.fonebrew.domain.loop.authoring.RunViewStateClass
import dev.fonebrew.domain.loop.authoring.TouchConnectionGrammar
import dev.fonebrew.domain.loop.authoring.WireDragGesture
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.thread.DelegationKind
import dev.fonebrew.contracts.loops.SideEffectClass
import dev.fonebrew.domain.docs.DocLoopKeys
import dev.fonebrew.domain.docs.DocPlace
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.docs.GroundedGenerator
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.inference.EngineGenerator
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
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.cells.HyleDropdownField
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.loop.BudgetEnforcementPresenter
import dev.fonebrew.domain.loop.BudgetInput
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.RunConfirmation
import dev.fonebrew.domain.loop.RunConfirmationPresenter
import dev.fonebrew.domain.loop.RunPlan
import dev.fonebrew.domain.loop.RunSummaryPresenter
import dev.fonebrew.domain.loop.StepCostResolver
import dev.fonebrew.domain.loop.StepPricing
import dev.fonebrew.domain.loop.ToolNodes
import dev.fonebrew.domain.loop.ToolSideEffect
import dev.fonebrew.domain.loop.WorkspaceHit
import dev.fonebrew.data.loop.LoopEgressMemory
import dev.fonebrew.data.loop.OkHttpLoopTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DEFAULT_PROPOSER_PROMPT =
    "You are the proposer. Produce the best possible attempt at the objective."
private const val DEFAULT_CRITIC_PROMPT =
    "You are the critic. Find concrete flaws against the objective; begin your reply with APPROVE only if it fully meets it."

/** Icon+label for a run's stop reason (CORE_PHASES.md P3 "summary row") — never red (§1.4). */
private fun stopLabel(reason: String): Pair<String, String> = when {
    RunSummaryPresenter.stopLabel(reason) != null -> RunSummaryPresenter.stopLabel(reason)!!
    reason == "reached end" -> "✓" to "Reached end"
    reason == "cancelled" -> "⏹" to "Stopped"
    reason.startsWith("hit step cap") -> "⏹" to "Step cap"
    reason == "budget:tokens" -> "⏸" to "Token budget reached"
    reason == "budget:steps" -> "⏸" to "Step budget reached"
    reason == "budget:wall" -> "⏸" to "Time budget reached"
    reason.startsWith("missing params:") -> "⚠" to reason.removePrefix("missing params:").trim().let { "Missing: $it" }
    else -> "⚠" to reason
}

/** Role/model, tokens (with an "est." marker when not provider-authoritative), and duration —
 *  the live step list's per-row metadata (CORE_PHASES.md P3 "Live run view"). */
private fun stepMeta(step: GraphStep): String = RunSummaryPresenter.toolStepLine(step) ?: buildString {
    append(step.model ?: step.role)
    val tokens = step.tokensIn?.let { tin -> step.tokensOut?.let { tout -> tin + tout } }
    if (tokens != null) {
        append(" · ").append(tokens).append(if (step.estimated) " tok (est.)" else " tok")
    }
    append(" · ").append(step.durationMs).append("ms")
}

/** An editor node: a BPMN kind + free position + (for tasks) its own instructions and model. */
private data class LoopNode(
    val id: String,
    val kind: BpmnNodeKind,
    val label: String,
    val role: String = "",
    val xPx: Float,
    val yPx: Float,
    val systemPrompt: String = "",
    val modelId: String? = null,
    /** Everything in a loaded node's BPMN `ext` this editor doesn't have a named field for —
     *  chiefly a distilled loop's start-event provenance (source/pattern/distilledBy/
     *  distilledOn/summary, see [dev.fonebrew.domain.loop.Distiller]). Carried through untouched
     *  so editing and re-saving a distilled loop doesn't silently drop where it came from. */
    val provenanceExt: Map<String, String> = emptyMap(),
)

/** A connector; [label] drives gateway branching ("approve" / "refine" / "else" by name — see
 *  [dev.fonebrew.domain.loop.ConditionGatewayPolicy]). [condition] is the gateway condition
 *  editor's free-form condition text (`GatewayConditionPresenter`/`TouchConnectionGrammar`);
 *  it round-trips honestly as a BPMN `conditionExpression` but only actually drives branching
 *  when it's literally "approved"/"!approved" — [ConditionGatewayPolicy] has no expression
 *  evaluator, so anything else is authored for legibility, not evaluated. */
private val LoopNode.isTool: Boolean get() = kind == BpmnNodeKind.SERVICE_TASK && !provenanceExt[ToolNodes.EXT_TOOL].isNullOrBlank()

private data class LoopEdge(val from: String, val to: String, val label: String? = null, val condition: String? = null) {
    val accent: Boolean get() = label != null && !label.equals("else", ignoreCase = true)
}

private enum class NodeStatus { IDLE, ACTIVE, DONE }

private fun loopStateLabel(s: LoopState) = when (s) {
    LoopState.RUNNING -> "Running"
    LoopState.RETIRED -> "Retired"
    LoopState.UNUSED -> "Draft"
}

private fun isEvent(kind: BpmnNodeKind) =
    kind == BpmnNodeKind.START_EVENT || kind == BpmnNodeKind.END_EVENT

/** `LOOP_PHONE_AUTHORING_SPEC.md` §3, `FB-RAT-PHN-001` — Intent/Stage/Graph as the top-level
 *  segmented views; Node Sheet and Run stay contextual sheet/dialog surfaces, not a fourth/fifth
 *  tab (unchanged from today — [configNodeId]/[showRunSheet] already work that way). Stage is
 *  the default per §3.2 ("the primary phone editing view"). */
private enum class LoopEditorView { INTENT, STAGE, GRAPH }

/** Everything about a loop that editing can change. */
private data class LoopDraft(val nodes: List<LoopNode>, val edges: List<LoopEdge>, val objective: String)

/** Reserved [dev.fonebrew.data.LoopStore] id for the §13 autosave slot — deliberately distinct
 *  from any real (user-named) [Loop.id] so it never collides with, and is always filtered out of,
 *  the Loops list ([LoadLoopDialog]). Two reserved ext keys smuggle the objective text and the
 *  original (real) loop id through the same BPMN `ext` carrier provenance already uses, onto the
 *  start event only, and are stripped back out the moment a draft is restored — see
 *  [dev.fonebrew.ui.loops] `writeAutosave`/`restoreFromAutosave` in [LoopRoom]. */
private const val AUTOSAVE_LOOP_ID = "__draft_autosave__"
/** Where a saved loop keeps what it is for: the start event, beside its provenance. */
private const val EXT_OBJECTIVE = "objective"

private const val EXT_AUTOSAVE_OBJECTIVE = "__autosaveObjective"
private const val EXT_AUTOSAVE_ORIGINAL_LOOP_ID = "__autosaveOriginalLoopId"
private val AUTOSAVE_RESERVED_EXT_KEYS = setOf(EXT_AUTOSAVE_OBJECTIVE, EXT_AUTOSAVE_ORIGINAL_LOOP_ID)

/** §3.4 Node Sheet depth — fields the underlying node model can carry honestly (as free-form
 *  `ext`, exactly like distillation/import provenance already does) but that this editor has no
 *  NAMED [LoopNode] field for. Round-trips through both [BpmnArchive] (arbitrary attributes on
 *  the `<aarso:meta>` extension element) and [dev.fonebrew.domain.loop.LoopPackageCodec] (copies
 *  the whole `ext` map). Everything the spec asks for beyond these three — typed ports, a JSON
 *  Schema editor, verification/compensation — has no honest carrier in this node model yet; that
 *  gap is recorded, not faked (see [NodeConfigDialog]'s KDoc). */
private val NODE_SHEET_EXT_KEYS = setOf("sideEffectClass", "timeoutSeconds", "maxRetries")

/** The document maker, open on [docId] or on the choice of one. */
private data class MakingFrom(val docId: String?)

/** Saved positions carry no screen size, so a loop drawn elsewhere can land with its steps on top of
 *  each other. Spreads them until none overlap and leaves a loop that already fits alone. */
private fun spaced(nodes: List<LoopNode>, density: Float): List<LoopNode> {
    val factor = LoopSpacing.factor(nodes.map { it.xPx to it.yPx }, 172f * density, 88f * density)
    return if (factor == 1f) nodes else nodes.map { it.copy(xPx = it.xPx * factor, yPx = it.yPx * factor) }
}

/** Editor graph → BPMN (positions + per-node prompt/model travel in extension elements). */
private val NAMED_EXT_KEYS = setOf("systemPrompt", "model", "role")

private fun toBpmnGraph(id: String, name: String, nodes: List<LoopNode>, edges: List<LoopEdge>): BpmnGraph =
    BpmnGraph(
        id = id, name = name,
        nodes = nodes.map { n ->
            BpmnNode(
                id = n.id, kind = n.kind, name = n.label,
                bounds = Bounds(n.xPx.toDouble(), n.yPx.toDouble()),
                // Named fields first, then whatever carried through unrecognised (a distilled
                // loop's provenance) — named fields win if a key somehow collides.
                ext = n.provenanceExt + buildMap {
                    if (n.systemPrompt.isNotBlank()) put("systemPrompt", n.systemPrompt)
                    n.modelId?.let { put("model", it) }
                    if (n.role.isNotBlank()) put("role", n.role)
                },
            )
        },
        edges = edges.mapIndexed { i, e -> BpmnEdge(id = "edge-$i", sourceId = e.from, targetId = e.to, name = e.label, condition = e.condition) },
    )

private fun fromBpmnNodes(g: BpmnGraph): List<LoopNode> = g.nodes.map { b ->
    LoopNode(
        id = b.id, kind = b.kind, label = b.name, role = b.ext["role"].orEmpty(),
        xPx = b.bounds.x.toFloat(), yPx = b.bounds.y.toFloat(),
        systemPrompt = b.ext["systemPrompt"].orEmpty(), modelId = b.ext["model"],
        provenanceExt = b.ext.filterKeys { it !in NAMED_EXT_KEYS },
    )
}

private fun fromBpmnEdges(g: BpmnGraph): List<LoopEdge> =
    g.edges.map { LoopEdge(it.sourceId, it.targetId, it.name, it.condition) }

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
    // Excludes the UI-private autosave slot (AUTOSAVE_LOOP_ID) — see LoopEmptyStatePresenter's
    // KDoc for why that reservation must never count as "the user has saved a loop."
    val visibleLoopCount = savedLoops.count { it.id != AUTOSAVE_LOOP_ID }

    val nodes = remember {
        mutableStateListOf(
            LoopNode("start", BpmnNodeKind.START_EVENT, "Start", xPx = 40f * density, yPx = 150f * density),
            LoopNode("proposer", BpmnNodeKind.TASK, "Proposer", "proposer", 150f * density, 70f * density, DEFAULT_PROPOSER_PROMPT, runnable.firstOrNull()?.id),
            LoopNode("critic", BpmnNodeKind.TASK, "Critic", "critic", 360f * density, 150f * density, DEFAULT_CRITIC_PROMPT, runnable.getOrNull(1)?.id ?: runnable.firstOrNull()?.id),
            LoopNode("gate", BpmnNodeKind.EXCLUSIVE_GATEWAY, "Approved?", xPx = 560f * density, yPx = 150f * density),
            LoopNode("end", BpmnNodeKind.END_EVENT, "End", xPx = 700f * density, yPx = 250f * density),
        )
    }
    val edges = remember {
        mutableStateListOf(
            LoopEdge("start", "proposer"),
            LoopEdge("proposer", "critic"),
            LoopEdge("critic", "gate"),
            LoopEdge("gate", "end", "approve"),
            LoopEdge("gate", "proposer", "refine"),
        )
    }

    var objective by remember { mutableStateOf("") }
    var loopId by remember { mutableStateOf<String?>(null) }
    var loopName by remember { mutableStateOf("Untitled loop") }
    // Loops opens on the list of loops; a loop someone asked for opens straight into the editor.
    var inLibrary by rememberSaveable { mutableStateOf(initialLoopId == null) }

    // The run belongs to the app, not to this room: it goes on when the room closes. What follows reads
    // it only while the loop on screen is the one that ran.
    val work = container.loopRun
    var draftToken by remember { mutableStateOf(UUID.randomUUID().toString()) }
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
    // P3: run sheet (params + budget) + live streaming step list + a cancellable run job.
    var showRunSheet by remember { mutableStateOf(false) }
    // Live run view: a pure fold over the GraphRunner event stream (RunViewReducer). `nowMs` only
    // exists so elapsed times tick while a run is in flight.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        while (running) { nowMs = System.currentTimeMillis(); delay(200) }
        nowMs = System.currentTimeMillis()
    }

    val egressMemory = remember { LoopEgressMemory(context) }
    val currency = remember { dev.fonebrew.domain.cost.CurrencyPref.DEFAULT }
    var configNodeId by remember { mutableStateOf<String?>(null) }
    var menuNodeId by remember { mutableStateOf<String?>(null) }
    var addAt by remember { mutableStateOf<Offset?>(null) }
    var connectingFrom by remember { mutableStateOf<String?>(null) }
    var pendingEdge by remember { mutableStateOf<Pair<String, String>?>(null) } // gateway edge awaiting a label
    var showSave by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showRuns by rememberSaveable { mutableStateOf(false) }
    var showDistill by remember { mutableStateOf(false) }
    // The document maker: open, and on which document if one was already chosen.
    var makingFrom by remember { mutableStateOf(if (initialDocId != null) MakingFrom(initialDocId) else null) }
    LaunchedEffect(initialDocId) { if (initialDocId != null) { makingFrom = MakingFrom(initialDocId); onInitialDocConsumed() } }
    var readingPlaces by remember { mutableStateOf<List<DocPlace>?>(null) }
    var syncNote by remember { mutableStateOf<String?>(null) }
    var showExportPackage by remember { mutableStateOf(false) }
    var showImportPackage by remember { mutableStateOf(false) }
    var packageNote by remember { mutableStateOf<String?>(null) }
    // asoc-reachability audit (2026-09-15) item 5: LoopTemplateAssets had a loader with no
    // caller — showTemplates browses LoopTemplateCatalog; picking one loads its bytes into
    // templateImportBytes, which opens the SAME ImportLoopPackageDialog a SAF-picked file uses
    // (see applyImportedPackage below). templatesError surfaces an unreadable bundled asset
    // honestly instead of failing silently.
    var showTemplates by remember { mutableStateOf(false) }
    var templateImportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var templatesError by remember { mutableStateOf<String?>(null) }

    // §3 five-view IA: Intent | Stage | Graph, Stage default (§3.2).
    var view by remember { mutableStateOf(LoopEditorView.STAGE) }
    // §3.2 stage-editing verbs: a blocked reorder/insert names why, rather than failing silently.
    var stageActionNote by remember { mutableStateOf<String?>(null) }
    var stageDeleteTargetId by remember { mutableStateOf<String?>(null) }
    // §3.4 full-screen editing for a >200-char field: "objective" or a node id (its system prompt).
    var fullScreenEditTarget by remember { mutableStateOf<String?>(null) }
    // §9 FB-RAT-PHN-008: an edit initiated while a run is active forks the draft first — see
    // forkDraftForEditing/guardEdit below. Cleared whenever a fresh run starts.
    var forkedThisRun by remember { mutableStateOf(false) }
    var runForkNote by remember { mutableStateOf<String?>(null) }
    // §13 persistence/interruption/recovery. The REAL, process-death-surviving mechanism is the
    // simpler pair below it — writeAutosave/restoreFromAutosave over the real LoopStore
    // (AUTOSAVE_LOOP_ID) — and a prior autosave is offered back explicitly on reopen, never
    // silently restored, never silently discarded (this lane's own refinement of §13's literal
    // "MUST be restored" for a surface where an unannounced silent restore would be exactly the
    // kind of invisible influence this app's legibility thesis exists to avoid). DraftLifecycleMachine
    // + DraftEditJournal are mounted alongside it, load-bearing in the two ways that are actually
    // safe for a per-keystroke UI: (1) [contentIdempotencyKey] makes the journal's dedup a real,
    // content-derived no-op (not a fresh random key defeating FB-RAT-COM-006 every debounce), and
    // (2) [shouldShowRecoveryBanner] gates the recovery banner on the machine's own DirtyJournaled
    // state, not the `pendingRecovery != null` check alone. What this mount deliberately does NOT
    // do: gate the debounced autosave write itself on the machine's Edit/AcceptEdit verdict —
    // Edit is illegal from DirtyJournaled (DraftPersistenceLifecycleTest pins this), and a rapid
    // typing burst revisits DirtyJournaled on every keystroke before the previous debounce's
    // AcceptEdit ever lands, so gating the write on "Edit was Advanced" would silently drop every
    // autosave in a burst but the last uncancelled one — a real regression, not a refinement.
    var draftLifecycle by remember { mutableStateOf<DraftLifecycleState>(DraftLifecycleState.DraftClean) }
    val draftJournal = remember { DraftEditJournal() }
    var pendingRecovery by remember { mutableStateOf<Loop?>(null) }
    var autosaveArmed by remember { mutableStateOf(false) }

    // Undo looks at the whole draft, so it covers every way of changing one: menus, dragging, typing.
    val history = remember { EditHistory<LoopDraft>() }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    fun draft() = LoopDraft(nodes.toList(), edges.toList(), objective)
    fun newHistory() { history.startOver(); canUndo = false; canRedo = false }
    fun show(d: LoopDraft?) {
        if (d != null) { nodes.clear(); nodes.addAll(d.nodes); edges.clear(); edges.addAll(d.edges); objective = d.objective }
        canUndo = history.canUndo; canRedo = history.canRedo
    }

    val scope = rememberCoroutineScope()
    val colors = LocalHyleColors.current

    // Shared by both import entry points (SAF-picked and Templates-picked, see showImportPackage
    // and templateImportBytes below) — the review/decode/scan path they run through is already
    // one ImportLoopPackageDialog; this keeps what happens AFTER approval one path too, so the
    // two entry points can't silently drift apart.
    fun applyImportedPackage(graph: BpmnGraph, importedObjective: String, provenanceExt: Map<String, String>) {
        newHistory()
        nodes.clear(); nodes.addAll(fromBpmnNodes(graph))
        edges.clear(); edges.addAll(fromBpmnEdges(graph))
        // Merge import provenance into the start event, same carrier distillation uses.
        val startIdx = nodes.indexOfFirst { it.kind == BpmnNodeKind.START_EVENT }
        if (startIdx >= 0) nodes[startIdx] = nodes[startIdx].copy(provenanceExt = nodes[startIdx].provenanceExt + provenanceExt)
        objective = importedObjective
        loopId = null // a fresh local draft — Save mints this device's own id, per LOOP_IMPORT_ACTIVATION_CONTRACT.md §8 (installed vs. locally edited are distinct)
        loopName = graph.name.ifBlank { "Imported loop" }
        inLibrary = false
        packageNote = "Imported “${provenanceExt["importedLoopId"]}” — review and Save to keep it."
    }

    fun loadLoop(loop: Loop) {
        loop.bpmnXml?.let { xml ->
            runCatching { BpmnArchive.read(xml) }.getOrNull()?.let { g ->
                newHistory()
                nodes.clear(); nodes.addAll(spaced(fromBpmnNodes(g), density))
                edges.clear(); edges.addAll(fromBpmnEdges(g))
                objective = g.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext?.get(EXT_OBJECTIVE).orEmpty()
                loopId = loop.id; loopName = loop.name; savedNote = null
                if (work.owner != loop.id) work.clear()
                inLibrary = false
            }
        }
    }
    /** A new loop: what goes in, one step, what comes out. */
    fun startBlank() {
        newHistory()
        nodes.clear(); edges.clear()
        nodes.add(LoopNode("start", BpmnNodeKind.START_EVENT, "Start", xPx = 40f * density, yPx = 150f * density))
        nodes.add(LoopNode("step-1", BpmnNodeKind.TASK, "First step", "worker", 170f * density, 120f * density, "", runnable.firstOrNull()?.id))
        nodes.add(LoopNode("end", BpmnNodeKind.END_EVENT, "End", xPx = 420f * density, yPx = 150f * density))
        edges.add(LoopEdge("start", "step-1")); edges.add(LoopEdge("step-1", "end"))
        objective = ""; loopId = null; loopName = "New loop"; savedNote = null; packageNote = null
        draftToken = UUID.randomUUID().toString(); work.clear()
        inLibrary = false
    }

    fun pushLoops() {
        syncNote = "Sending"
        scope.launch {
            container.operationWorker.enqueue("loop.push", "")
            container.operationWorker.drainOnce()
            val q = container.operationQueueStore.queue.value
            syncNote = when {
                q.hasFailures -> "Couldn't send. ${q.pending().lastOrNull()?.lastError.orEmpty()}".trim()
                q.pending().isNotEmpty() -> "Waiting to send when you're online"
                else -> "Sent to your Git host"
            }
        }
    }

    fun pullLoops() {
        syncNote = "Getting your loops"
        scope.launch { container.loopSyncRepo.pull().fold({ syncNote = "Got $it from your Git host" }, { syncNote = it.message }) }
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
    // §13: on (re)entering this room, offer any left-over autosave back explicitly — once, so
    // dismissing it (Restore or Discard) doesn't re-prompt on every later recomposition. A
    // leftover autosave IS, definitionally, journaled content the machine never saw an AcceptEdit
    // for — so this also seeds draftLifecycle at DirtyJournaled, the real state
    // [shouldShowRecoveryBanner] checks (see [pendingRecovery]'s declaration above for why the
    // decision isn't left to this nullable check alone).
    LaunchedEffect(Unit) {
        store.get(AUTOSAVE_LOOP_ID)?.let {
            pendingRecovery = it
            draftLifecycle = DraftLifecycleState.DirtyJournaled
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
        if (loopId != null) { loopId = null; loopName = "$loopName, copy" }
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
        nodes.add(LoopNode(id, BpmnNodeKind.TASK, "Task", xPx = xPx, yPx = yPx))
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
        nodes.add(LoopNode(newId, BpmnNodeKind.TASK, "Task", xPx = (anchor?.xPx ?: 40f * density) + dx, yPx = (anchor?.yPx ?: 150f * density) + 50f * density))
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
        nodes.add(src.copy(id = newId, label = "${src.label} copy", xPx = src.xPx + 40f * density, yPx = src.yPx + 40f * density))
    }

    // ── §13 persistence, interruption, and recovery ─────────────────────────────────────────

    /** Debounced autosave target: the live draft, serialised exactly like a real Save, plus two
     *  reserved-key ext fields on the start event carrying [objective] and the real [loopId] (if
     *  any) through the one BPMN `ext` carrier this editor already has — see [AUTOSAVE_LOOP_ID].
     *  An empty draft clears any stale autosave rather than persisting a blank one. */
    fun writeAutosave() {
        if (nodes.isEmpty()) { store.delete(AUTOSAVE_LOOP_ID); return }
        val graph = currentGraph()
        val startIdx = graph.nodes.indexOfFirst { it.kind == BpmnNodeKind.START_EVENT }
        val stamped = if (startIdx >= 0) {
            val s = graph.nodes[startIdx]
            val extra = buildMap {
                put(EXT_AUTOSAVE_OBJECTIVE, objective)
                loopId?.let { put(EXT_AUTOSAVE_ORIGINAL_LOOP_ID, it) }
            }
            graph.nodes.toMutableList().also { it[startIdx] = s.copy(ext = s.ext + extra) }
        } else graph.nodes
        val now = System.currentTimeMillis()
        store.save(
            Loop(
                id = AUTOSAVE_LOOP_ID, name = loopName, bpmnXml = BpmnArchive.write(graph.copy(nodes = stamped)),
                state = LoopState.UNUSED, createdAt = now, updatedAt = now,
            ),
        )
    }

    /** Explicit recovery only — never a silent restore, never a silent discard (this lane's own
     *  refinement of §13's literal wording; see the state-var block above for why). Resolves
     *  draftLifecycle back to DraftClean alongside clearing [pendingRecovery] — the recovery
     *  decision is now made, so [shouldShowRecoveryBanner] correctly stops showing the banner. */
    fun restoreFromAutosave(autosave: Loop) {
        val xml = autosave.bpmnXml ?: return
        val g = runCatching { BpmnArchive.read(xml) }.getOrNull() ?: return
        val startExt = g.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext.orEmpty()
        newHistory()
        nodes.clear(); nodes.addAll(fromBpmnNodes(g).map { it.copy(provenanceExt = it.provenanceExt - AUTOSAVE_RESERVED_EXT_KEYS) })
        edges.clear(); edges.addAll(fromBpmnEdges(g))
        objective = startExt[EXT_AUTOSAVE_OBJECTIVE] ?: objective
        loopId = startExt[EXT_AUTOSAVE_ORIGINAL_LOOP_ID]
        loopName = autosave.name.ifBlank { loopName }
        savedNote = "Your unsaved draft is back."
        inLibrary = false
        pendingRecovery = null
        draftLifecycle = (DraftLifecycleMachine.apply(draftLifecycle, DraftLifecycleMachine.Event.AcceptEdit) as? DraftLifecycleMachine.Result.Advanced)?.state ?: DraftLifecycleState.DraftClean
    }

    // §13's `DRAFT_CLEAN --Edit--> DIRTY_JOURNALED --AcceptEdit--> DRAFT_CLEAN` table, walked on
    // every debounced autosave cycle: every edit is journaled immediately (never deferred to an
    // eventual commit) under a key derived from the actual content ([contentIdempotencyKey]), so
    // a debounce firing over an objective that hasn't actually changed (only nodes/edges moved)
    // is a real FB-RAT-COM-006 dedup no-op, not a fresh entry from a random key — then, debounced
    // so this isn't a write per keystroke, actually written to the real, process-death-surviving
    // [LoopStore] autosave slot, which is treated as the "accept" event. Skips entirely while an
    // unresolved recovery prompt is showing, and skips the very first firing (the just-opened/
    // just-loaded pristine draft is not itself an "edit"). draftLifecycle's transitions here are
    // applied unconditionally (never gated on the machine's verdict) — see the state-var block
    // above for exactly why gating the write on it would be a regression, not a refinement.
    LaunchedEffect(nodes.toList(), edges.toList(), objective) {
        if (!autosaveArmed) { autosaveArmed = true; history.settle(draft()); return@LaunchedEffect }
        if (pendingRecovery != null) return@LaunchedEffect
        draftLifecycle = (DraftLifecycleMachine.apply(draftLifecycle, DraftLifecycleMachine.Event.Edit) as? DraftLifecycleMachine.Result.Advanced)?.state ?: draftLifecycle
        draftJournal.append(idempotencyKey = contentIdempotencyKey("objective", objective), fieldPath = "objective", newValueJson = objective)
        // The first look at a loop is where undo can go back to, so it is taken before anything changes.
        if (!history.canUndo) { history.settle(draft()); canUndo = history.canUndo }
        delay(400)
        history.settle(draft()); canUndo = history.canUndo; canRedo = history.canRedo
        writeAutosave()
        draftLifecycle = (DraftLifecycleMachine.apply(draftLifecycle, DraftLifecycleMachine.Event.AcceptEdit) as? DraftLifecycleMachine.Result.Advanced)?.state ?: draftLifecycle
    }

    /** Starts the run (CORE_PHASES.md P3): streams each [GraphStep] into [liveSteps] via
     *  `onStep`, then — win, budget-stopped, or cancelled alike — tree-logs the run
     *  ([GraphRunLog]) and writes its ledger rows ([GraphRunLedger]), tagged `surface = "loop"`
     *  so they're legible apart from Chat usage. A refuse-to-start (missing params) or an
     *  immediate structural stop (no start event) writes nothing — there's no step to log.
     *  Also records every gateway auto-choice ([RecordingGatewayPolicy], WP8, owner decision 2's
     *  GATEWAY_AUTO surface) and brackets the whole run with [dev.fonebrew.data.BackgroundJobs]
     *  so it shows up wherever the app surfaces in-flight background work. */
    fun startRun(params: Map<String, String>, budget: LoopBudget?, confirmation: RunConfirmation) {
        // Remember what the user just confirmed so the next sheet can flag NEW hosts. (The gate
        // itself is GraphRunner's: it refuses any tool/host outside [confirmation].)
        egressMemory.remember(loopId, confirmation.hosts)
        if (work.running) return
        work.clear()
        work.owner = loopId ?: draftToken; work.name = loopName; work.budget = budget; work.running = true
        // Read once, now: the editor can move on to another loop while this one works.
        val ranLoopId = loopId
        val ranName = loopName
        val ranObjective = objective
        val ranNodes = nodes.toList()
        val ranEdges = edges.toList()
        askToNotify()
        forkedThisRun = false; runForkNote = null // §9: a fresh run gets its own fork-once gate
        // Token deltas can arrive many times a second; folding each into Compose state would
        // thrash recomposition. Coalesce consecutive deltas for the same step and flush at most
        // every ~80ms — and always before any other event, so ordering is never disturbed.
        var pendingDelta: RunProgress.StepDelta? = null
        var lastFlush = 0L
        fun flushDelta() {
            pendingDelta?.let { work.view = RunViewReducer.reduce(work.view, it) }
            pendingDelta = null
            lastFlush = System.currentTimeMillis()
        }
        val onRunEvent: suspend (RunProgress) -> Unit = { ev ->
            if (ev is RunProgress.StepDelta) {
                val p = pendingDelta
                pendingDelta = if (p != null && p.stepIndex == ev.stepIndex) p.copy(text = p.text + ev.text, t = ev.t) else { flushDelta(); ev }
                if (System.currentTimeMillis() - lastFlush >= 80) flushDelta()
            } else {
                flushDelta()
                work.view = RunViewReducer.reduce(work.view, ev)
            }
        }
        work.job = container.workScope.launch {
            val jobId = container.backgroundJobs.start(ranName.ifBlank { "Loop" }, "loop")
            dev.fonebrew.service.GenerationService.start(context.applicationContext, "loop")
            val record = dev.fonebrew.domain.record.LoopRunRecording(
                container.runRecords.begin(
                    dev.fonebrew.domain.record.RunStart(
                        id = UUID.randomUUID().toString(), kind = dev.fonebrew.domain.record.RunKind.LOOP, title = ranName.ifBlank { "Untitled loop" },
                        objective = ranObjective.takeIf { it.isNotBlank() }?.let { dev.fonebrew.domain.record.Words.of(it) },
                        app = "Fonebrew", appVersion = container.appVersion, startedAt = System.currentTimeMillis(),
                        limits = buildMap {
                            budget?.maxSteps?.let { put("max_steps", it.toLong()) }; budget?.maxTokensTotal?.let { put("max_tokens", it) }
                            budget?.maxWallMs?.let { put("max_ms", it) }; budget?.maxSpendMinor?.let { put("max_cost_minor", it) }
                        },
                    ),
                ),
                identify = { id -> container.identify(id?.let { mid -> runnable.firstOrNull { it.id == mid } } ?: runnable.firstOrNull()) },
                currency = { container.pricingStore.currencyCode.value },
            )
            record.allowed(confirmation)
            runCatching {
                // Both caches key on spec.id and are populated exactly once per spec per run, so
                // `engineFor(spec)` (a fresh CloudEngine instance on every call — EngineProvider.kt)
                // is only ever invoked once for a given spec; genFor's EngineGenerator always wraps
                // THAT cached instance, never a second one tokenCounter below couldn't see.
                val engineCache = HashMap<String, dev.fonebrew.inference.InferenceEngine>()
                fun engineForSpec(spec: ModelSpec) = engineCache.getOrPut(spec.id) { container.engineProvider.engineFor(spec)!! }
                val cache = HashMap<String, EngineGenerator>()
                fun genFor(spec: ModelSpec) = cache.getOrPut(spec.id) {
                    EngineGenerator(engineForSpec(spec), spec.modelPath, spec.contextWindow)
                }
                val fallback = runnable.first()
                val graph = toBpmnGraph(ranLoopId ?: "loop", ranName, ranNodes, ranEdges)
                // Every document the steps work from, found before the first step: a run that would
                // have to stop halfway for a missing one does not start.
                val sources = HashMap<String, DocSearch>()
                for (n in graph.nodes) {
                    val docId = n.ext[DocLoopKeys.DOC_ID]?.takeIf { it !in sources } ?: continue
                    sources[docId] = container.documentStore.search(docId)
                        ?: error("This loop works from ${n.ext[DocLoopKeys.DOC_TITLE] ?: "a document"}, which isn't on this phone any more. Add it again and run it then.")
                }
                // THREAD_TOPOLOGY_PLAN.md WP8: capture every gateway auto-choice this run makes
                // (owner decision 2's GATEWAY_AUTO surface) — see RecordingGatewayPolicy's KDoc
                // for why persisting happens below, after the run, rather than mid-choose.
                val recordingPolicy = RecordingGatewayPolicy()
                // P3 gap closed (docs/HANDOFF-CURRENT.md, asoc-reachability audit 2026-09-15): a
                // real tokenCounter, wired the SAME honesty rule ChatViewModel.send() already
                // applies to a chat turn (~ChatViewModel.kt:962-980) — a cloud engine's own
                // provider-reported usage (CloudEngine.lastUsage, authoritative -> estimated =
                // false) when it has one, else the executing engine's OWN tokenizer
                // (InferenceEngine.countTokens — real per-model counts, on-device or cloud-coarse
                // alike, never a value this app invents) flagged estimated = true, exactly like an
                // on-device chat turn's ledger row. `currentStepEngine` is set by `generatorFor`
                // the instant it resolves a step's engine, immediately before that engine's
                // `.complete()` call runs; GraphRunner invokes `tokenCounter` right after that
                // same step completes and walks one step at a time (never concurrently), so the
                // var still names the right engine when tokenCounter reads it.
                var currentStepEngine: dev.fonebrew.inference.InferenceEngine? = null
                var currentStepSpec: ModelSpec? = null
                GraphRunner(
                    generatorFor = { bn ->
                        val spec = bn.ext["model"]?.let { mid -> runnable.firstOrNull { it.id == mid } } ?: fallback
                        currentStepEngine = engineForSpec(spec)
                        currentStepSpec = spec
                        // A step made from a document answers from the document: the passages it needs
                        // are looked up again each time it runs.
                        bn.ext[DocLoopKeys.DOC_ID]?.let(sources::get)?.let { doc ->
                            GroundedGenerator(genFor(spec), doc, DocLoopKeys.sections(bn.ext), Grounding.budget(spec.contextWindow, used = 900), ranObjective)
                        } ?: genFor(spec)
                    },
                    // Tool nodes (docs/design/loop-tools.md): the only network edge is OkHttp behind
                    // LoopHttpTransport; search reads the on-device index. Nothing else is registered.
                    tools = LoopTools.registry(
                        transport = OkHttpLoopTransport(),
                        searcher = { q, limit ->
                            val now = System.currentTimeMillis()
                            container.searchRepository
                                .search(dev.fonebrew.domain.search.query.QueryParser.parse(q, now), now, limit)
                                .map { WorkspaceHit(it.doc.kind.name.lowercase(), it.doc.title, it.doc.snippet) }
                        },
                        commands = container.commandService,
                    ),
                    // Money: on-device = zero; a cloud step is priced from provider-reported usage via
                    // the user's explicit PricingBook price, else Unknown (which stops a money-budgeted run).
                    stepCost = StepCostResolver { _, _ ->
                        val cloud = currentStepEngine as? dev.fonebrew.inference.cloud.CloudEngine
                        StepPricing.price(
                            isCloud = cloud != null,
                            usage = cloud?.lastUsage?.takeIf { it.totalTokens > 0 },
                            tokenizerId = currentStepSpec?.tokenizerId,
                            book = container.pricingStore.book.value,
                        )
                    },
                    gatewayPolicy = recordingPolicy,
                    tokenCounter = { system, user, output ->
                        val engine = currentStepEngine
                        val cloudEngine = engine as? dev.fonebrew.inference.cloud.CloudEngine
                        val cloudUsage = cloudEngine?.lastUsage?.takeIf { it.totalTokens > 0 }
                        when {
                            engine == null -> null
                            cloudUsage != null -> StepTokens(cloudUsage.inputTokens, cloudUsage.outputTokens, estimated = false)
                            else -> {
                                val inCount = runCatching { engine.countTokens("$system\n$user") }.getOrNull()
                                val outCount = runCatching { engine.countTokens(output) }.getOrNull()
                                if (inCount != null && outCount != null) {
                                    StepTokens(inCount.toLong(), outCount.toLong(), estimated = true)
                                } else {
                                    null // the engine truly reported nothing — never invent a count
                                }
                            }
                        }
                    },
                ).run(
                    graph = graph,
                    objective = ranObjective,
                    params = params,
                    budget = budget,
                    onStep = { step -> work.steps = work.steps + step; record.step(step) },
                    onEvent = onRunEvent,
                    confirmation = confirmation,
                ).let { Triple(it, recordingPolicy, fallback) }
            }.fold(
                { (result, recordingPolicy, fallback) ->
                    record.finish(result)
                    work.result = result
                    work.ranNodeIds = result.steps.map { it.nodeId }.toSet()
                    work.steps = result.steps
                    if (result.steps.isNotEmpty()) {
                        val runId = UUID.randomUUID().toString()
                        val treeNodes = GraphRunLog.toNodes(
                            objective = ranObjective, result = result, loopRunId = runId, loopId = ranLoopId,
                            now = System.currentTimeMillis(), idGen = { UUID.randomUUID().toString() },
                        )
                        treeNodes.forEach { container.repository.insert(it) }
                        val entries = GraphRunLedger.toEntries(
                            result = result, treeNodes = treeNodes, loopId = ranLoopId, runId = runId,
                            projectId = null, timestampMillis = System.currentTimeMillis(),
                            // Cost epic, last mile: price a loop-run's cloud steps through the
                            // same PricingBook a chat turn uses, keyed by each step's real
                            // engine tokenizer id (not the raw ModelSpec.id GraphStep carries).
                            // A node with no per-node model override carries `step.model = null`
                            // (LoopRoom.kt:139/203) — but it still actually executed on [fallback]
                            // (the `?: fallback` in `generatorFor` above), so pricing resolution
                            // mirrors that exact execution-time fallback rather than silently
                            // reading a null/unmatched id as on-device (real cloud spend was
                            // being recorded as estCostMinor=0 via UsagePricing.ON_DEVICE).
                            pricingBook = container.pricingStore.book.value,
                            resolveTokenizerId = { id ->
                                (id?.let { mid -> runnable.firstOrNull { it.id == mid } } ?: fallback).tokenizerId
                            },
                        )
                        entries.forEach { container.ledgerStore.append(it) }
                        work.note = "Kept in Tree, with every step"
                    }
                    for (choice in recordingPolicy.recorded) {
                        container.delegationRecorder.record(
                            kind = DelegationKind.GATEWAY_AUTO,
                            chosenRef = choice.chosenEdgeRef,
                            alternatives = choice.alternativeRefs,
                        )
                    }
                    container.backgroundJobs.finish(jobId)
                },
                { if (it is kotlinx.coroutines.CancellationException) record.stopped() else record.failed(it.message); work.error = if (it is kotlinx.coroutines.CancellationException) "You stopped it." else it.message; container.backgroundJobs.finish(jobId, failed = true) },
            )
            work.running = false
            work.job = null
            dev.fonebrew.service.GenerationService.stop(context.applicationContext, "loop")
        }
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
                    made.forEach(store::save)
                    makingFrom = null
                    if (made.size == 1) loadLoop(made.first()) else inLibrary = true
                },
                onAsk = onAskDocument?.let { ask -> { doc -> makingFrom = null; ask(doc) } },
                onDescribe = { makingFrom = null; showDistill = true },
            )
        } else if (inLibrary && showRuns) {
            dev.fonebrew.ui.rooms.RunsScreen(onBack = { showRuns = false }, onOpenChat = onOpenChat)
        } else if (inLibrary) {
            LoopLibrary(
                // §13's autosave slot is a reserved recovery carrier, not a loop the user picked.
                loops = savedLoops.filterNot { it.id == AUTOSAVE_LOOP_ID }.sortedByDescending { it.updatedAt },
                canDistill = runnable.isNotEmpty(),
                unsavedDraft = pendingRecovery != null,
                syncNote = syncNote,
                runningId = work.owner.takeIf { work.running },
                onOpen = ::loadLoop,
                onDuplicate = { store.duplicate(it.id) },
                onDelete = { store.delete(it.id) },
                onContinueDraft = { pendingRecovery?.let(::restoreFromAutosave) },
                onFromDocument = { makingFrom = MakingFrom(null) },
                onBlank = { startBlank() },
                onTemplate = { showTemplates = true },
                onImport = { showImportPackage = true },
                onPush = ::pushLoops,
                onPull = ::pullLoops,
                onPastRuns = { showRuns = true },
            )
        } else {
            Column(Modifier.fillMaxSize()) {
                RoomHeader(
                    loopName,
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
                    // §3 five-view IA: Intent | Stage | Graph. Node Sheet and Run stay sheets.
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
                savedNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 24.dp))
                }
                packageNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 24.dp))
                }
                // Glyph-led, not color-alone (owner is red/green colorblind) — same "⚠ " idiom
                // stopLabel()/UsbFlashPanel already use for a failure elsewhere in this app.
                templatesError?.let {
                    Text("⚠ $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 24.dp))
                }
                // Import provenance (mirrors the distillation banner below): an imported package's
                // identity travels in the start event's ext map — the same carrier distillation
                // already uses — so it survives edit/re-save without a second storage mechanism.
                nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.provenanceExt
                    ?.takeIf { it.containsKey("importedLoopId") }
                    ?.let { prov ->
                        Text(
                            "Imported from “${prov["importedLoopId"]}” v${prov["importedSemanticVersion"]} " +
                                "(${prov["importedSignatureState"]?.lowercase()?.replace('_', ' ')}) " +
                                "on ${prov["importedOn"]}.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                // Provenance surfacing (docs/design/loop-distillation.md step 5): a distilled
                // loop's start-event carries who/what/when in its ext map, preserved end to end
                // by LoopNode.provenanceExt — shown here so influence stays visible, never a
                // silent black box.
                nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.provenanceExt
                    ?.takeIf { it.containsKey("distilledBy") }
                    ?.let { prov ->
                        Text(
                            "Made from ${prov["source"] ?: "a source"} by ${prov["distilledBy"]} " +
                                "on ${prov["distilledOn"]}. Read the steps before you run it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMid,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                        )
                    }
                // §13: an unresolved autosave from before — explicit Restore/Discard, never a
                // silent choice either way. Shown when [shouldShowRecoveryBanner] says so, not
                // `pendingRecovery != null` alone — see that function's KDoc.
                pendingRecovery?.takeIf { shouldShowRecoveryBanner(hasPendingRecovery = true, lifecycle = draftLifecycle) }?.let { rec ->
                    HylePanel(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Text("An unsaved draft was left from before this room last closed.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                            HylePill("Restore", onClick = { restoreFromAutosave(rec) })
                            TextButton(onClick = {
                                store.delete(AUTOSAVE_LOOP_ID)
                                pendingRecovery = null
                                draftLifecycle = (DraftLifecycleMachine.apply(draftLifecycle, DraftLifecycleMachine.Event.AcceptEdit) as? DraftLifecycleMachine.Result.Advanced)?.state ?: DraftLifecycleState.DraftClean
                            }) { Text("Discard") }
                        }
                    }
                }
                // Live, honest readout of the journal this mount actually keeps — real entries,
                // real count, never a placeholder. Only shown while the debounced cycle above has
                // this draft DirtyJournaled (mid-debounce or waiting on the write), so it reads as
                // the transient "saving" state it is rather than a permanent fixture; the count is
                // deliberately session-scoped, not "since last durable save" (the in-memory
                // DraftEditJournal isn't Room-backed — see its KDoc — so it cannot describe a
                // *prior* session's history, which is exactly why this line isn't the recovery
                // banner above: entriesSoFar() would always read 0 there, since journaling is
                // skipped for as long as that banner is unresolved).
                if (pendingRecovery == null && draftLifecycle is DraftLifecycleState.DirtyJournaled) {
                    Text(
                        "Draft kept on this phone",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMid,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
                runForkNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.violet, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                }
                stageActionNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.violet, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                }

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
                            running -> dev.fonebrew.ui.loops.RunLiveFormat.header(runView, nowMs)
                            graphResult != null -> "Ran ${graphResult!!.steps.size} steps. ${stopLabel(graphResult!!.stoppedBecause).second}"
                            else -> "Tap a step to change it. Hold to add or connect."
                        }
                        Text(
                            caption,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (running || graphResult != null || connectingFrom != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 24.dp, vertical = 8.dp),
                        )

                        // First-run empty state (asoc-reachability audit item 4, 2026-09-15):
                        // the caption line above is easy to miss and says nothing about WHY the
                        // canvas is bare. Shown only per LoopEmptyStatePresenter — no saved loop
                        // AND no node on the canvas — and gone the instant either stops being
                        // true, so it's onboarding, not a nag.
                        if (dev.fonebrew.domain.loop.LoopEmptyStatePresenter.shouldShow(visibleLoopCount, nodes.size)) {
                            LoopEmptyStateCard(
                                onBrowseTemplates = { showTemplates = true },
                                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                            )
                        }

                        // Radial fans, anchored at the point that was actually long-pressed —
                        // in THIS Box, the same coordinate space LoopCanvas measures node
                        // positions in, not a dialog centred wherever the platform likes
                        // (owner ask, 2026-07-27). Both must live here, not elsewhere in the
                        // tree, or `anchor` wouldn't line up with the canvas underneath it.
                        addAt?.let { at ->
                            fun addNode(kind: BpmnNodeKind) {
                                guardEdit()
                                val id = "n-${UUID.randomUUID().toString().take(6)}"
                                val label = when (kind) {
                                    BpmnNodeKind.END_EVENT -> "End"
                                    BpmnNodeKind.EXCLUSIVE_GATEWAY -> "Gateway"
                                    BpmnNodeKind.SERVICE_TASK -> "Tool"
                                    else -> "Task"
                                }
                                // A tool node starts as the local-only search tool: no network until the user picks one.
                                val ext = if (kind == BpmnNodeKind.SERVICE_TASK) ToolNodes.toExt("search_workspace", emptyMap()) else emptyMap()
                                nodes.add(LoopNode(id, kind, label, xPx = at.x, yPx = at.y, provenanceExt = ext))
                                if (kind == BpmnNodeKind.TASK || kind == BpmnNodeKind.SERVICE_TASK) configNodeId = id
                            }
                            com.asystemofcells.hyle.cells.HyleRadialMenu(
                                visible = true,
                                anchor = at,
                                onDismiss = { addAt = null },
                                modifier = Modifier.fillMaxSize(),
                                items = listOf(
                                    com.asystemofcells.hyle.cells.HyleRadialMenuItem(label = "Task", glyph = { tint ->
                                        drawRoundRect(
                                            tint,
                                            topLeft = Offset(size.width * 0.2f, size.height * 0.3f),
                                            size = androidx.compose.ui.geometry.Size(size.width * 0.6f, size.height * 0.4f),
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.08f),
                                        )
                                    }, onClick = { addNode(BpmnNodeKind.TASK) }),
                                    com.asystemofcells.hyle.cells.HyleRadialMenuItem(label = "Tool", glyph = { tint ->
                                        drawCircle(tint, radius = size.width * 0.3f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.width * 0.09f))
                                        drawLine(tint, Offset(size.width * 0.5f, size.height * 0.2f), Offset(size.width * 0.5f, size.height * 0.8f), strokeWidth = size.width * 0.07f)
                                    }, onClick = { addNode(BpmnNodeKind.SERVICE_TASK) }),
                                    com.asystemofcells.hyle.cells.HyleRadialMenuItem(label = "Gateway", glyph = { tint ->
                                        val path = androidx.compose.ui.graphics.Path().apply {
                                            moveTo(size.width * 0.5f, size.height * 0.1f)
                                            lineTo(size.width * 0.9f, size.height * 0.5f)
                                            lineTo(size.width * 0.5f, size.height * 0.9f)
                                            lineTo(size.width * 0.1f, size.height * 0.5f)
                                            close()
                                        }
                                        drawPath(path, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.width * 0.09f))
                                    }, onClick = { addNode(BpmnNodeKind.EXCLUSIVE_GATEWAY) }),
                                    com.asystemofcells.hyle.cells.HyleRadialMenuItem(label = "End", glyph = { tint ->
                                        drawCircle(tint, radius = size.width * 0.32f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.width * 0.1f))
                                    }, onClick = { addNode(BpmnNodeKind.END_EVENT) }),
                                ),
                            )
                        }

                        menuNodeId?.let { id ->
                            val node = nodeById(id)
                            val nodeAnchor = node?.let { Offset(it.xPx, it.yPx) } ?: Offset.Zero
                            val canEdit = node != null && !isEvent(node.kind)
                            com.asystemofcells.hyle.cells.HyleRadialMenu(
                                visible = true,
                                anchor = nodeAnchor,
                                onDismiss = { menuNodeId = null },
                                modifier = Modifier.fillMaxSize(),
                                items = buildList {
                                    add(
                                        com.asystemofcells.hyle.cells.HyleRadialMenuItem(label = "Connect", glyph = { tint ->
                                            drawLine(tint, Offset(size.width * 0.15f, size.height * 0.5f), Offset(size.width * 0.75f, size.height * 0.5f), strokeWidth = size.width * 0.09f)
                                            val arrow = androidx.compose.ui.graphics.Path().apply {
                                                moveTo(size.width * 0.55f, size.height * 0.3f)
                                                lineTo(size.width * 0.85f, size.height * 0.5f)
                                                lineTo(size.width * 0.55f, size.height * 0.7f)
                                            }
                                            drawPath(arrow, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.width * 0.09f))
                                        }, onClick = { connectingFrom = id }),
                                    )
                                    if (canEdit) {
                                        add(
                                            com.asystemofcells.hyle.cells.HyleRadialMenuItem(label = "Edit", glyph = { tint ->
                                                drawLine(tint, Offset(size.width * 0.25f, size.height * 0.75f), Offset(size.width * 0.75f, size.height * 0.25f), strokeWidth = size.width * 0.1f)
                                            }, onClick = { configNodeId = id }),
                                        )
                                    }
                                    add(
                                        com.asystemofcells.hyle.cells.HyleRadialMenuItem(label = "Delete", destructive = true, glyph = { tint ->
                                            drawLine(tint, Offset(size.width * 0.28f, size.height * 0.28f), Offset(size.width * 0.72f, size.height * 0.72f), strokeWidth = size.width * 0.1f)
                                            drawLine(tint, Offset(size.width * 0.72f, size.height * 0.28f), Offset(size.width * 0.28f, size.height * 0.72f), strokeWidth = size.width * 0.1f)
                                        }, onClick = { deleteNode(id) }),
                                    )
                                },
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
                            )
                        }
                    }

                    // Purpose holds this. The other two only say when it is missing, since Run waits for it.
                    if (view != LoopEditorView.INTENT && objective.isBlank()) {
                        ComposerNotice("Run waits for what this should do.", "Say it") { view = LoopEditorView.INTENT }
                    }
                }

                // Running totals vs budget: a luminance-filling violet bar with a cyan cap
                // tick (never a red ramp — CORE_PHASES.md §1.4). Only shown when a budget is set.
                runBudget?.let { b ->
                    val used = liveSteps.sumOf { (it.tokensIn ?: 0L) + (it.tokensOut ?: 0L) }
                    val fraction = when {
                        b.maxTokensTotal != null && b.maxTokensTotal > 0 -> used.toFloat() / b.maxTokensTotal
                        b.maxSteps != null && b.maxSteps > 0 -> liveSteps.size.toFloat() / b.maxSteps
                        else -> null
                    }
                    if (fraction != null) {
                        BudgetBar(fraction, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                    }
                }

                if (liveSteps.isNotEmpty() || runError != null || graphResult != null || runView.phase != RunPhase.IDLE) {
                    HorizontalDivider()
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        runError?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                        RunLivePanel(
                            view = runView, nowMs = nowMs,
                            labelOf = { id -> nodeById(id)?.label?.ifBlank { null } },
                            // UI edges become BpmnEdge("edge-<index>") in toBpmnGraph; map back to the label.
                            edgeLabel = { eid -> eid.removePrefix("edge-").toIntOrNull()?.let { edges.getOrNull(it)?.label?.ifBlank { null } } },
                        )
                        // Fallback only: a run always has a live view now; this list is what showed before it.
                        if (runView.phase == RunPhase.IDLE) liveSteps.forEach { step ->
                            HylePanel(modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            "${step.index + 1}. ${nodeById(step.nodeId)?.label ?: step.role}",
                                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            stepMeta(step),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (step.isTool) {
                                        // Untrusted/tool data is shown quoted and clipped; the full result stays in the tree log.
                                        val shown = if (step.output.length > 600) step.output.take(600) + "… (${step.output.length} chars)" else step.output
                                        Text(
                                            (if (step.sideEffect == ToolSideEffect.NETWORK) "⇄ network data (untrusted)\n" else "▤ local data\n") + shown,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    } else {
                                        Text(step.output, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        // Summary row: stop reason as icon+label, plus the tree/ledger log note.
                        graphResult?.let { r ->
                            val (glyph, label) = stopLabel(r.stoppedBecause)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(glyph, color = LocalHyleColors.current.violet, modifier = Modifier.padding(end = 6.dp))
                                Text(label, style = MaterialTheme.typography.labelMedium, color = LocalHyleColors.current.textHigh)
                            }
                            RunSummaryPresenter.lines(
                                r, runBudget,
                                formatMoney = { m -> dev.fonebrew.domain.format.LocaleFormat.currencyMinor(m, currency, java.util.Locale.getDefault()) },
                            ).forEach {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            loggedNote?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Run sheet (P3): auto-generated params form + optional budget, refuse-to-start ────
    if (showRunSheet) {
        val graphForScan = toBpmnGraph(loopId ?: "loop", loopName, nodes.toList(), edges.toList())
        val importedLoop = nodes.any { it.provenanceExt.containsKey("importedFrom") }
        val cloudSteps = nodes.any { n ->
            !isEvent(n.kind) && !n.kind.name.contains("GATEWAY") && !n.isTool &&
                ((n.modelId?.let { mid -> runnable.firstOrNull { it.id == mid } } ?: runnable.firstOrNull())?.isOnDevice == false)
        }
        RunSheetDialog(
            paramKeys = LoopParams.scan(graphForScan, objective),
            planFor = { p -> RunPlan.of(graphForScan, LoopTools.describeOnly, p) },
            lastConfirmedHosts = egressMemory.lastConfirmed(loopId),
            imported = importedLoop,
            hasCloudSteps = cloudSteps,
            currencyCode = currency,
            onDismiss = { showRunSheet = false },
            onRun = { params, budget, confirmation ->
                showRunSheet = false
                startRun(params, budget, confirmation)
            },
        )
    }

    // ── Gateway condition editor (asoc-reachability audit, 2026-09-15) ─────────────────────
    // The tap-connect / drag-a-wire gestures end at connectNodes finding a gateway source; this
    // is the ONE place their outcome becomes a real edge, driven through
    // TouchConnectionGrammar/GatewayConditionPresenter — never a direct addEdge bypassing it.
    pendingEdge?.let { (from, to) ->
        GatewayConditionEditorDialog(
            sourceNodeId = from,
            destinationNodeId = to,
            existingEdges = edges.filter { it.from == from }.map {
                GatewayConditionPresenter.CandidateEdge(key = "${it.from}->${it.to}", label = it.label, condition = it.condition)
            },
            onDismiss = { pendingEdge = null },
            onCommit = { label, condition -> addEdge(from, to, label, condition); pendingEdge = null },
        )
    }

    // ── Per-node config (tap a task/gateway) ──────────────────────────────────
    configNodeId?.let { id ->
        val node = nodeById(id) ?: return@let
        // §3.4 "ports and connections shown read-only" — this editor's node model has no typed
        // ports, so its honest equivalent is the node's real incoming/outgoing edges.
        fun edgeSuffix(e: LoopEdge) = buildString {
            e.label?.let { append(" ($it)") }
            e.condition?.let { append(" [if: $it]") }
            GatewayConditionPresenter.notEvaluatedNote(e.condition)?.let { append(" $it") }
        }
        val connections = buildList {
            edges.filter { it.to == id }.forEach { e -> add("← ${nodeById(e.from)?.label ?: e.from}${edgeSuffix(e)}") }
            edges.filter { it.from == id }.forEach { e -> add("→ ${nodeById(e.to)?.label ?: e.to}${edgeSuffix(e)}") }
        }
        if (node.isTool) {
            ToolNodeDialog(
                name = node.label,
                ext = node.provenanceExt,
                onDismiss = { configNodeId = null },
                onSave = { newName, toolExt ->
                    guardEdit()
                    val i = nodes.indexOfFirst { it.id == id }
                    if (i >= 0) {
                        nodes[i] = nodes[i].copy(
                            label = newName.ifBlank { nodes[i].label },
                            provenanceExt = nodes[i].provenanceExt.filterKeys { it != ToolNodes.EXT_TOOL && !it.startsWith(ToolNodes.ARG_PREFIX) } + toolExt,
                        )
                    }
                    configNodeId = null
                },
                onConnect = { configNodeId = null; connectingFrom = id },
                onDelete = { configNodeId = null; deleteNode(id) },
            )
            return@let
        }
        NodeConfigDialog(
            node = node,
            runnable = runnable,
            connections = connections,
            onDismiss = { configNodeId = null },
            onExpandPrompt = { fullScreenEditTarget = id },
            onSave = { newName, newPrompt, newModel, extraExt ->
                guardEdit()
                val i = nodes.indexOfFirst { it.id == id }
                if (i >= 0) {
                    nodes[i] = nodes[i].copy(
                        label = newName.ifBlank { nodes[i].label }, systemPrompt = newPrompt, modelId = newModel,
                        provenanceExt = nodes[i].provenanceExt.filterKeys { it !in NODE_SHEET_EXT_KEYS } + extraExt,
                    )
                }
                configNodeId = null
            },
            // Desktop-class kit §3: the HyleContextMenu parity path's two items call the exact
            // same operations the node's long-press radial menu offers (connectingFrom-from-here
            // / deleteNode above) — Connect starts the same connectingFrom-from-here mode, Delete
            // calls the same deleteNode(id).
            onConnect = { configNodeId = null; connectingFrom = id },
            onDelete = { configNodeId = null; deleteNode(id) },
        )
    }

    // §3.2 delete-with-impact-preview, from Stage View's overflow menu.
    stageDeleteTargetId?.let { id ->
        val impact = StagePresenter.deleteImpact(currentGraph(), id)
        StageDeleteImpactDialog(
            impact = impact,
            onDismiss = { stageDeleteTargetId = null },
            onConfirm = { deleteNode(id); stageDeleteTargetId = null },
        )
    }

    // §3.4 full-screen editing for a >200-char field — "objective" or a node id (its prompt).
    fullScreenEditTarget?.let { target ->
        if (target == "objective") {
            FullScreenTextEditDialog("Objective", objective, { objective = it }, onDone = { fullScreenEditTarget = null })
        } else {
            val node = nodeById(target)
            if (node != null) {
                FullScreenTextEditDialog(
                    "Instructions — ${node.label}", node.systemPrompt,
                    { p -> guardEdit(); val i = nodes.indexOfFirst { it.id == target }; if (i >= 0) nodes[i] = nodes[i].copy(systemPrompt = p) },
                    onDone = { fullScreenEditTarget = null },
                )
            } else {
                fullScreenEditTarget = null
            }
        }
    }

    if (showSave) {
        SaveLoopDialog(
            initialName = loopName,
            onDismiss = { showSave = false },
            onSave = { name ->
                val id = loopId ?: UUID.randomUUID().toString()
                val withObjective = nodes.map { if (it.kind == BpmnNodeKind.START_EVENT) it.copy(provenanceExt = it.provenanceExt + (EXT_OBJECTIVE to objective)) else it }
                val xml = BpmnArchive.write(toBpmnGraph(id, name, withObjective, edges.toList()))
                val now = System.currentTimeMillis()
                val existing = store.get(id)
                store.save(
                    Loop(
                        id = id, name = name, bpmnXml = xml,
                        state = existing?.state ?: LoopState.UNUSED,
                        createdAt = existing?.createdAt ?: now, updatedAt = now, lastRunAt = existing?.lastRunAt,
                    ),
                )
                // §13: a real named Save supersedes the autosave slot — otherwise the next open
                // would offer to "recover" content that's already safely saved.
                store.delete(AUTOSAVE_LOOP_ID)
                if (work.owner == draftToken) work.owner = id // the run follows its draft into the name it was saved under
                loopId = id; loopName = name; savedNote = "Saved"; showSave = false
            },
        )
    }

    if (showMore) {
        val close = { showMore = false }
        ChatSheet(close) {
            SheetRow("Save", HyleGlyph.CHECK, if (objective.isBlank()) "Say what it should do first" else null, enabled = objective.isNotBlank(), onClick = { close(); showSave = true })
            // §9 FB-RAT-PHN-008: an explicit fork during a run. Editing without it still forks (guardEdit).
            if (running && !forkedThisRun) SheetRow("Edit a copy while it runs", HyleGlyph.EDIT, onClick = { close(); forkDraftForEditing() })
            SheetRow("Share as a file", HyleGlyph.UP, enabled = nodes.isNotEmpty(), onClick = { close(); showExportPackage = true })
        }
    }

    readingPlaces?.let { PlacesSheet(container.documentStore, it) { readingPlaces = null } }

    if (showDistill) {
        DistillDialog(
            runnable = runnable,
            onDismiss = { showDistill = false },
            onDistilled = { loop ->
                store.save(loop)
                loadLoop(loop)
                showDistill = false
            },
        )
    }

    if (showExportPackage) {
        val exportGraph = toBpmnGraph(loopId ?: "loop", loopName, nodes.toList(), edges.toList())
        val suggestedId = loopId ?: ("loop-" + loopName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "untitled" })
        ExportLoopPackageDialog(
            graph = exportGraph, objective = objective, suggestedLoopId = suggestedId,
            onDismiss = { showExportPackage = false },
            onExported = { fileName -> packageNote = "Exported “$fileName”"; showExportPackage = false },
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

    // asoc-reachability audit item 5: browse LoopTemplateCatalog, then feed the chosen bundled
    // asset's bytes through the SAME ImportLoopPackageDialog (decode/scan/authority-review) a
    // SAF-picked file gets — see that dialog's `initialBytes` KDoc for why this isn't a
    // trust-shortcut around the review.
    if (showTemplates) {
        LoopTemplatesDialog(
            templates = dev.fonebrew.domain.loop.LoopTemplateCatalog.ALL,
            onDismiss = { showTemplates = false },
            onPick = { template ->
                showTemplates = false
                runCatching { dev.fonebrew.data.LoopTemplateAssets(context).read(template.assetName) }.fold(
                    onSuccess = { bytes -> templatesError = null; templateImportBytes = bytes },
                    onFailure = { e -> templatesError = "Couldn't read “${template.displayName}” — ${e.message}" },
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

/**
 * First-run empty state for the Graph canvas — see [dev.fonebrew.domain.loop.LoopEmptyStatePresenter]
 * for the visibility rule. Says what a loop is and names both ways to start; nothing here is a
 * dead end — "Browse templates" opens the exact same [LoopTemplatesDialog] the toolbar's
 * "Templates" button does, and long-press-to-add-a-node needs no affordance of its own since the
 * canvas underneath already listens for it.
 */
@Composable
private fun LoopEmptyStateCard(onBrowseTemplates: () -> Unit, modifier: Modifier = Modifier) {
    HylePanel(modifier = modifier.width(300.dp)) {
        Text("Nothing here yet", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            "Hold anywhere on this map to add the first step, or start from a template.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(8.dp))
                Spacer(Modifier.height(10.dp))
        HylePill("Browse templates", onClick = onBrowseTemplates, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun LoopCanvas(
    nodes: List<LoopNode>,
    edges: List<LoopEdge>,
    status: Map<String, NodeStatus>,
    connectingFrom: String?,
    dotColor: Color,
    edgeColor: Color,
    accentEdge: Color,
    onMove: (id: String, xPx: Float, yPx: Float) -> Unit,
    onTapNode: (id: String) -> Unit,
    // Drag-a-wire's completion callback -- reuses LoopRoom's connectNodes, the exact function
    // onTapNode's own connect branch calls, so there is one edge-creation path behind both
    // gestures (see WireDragGesture's KDoc; LOOP_PHONE_AUTHORING_SPEC.md §7 FB-RAT-PHN-003).
    onConnect: (from: String, to: String) -> Unit,
    onLongPressNode: (id: String) -> Unit,
    onAddAt: (Offset) -> Unit,
) {
    val bgColor = MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val nodeWidthDp = 148.dp
    val nodeHeightDp = 62.dp
    val hwPx = with(density) { nodeWidthDp.toPx() } / 2f
    val hhPx = with(density) { nodeHeightDp.toPx() } / 2f
    val startRPx = with(density) { 24.dp.toPx() }
    // Drag-a-wire's port hotspot radius: how close a drag's touch-down must land to a node's
    // right-edge center (WireDragGesture.isPortStart) to start a wire instead of moving the
    // node. Bigger than the arrow glyph itself so the port is findable without a visible target.
    val portHitRadiusPx = with(density) { 22.dp.toPx() }
    fun cx(n: LoopNode) = n.xPx + if (isEvent(n.kind)) startRPx else hwPx
    fun cy(n: LoopNode) = n.yPx + if (isEvent(n.kind)) startRPx else hhPx
    // Drag-a-wire's live state: which node it started from, and the pointer's current position
    // in the same canvas-pixel coordinate space as cx()/cy() -- null whenever no wire is being
    // dragged. Lives here (not per-node) because the preview line overlay below, drawn once for
    // the whole canvas, needs it regardless of which node's pointerInput is updating it.
    var wireDrag by remember { mutableStateOf<Pair<String, Offset>?>(null) }

    Box(
        Modifier.fillMaxSize().background(bgColor)
            // Long-press empty canvas → add a node there; tap empty cancels a pending connect.
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onAddAt(it) }, onTap = { if (connectingFrom != null) onAddAt(it) })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 24.dp.toPx(); val baseR = 1.5.dp.toPx(); val bloom = 150.dp.toPx()
            val centers = nodes.map { Offset(cx(it), cy(it)) }
            val cols = (size.width / step).toInt() + 2; val rows = (size.height / step).toInt() + 2
            for (c in 0..cols) for (r2 in 0..rows) {
                val p = Offset(c * step, r2 * step)
                val nearest = centers.minOfOrNull { hypot(p.x - it.x, p.y - it.y) } ?: continue
                val t = (1f - nearest / bloom).coerceIn(0f, 1f)
                if (t <= 0.02f) continue
                val e = t * t
                drawCircle(dotColor.copy(alpha = dotColor.alpha * (0.15f + 0.85f * e)), baseR * (0.7f + 0.7f * e), p)
            }
        }

        Canvas(Modifier.fillMaxSize()) {
            for (edge in edges) {
                val from = nodes.find { it.id == edge.from } ?: continue
                val to = nodes.find { it.id == edge.to } ?: continue
                val sx = cx(from); val sy = cy(from); val tx = cx(to); val ty = cy(to)
                val color = if (edge.accent) accentEdge else edgeColor
                val stroke = 1.5.dp.toPx()
                drawLine(color, Offset(sx, sy), Offset(tx, ty), stroke, StrokeCap.Round)
                val angle = atan2((ty - sy).toDouble(), (tx - sx).toDouble())
                val aLen = 9.dp.toPx().toDouble(); val aAngle = 0.4
                drawLine(color, Offset(tx, ty), Offset((tx - aLen * cos(angle - aAngle)).toFloat(), (ty - aLen * sin(angle - aAngle)).toFloat()), stroke, StrokeCap.Round)
                drawLine(color, Offset(tx, ty), Offset((tx - aLen * cos(angle + aAngle)).toFloat(), (ty - aLen * sin(angle + aAngle)).toFloat()), stroke, StrokeCap.Round)
            }
        }

        // Edge labels (approve/refine/…) as overlays at the segment midpoint.
        for (edge in edges) {
            val label = edge.label ?: continue
            val from = nodes.find { it.id == edge.from } ?: continue
            val to = nodes.find { it.id == edge.to } ?: continue
            val mx = (cx(from) + cx(to)) / 2f; val my = (cy(from) + cy(to)) / 2f
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = accentEdge,
                modifier = Modifier.absoluteOffset { IntOffset(mx.roundToInt(), my.roundToInt()) }
                    .background(bgColor).padding(horizontal = 3.dp),
            )
        }

        for (node in nodes) {
            key(node.id) {
                var dxPx by remember(node.id) { mutableFloatStateOf(0f) }
                var dyPx by remember(node.id) { mutableFloatStateOf(0f) }
                // Set the moment a drag's touch-down lands on this node's port (isPortStart);
                // decides, for the rest of THIS gesture, whether onDrag/onDragEnd move the node
                // (existing behaviour, untouched when false) or drag a wire (new, when true).
                var portDragActive by remember(node.id) { mutableStateOf(false) }
                var connectionDraft by remember(node.id) { mutableStateOf<TouchConnectionGrammar.ConnectionDraft?>(null) }
                Box(
                    Modifier
                        .absoluteOffset { IntOffset((node.xPx + dxPx).roundToInt(), (node.yPx + dyPx).roundToInt()) }
                        .pointerInput(node.id) {
                            detectTapGestures(onTap = { onTapNode(node.id) }, onLongPress = { onLongPressNode(node.id) })
                        }
                        .pointerInput(node.id) {
                            // Same box's own rendered size, per kind -- matches the cx()/cy()
                            // approximation above so the port hotspot lines up with where the
                            // preview line and edges actually anchor.
                            val boxWPx = if (isEvent(node.kind)) startRPx * 2f else hwPx * 2f
                            val boxHPx = if (isEvent(node.kind)) startRPx * 2f else hhPx * 2f
                            detectDragGestures(
                                onDragStart = { local ->
                                    portDragActive = WireDragGesture.isPortStart(local.x, local.y, boxWPx, boxHPx, portHitRadiusPx)
                                    if (portDragActive) {
                                        connectionDraft = WireDragGesture.begin(node.id)
                                        wireDrag = node.id to Offset(node.xPx + local.x, node.yPx + local.y)
                                    }
                                },
                                onDragCancel = {
                                    wireDrag = null; connectionDraft = null; portDragActive = false
                                    dxPx = 0f; dyPx = 0f
                                },
                                onDragEnd = {
                                    if (portDragActive) {
                                        val pointer = wireDrag?.second
                                        val targetId = pointer?.let { p ->
                                            WireDragGesture.hitTest(
                                                p.x, p.y,
                                                nodes.filter { it.id != node.id }.map {
                                                    WireDragGesture.NodeHitTarget(it.id, cx(it), cy(it), if (isEvent(it.kind)) startRPx else hwPx)
                                                },
                                            )
                                        }
                                        // release on empty (targetId null) or back on the source
                                        // itself both come back Cancelled -- see WireDragGesture.
                                        val outcome = connectionDraft?.let { WireDragGesture.release(it, targetId) }
                                        if (outcome is WireDragGesture.Outcome.Connect) onConnect(outcome.from, outcome.to)
                                        wireDrag = null; connectionDraft = null
                                    } else {
                                        onMove(node.id, node.xPx + dxPx, node.yPx + dyPx)
                                    }
                                    dxPx = 0f; dyPx = 0f; portDragActive = false
                                },
                                onDrag = { _, d ->
                                    if (portDragActive) wireDrag = wireDrag?.let { (id, p) -> id to (p + d) }
                                    else { dxPx += d.x; dyPx += d.y }
                                },
                            )
                        },
                ) {
                    val st = if (node.id == connectingFrom) NodeStatus.ACTIVE else status[node.id] ?: NodeStatus.IDLE
                    when (node.kind) {
                        BpmnNodeKind.START_EVENT -> EventCircle(MaterialTheme.colorScheme.primary, "▶", st)
                        BpmnNodeKind.END_EVENT -> EventCircle(MaterialTheme.colorScheme.outline, "■", st)
                        BpmnNodeKind.EXCLUSIVE_GATEWAY, BpmnNodeKind.PARALLEL_GATEWAY, BpmnNodeKind.INCLUSIVE_GATEWAY ->
                            GatewayDiamond(node.label, st)
                        else -> TaskCard(node, nodeWidthDp, st)
                    }
                    // Port affordance: a small filled dot at the right-edge center, roughly
                    // where isPortStart's hotspot is centered -- makes "drag from here to wire
                    // it up" discoverable rather than an invisible hitbox (gesture parity's
                    // additive-sugar rule still needs the sugar to be findable).
                    Box(
                        Modifier.align(Alignment.CenterEnd).size(10.dp)
                            .background(edgeColor, CircleShape),
                    )
                }
            }
        }

        // Live wire-drag preview (LOOP_PHONE_AUTHORING_SPEC.md §7, FB-RAT-PHN-003): dashed, with
        // its own arrowhead, plus a floating label naming the hover target (or "release to
        // cancel") -- shape and text carry the "not committed yet" distinction, never a color
        // hue alone (CORE_PHASES.md §1.4).
        wireDrag?.let { (fromId, pointer) ->
            val from = nodes.find { it.id == fromId }
            if (from != null) {
                val hoverId = WireDragGesture.hitTest(
                    pointer.x, pointer.y,
                    nodes.filter { it.id != fromId }.map {
                        WireDragGesture.NodeHitTarget(it.id, cx(it), cy(it), if (isEvent(it.kind)) startRPx else hwPx)
                    },
                )
                val previewColor = if (hoverId != null) accentEdge else edgeColor
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 2.dp.toPx()
                    val fx = cx(from); val fy = cy(from)
                    drawLine(
                        previewColor, Offset(fx, fy), pointer, stroke, StrokeCap.Round,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
                    )
                    val angle = atan2((pointer.y - fy).toDouble(), (pointer.x - fx).toDouble())
                    val aLen = 10.dp.toPx().toDouble(); val aAngle = 0.4
                    drawLine(previewColor, pointer, Offset((pointer.x - aLen * cos(angle - aAngle)).toFloat(), (pointer.y - aLen * sin(angle - aAngle)).toFloat()), stroke, StrokeCap.Round)
                    drawLine(previewColor, pointer, Offset((pointer.x - aLen * cos(angle + aAngle)).toFloat(), (pointer.y - aLen * sin(angle + aAngle)).toFloat()), stroke, StrokeCap.Round)
                }
                Text(
                    hoverId?.let { id -> "connect to “${nodes.find { it.id == id }?.label}”" } ?: "release to cancel",
                    style = MaterialTheme.typography.labelSmall,
                    color = previewColor,
                    modifier = Modifier.absoluteOffset { IntOffset(pointer.x.roundToInt(), (pointer.y - 28f).roundToInt()) }
                        .background(bgColor).padding(horizontal = 3.dp),
                )
            }
        }
    }
}

/** Running totals vs. budget (CORE_PHASES.md P3): a luminance-filling violet bar with a cyan
 *  cap tick at the ceiling — never a red ramp (§1.4). [usedFraction] is clamped to [0,1]. */
@Composable
private fun BudgetBar(usedFraction: Float, modifier: Modifier = Modifier) {
    val colors = LocalHyleColors.current
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
        drawRoundRect(colors.hairline, cornerRadius = r)
        val w = size.width * usedFraction.coerceIn(0f, 1f)
        if (w > 0f) {
            drawRoundRect(colors.violet, size = androidx.compose.ui.geometry.Size(w, size.height), cornerRadius = r)
        }
        val tickX = size.width - 1.dp.toPx()
        drawLine(colors.cyan, Offset(tickX, 0f), Offset(tickX, size.height), strokeWidth = 2.dp.toPx())
    }
}

/**
 * Run sheet (CORE_PHASES.md P3): an auto-generated field per `${key}` the graph references,
 * plus optional budget fields. Refuse-to-start is inline — missing keys are listed and Run
 * stays disabled, so a run either has everything it needs or the sheet says exactly what's
 * absent (mirrors [GraphRunner.run]'s own refusal, before ever starting the coroutine).
 */
@Composable
private fun RunSheetDialog(
    paramKeys: List<String>,
    planFor: (Map<String, String>) -> RunPlan,
    lastConfirmedHosts: Set<String>?,
    imported: Boolean,
    hasCloudSteps: Boolean,
    currencyCode: String,
    onDismiss: () -> Unit,
    onRun: (params: Map<String, String>, budget: LoopBudget?, confirmation: RunConfirmation) -> Unit,
) {
    var values by remember { mutableStateOf(paramKeys.associateWith { "" }) }
    var stepsText by remember { mutableStateOf("") }
    var wallSecText by remember { mutableStateOf("") }
    var spendText by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    val missing = paramKeys.filter { values[it].isNullOrBlank() }

    // The plan is recomputed from the CURRENT param values, and any change withdraws the
    // confirmation: what the user ticked is exactly what will run (hosts can depend on params).
    val currentParams = values.filterValues { it.isNotBlank() }
    val plan = planFor(currentParams)
    val sheet = RunConfirmationPresenter.present(plan, lastConfirmedHosts, imported, hasCloudSteps)
    val spendMinor = BudgetInput.majorToMinor(spendText, currencyCode)
    val spendInvalid = spendText.isNotBlank() && spendMinor == null
    val budgetPreview = LoopBudget(
        maxSteps = stepsText.toIntOrNull(),
        maxWallMs = wallSecText.toLongOrNull()?.times(1000L),
        maxSpendMinor = spendMinor,
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
            Column(
                Modifier.padding(16.dp).fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Run", style = MaterialTheme.typography.titleMedium)
                if (paramKeys.isNotEmpty()) {
                    Text(
                        "This loop uses \${…} placeholders — fill them in below.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    for (key in paramKeys) {
                        HyleField(
                            values[key].orEmpty(),
                            { values = values + (key to it); confirmed = false },
                            label = key,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (missing.isNotEmpty()) {
                        Text(
                            "Missing: ${missing.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalHyleColors.current.violet, // never red (§1.4)
                        )
                    }
                    HorizontalDivider()
                }
                RunConfirmationBlock(sheet, confirmed, { confirmed = it })
                if (sheet.needed) HorizontalDivider()
                Text("Budget (optional)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "The step that would exceed a limit is never started.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HyleField(stepsText, { stepsText = it.filter(Char::isDigit) }, label = "Max steps", modifier = Modifier.fillMaxWidth())
                HyleField(wallSecText, { wallSecText = it.filter(Char::isDigit) }, label = "Max wall time (seconds)", modifier = Modifier.fillMaxWidth())
                HyleField(spendText, { spendText = it.filter { c -> c.isDigit() || c == '.' || c == ',' } }, label = "Max spend ($currencyCode)", modifier = Modifier.fillMaxWidth())
                if (spendInvalid) {
                    Text("⚠ Enter an amount in $currencyCode with no more decimals than the currency has.", style = MaterialTheme.typography.labelSmall, color = LocalHyleColors.current.violet)
                }
                BudgetEnforcementPresenter.lines(budgetPreview.takeIf { !it.isEmpty }).forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    HylePill(
                        "Run",
                        enabled = missing.isEmpty() && !spendInvalid && !sheet.blocked && (!sheet.needed || confirmed),
                        onClick = {
                            val confirmation = if (sheet.needed) RunConfirmation.accepting(plan) else RunConfirmation.NONE
                            onRun(currentParams, budgetPreview.takeIf { !it.isEmpty }, confirmation)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun EventCircle(color: Color, icon: String, status: NodeStatus) {
    val ring = statusColor(status)
    Box(
        Modifier.size(48.dp).background(color, CircleShape)
            .then(if (ring != null) Modifier.border(2.dp, ring, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Text(icon, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall) }
}

@Composable
private fun GatewayDiamond(label: String, status: NodeStatus) {
    val ring = statusColor(status)
    val colors = LocalHyleColors.current
    Box(
        Modifier.size(64.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .border(if (ring != null) 2.dp else 1.dp, ring ?: colors.hairline, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("◇ $label", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 2)
    }
}

@Composable
private fun TaskCard(node: LoopNode, widthDp: androidx.compose.ui.unit.Dp, status: NodeStatus) {
    val colors = LocalHyleColors.current
    val ring = statusColor(status)
    // ACTIVE == this node is the current connect-from selection → HyleCard's own `selected` look.
    // DONE gets its own success-green completion ring, layered on since HyleCard's selected is violet-only.
    Box(
        Modifier.width(widthDp).then(
            if (status == NodeStatus.DONE) {
                Modifier.border(2.dp, colors.success, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            } else {
                Modifier
            },
        ),
    ) {
        HylePanel(selected = status == NodeStatus.ACTIVE) {
            Text(node.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            val toolEffect = if (node.isTool) LoopTools.describeOnly.find(node.provenanceExt[ToolNodes.EXT_TOOL].orEmpty())?.sideEffect else null
            val sub = if (node.isTool) {
                // Glyph + label, never colour: ⇄ network (distinct from a cloud model's ☁ watched-object mark), ▤ local.
                "${toolEffect?.glyph ?: "⛔"} ${toolEffect?.label ?: "unsupported in this version"} · ${node.provenanceExt[ToolNodes.EXT_TOOL]}"
            } else node.modelId?.substringAfter(':') ?: node.role.ifBlank { "task" }
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            val foot = when (status) {
                NodeStatus.ACTIVE -> "● running"
                NodeStatus.DONE -> "✓ done"
                NodeStatus.IDLE -> "⠿ tap to edit"
            }
            Text(foot, style = MaterialTheme.typography.labelSmall, color = (ring ?: MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = if (status == NodeStatus.IDLE) 0.5f else 1f))
        }
    }
}

@Composable
private fun statusColor(status: NodeStatus): Color? {
    val colors = LocalHyleColors.current
    return when (status) {
        NodeStatus.ACTIVE -> MaterialTheme.colorScheme.primary
        NodeStatus.DONE -> colors.success
        NodeStatus.IDLE -> null
    }
}

/**
 * The gateway condition editor (`LOOP_PHONE_AUTHORING_SPEC.md` §5/§7): the surface
 * [connectNodes]/`pendingEdge` opens when a new edge's source is a gateway. Every mutation is a
 * real [TouchConnectionGrammar] transition, via [GatewayConditionPresenter] — this composable
 * holds no parallel legality logic; [onCommit] only fires once the grammar itself reaches
 * `COMMITTED` (asoc-reachability audit, 2026-09-15: before this, a gateway edge was created by
 * `addEdge` directly from a hardcoded three-literal picker, never through the grammar at all).
 *
 * Two stages, both real grammar states: choosing a label plus an optional free-form condition at
 * [ConnectionDraftState.DESTINATION_CHOSEN], then a live preview at
 * [ConnectionDraftState.PREVIEWING] of which outgoing edge [dev.fonebrew.domain.loop
 * .ConditionGatewayPolicy] — the SAME policy a real run matches with, via
 * [GatewayConditionPresenter.previewFor] — would actually take for an editable sample output.
 * The preview list is glyph/label-coded (✓/○ plus " — taken"), never color alone (owner is
 * red-green colorblind, §1.4).
 */
@Composable
private fun GatewayConditionEditorDialog(
    sourceNodeId: String,
    destinationNodeId: String,
    /** This gateway's other outgoing edges, so the preview shows which one a sample output would
     *  actually hit — the edge being authored here is never the only candidate on a gateway that
     *  already branches. */
    existingEdges: List<GatewayConditionPresenter.CandidateEdge>,
    onDismiss: () -> Unit,
    onCommit: (label: String?, condition: String?) -> Unit,
) {
    var draft by remember { mutableStateOf(GatewayConditionPresenter.start(sourceNodeId, destinationNodeId)) }
    var conditionText by remember { mutableStateOf("") }
    // null = the structured condition builder is mid-edit (incomplete): never commit that.
    var conditionIncomplete by remember { mutableStateOf(false) }
    var sampleOutput by remember { mutableStateOf("") }
    var errorNote by remember { mutableStateOf<String?>(null) }

    fun rejectionNote(result: TouchConnectionGrammar.Result): String =
        "⚠ " + ((result as? TouchConnectionGrammar.Result.Rejected)?.reason ?: "not legal from this state")

    // Drives ChooseLabel -> (DefineCondition, only when a condition was actually typed) ->
    // RequestPreview as one gesture, matching what a single tap on a quick-label button means to
    // the author — the grammar itself still sees every intermediate event, nothing is skipped.
    fun chooseLabelAndPreview(label: String) {
        errorNote = null
        if (conditionIncomplete) { errorNote = "⚠ Finish the condition (or pick “none”) first."; return }
        val labelResult = GatewayConditionPresenter.chooseLabel(draft, label, conditionText.ifBlank { null })
        if (labelResult !is TouchConnectionGrammar.Result.Advanced) { errorNote = rejectionNote(labelResult); return }
        var next = labelResult.draft
        if (next.gatewayRequiresCondition) {
            val condResult = GatewayConditionPresenter.defineCondition(next, conditionText)
            if (condResult !is TouchConnectionGrammar.Result.Advanced) { errorNote = rejectionNote(condResult); return }
            next = condResult.draft
        }
        val previewResult = GatewayConditionPresenter.requestPreview(next)
        if (previewResult !is TouchConnectionGrammar.Result.Advanced) { errorNote = rejectionNote(previewResult); return }
        draft = previewResult.draft
    }

    fun backToLabel() {
        GatewayConditionPresenter.cancel(draft) // PREVIEWING has committed no edge yet -> a pure discard
        draft = GatewayConditionPresenter.start(sourceNodeId, destinationNodeId)
        errorNote = null
    }

    Dialog(onDismissRequest = { GatewayConditionPresenter.cancel(draft); onDismiss() }) {
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
            Column(
                Modifier.padding(16.dp).fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (draft.state == ConnectionDraftState.PREVIEWING) {
                    Text("Preview branch", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "“approved” = the output starts with APPROVE; other conditions test the output text literally. No match takes the default edge.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HyleField(sampleOutput, { sampleOutput = it }, label = "Sample output to test", modifier = Modifier.fillMaxWidth())
                    val trialOutput = sampleOutput.ifBlank { "APPROVE looks good" }
                    val preview = GatewayConditionPresenter.previewFor(draft, existingEdges, trialOutput)
                    val draftEntry = GatewayConditionPresenter.CandidateEdge(GatewayConditionPresenter.DRAFT_KEY, draft.label, draft.conditionExpression)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (c in existingEdges + draftEntry) {
                            val chosen = c.key == preview.chosenKey
                            val isDraft = c.key == GatewayConditionPresenter.DRAFT_KEY
                            val glyph = if (chosen) "✓" else "○"
                            val name = c.label ?: c.condition ?: "(unconditioned)"
                            Text(
                                "$glyph $name" + (if (isDraft) " — this edge" else "") + (if (chosen) " — taken" else "") +
                                    (GatewayConditionPresenter.notEvaluatedNote(c.condition)?.let { " $it" } ?: ""),
                                style = if (chosen) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                                color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    GatewayConditionPresenter.notEvaluatedNote(draft.conditionExpression)?.let {
                        Text(
                            "$it. Only the listed conditions (approved, contains, equals, starts with, length, is-empty…) drive branching; this one is kept for readability only.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    errorNote?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { backToLabel() }) { Text("‹ Edit label") }
                        Row {
                            TextButton(onClick = { GatewayConditionPresenter.cancel(draft); onDismiss() }) { Text("Cancel") }
                            Spacer(Modifier.width(8.dp))
                            HylePill("Commit", onClick = {
                                val committed = GatewayConditionPresenter.commit(draft)
                                if (committed is TouchConnectionGrammar.Result.Advanced) {
                                    onCommit(draft.label, draft.conditionExpression)
                                } else {
                                    errorNote = rejectionNote(committed)
                                }
                            })
                        }
                    }
                } else {
                    Text("Branch label", style = MaterialTheme.typography.titleMedium)
                    Text("When this gateway is reached, which output takes this edge?", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HylePill("approve — when the last step begins APPROVE", onClick = { chooseLabelAndPreview("approve") })
                    HylePill("refine — otherwise", onClick = { chooseLabelAndPreview("refine") })
                    HylePill("else — default branch", onClick = { chooseLabelAndPreview("else") })
                    Text("Condition (optional)", style = MaterialTheme.typography.labelMedium)
                    // Exactly the closed set the runner evaluates (ConditionSyntax) — structured chips
                    // and fields, no free text and no patterns.
                    ConditionBuilder(initial = conditionText, onChange = { t ->
                        conditionIncomplete = t == null
                        if (t != null) conditionText = t
                    })
                    errorNote?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { GatewayConditionPresenter.cancel(draft); onDismiss() }) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

@Composable
private fun NodeConfigDialog(
    node: LoopNode,
    runnable: List<ModelSpec>,
    /** §3.4 "ports and connections shown read-only" — pre-formatted "← X (label)"/"→ Y (label)"
     *  strings; this editor's node model has real edges, not typed ports (named follow-up: no
     *  JSON Schema editor exists here yet either — the class-level scope note explains why). */
    connections: List<String>,
    onDismiss: () -> Unit,
    onExpandPrompt: () -> Unit,
    onSave: (name: String, prompt: String, modelId: String?, extraExt: Map<String, String>) -> Unit,
    // Desktop-class kit §3 parity path: same two operations as the long-press radial node menu
    // (minus Edit — this dialog IS the edit surface already open). See [loopNodeMenuItems].
    onConnect: () -> Unit,
    onDelete: () -> Unit,
) {
    var n by remember { mutableStateOf(node.label) }
    var p by remember { mutableStateOf(node.systemPrompt) }
    var model by remember { mutableStateOf(node.modelId) }
    var sideEffect by remember { mutableStateOf(node.provenanceExt["sideEffectClass"]) }
    var timeoutSeconds by remember { mutableStateOf(node.provenanceExt["timeoutSeconds"].orEmpty()) }
    var maxRetries by remember { mutableStateOf(node.provenanceExt["maxRetries"].orEmpty()) }
    var showActions by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isTask = !isEvent(node.kind) && !node.kind.name.contains("GATEWAY")
    val options = listOf("Default model") + runnable.map { (if (it.isOnDevice) "⌂ " else "☁ ") + it.displayName }
    val sideEffectOptions = listOf("Not declared") + SideEffectClass.entries.map { it.name }
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
            Column(
                Modifier.padding(16.dp).fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Edit ${node.label}", style = MaterialTheme.typography.titleMedium)
                    Box {
                        Text(
                            "⋮",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier
                                .clickable { showActions = true }
                                .padding(8.dp)
                                .semantics { contentDescription = "Node actions" },
                        )
                        HyleContextMenu(
                            expanded = showActions,
                            onDismissRequest = { showActions = false },
                            items = loopNodeMenuItems(),
                            onItemClick = { id ->
                                when (id) {
                                    "connect" -> onConnect()
                                    "delete" -> confirmDelete = true
                                }
                            },
                        )
                    }
                }
                // Destructive/publish-authority stages keep their risk badge visible regardless
                // of anything else here (§4) — glyph + label, never a color-only cue.
                if (sideEffect == SideEffectClass.DESTRUCTIVE.name) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("⚠ Destructive", style = MaterialTheme.typography.labelMedium, color = LocalHyleColors.current.violet)
                    }
                }
                HyleField(n, { n = it }, label = "Name", modifier = Modifier.fillMaxWidth())
                if (isTask) {
                    HyleField(p, { p = it }, label = "Instructions (system prompt)", singleLine = false, modifier = Modifier.fillMaxWidth())
                    if (p.length > 200) {
                        HylePill("Expand ↗", onClick = onExpandPrompt)
                    }
                    HyleDropdownField(
                        value = model?.let { id -> runnable.firstOrNull { it.id == id }?.let { (if (it.isOnDevice) "⌂ " else "☁ ") + it.displayName } } ?: "Default model",
                        options = options,
                        onSelect = { idx -> model = if (idx == 0) null else runnable[idx - 1].id },
                        label = "Model",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // §3.4's node contract fields this node model CAN carry honestly, as ext —
                    // see NODE_SHEET_EXT_KEYS. Everything else §3.4 lists (typed ports, a JSON
                    // Schema editor, verification, compensation) has no honest carrier here yet.
                    HyleDropdownField(
                        value = sideEffect ?: "Not declared",
                        options = sideEffectOptions,
                        onSelect = { idx -> sideEffect = if (idx == 0) null else sideEffectOptions[idx] },
                        label = "Side-effect class",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HyleField(timeoutSeconds, { timeoutSeconds = it.filter(Char::isDigit) }, label = "Timeout (s)", modifier = Modifier.weight(1f))
                        HyleField(maxRetries, { maxRetries = it.filter(Char::isDigit) }, label = "Max retries", modifier = Modifier.weight(1f))
                    }
                }
                if (connections.isNotEmpty()) {
                    Text("Connections", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                    for (c in connections) Text(c, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    HylePill(
                        "Done",
                        onClick = {
                            val extraExt = buildMap {
                                sideEffect?.let { put("sideEffectClass", it) }
                                if (timeoutSeconds.isNotBlank()) put("timeoutSeconds", timeoutSeconds)
                                if (maxRetries.isNotBlank()) put("maxRetries", maxRetries)
                            }
                            onSave(n, p, model, extraExt)
                        },
                    )
                }
            }
        }
    }
    // Destructive confirm (binding rule: destructive actions confirm before acting) — the
    // long-press radial menu's own Delete wedge is untouched; this is only this new parity
    // path's gate in front of the same deleteNode(id) call.
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete “${node.label}”?") },
            text = { Text("Removes the node and any edges connected to it. This can't be undone.") },
            confirmButton = {
                HylePill("Delete", onClick = { confirmDelete = false; onDelete() })
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SaveLoopDialog(initialName: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Save loop", style = MaterialTheme.typography.titleMedium)
                HyleField(name, { name = it }, label = "Name", modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    HylePill("Save", onClick = { onSave(name.ifBlank { "Untitled loop" }) })
                }
            }
        }
    }
}
