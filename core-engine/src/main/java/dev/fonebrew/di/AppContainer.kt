package dev.fonebrew.di

import android.content.Context
import androidx.room.Room
import dev.fonebrew.core_engine.BuildConfig
import dev.fonebrew.data.AppDatabase
import dev.fonebrew.data.DownloadCenter
import dev.fonebrew.data.ImageProviderStore
import dev.fonebrew.data.ImageStore
import dev.fonebrew.data.KvCacheStore
import dev.fonebrew.data.LocalModelStore
import dev.fonebrew.data.MIGRATION_10_11
import dev.fonebrew.data.MessageTreeRepository
import dev.fonebrew.data.ModelDownloader
import dev.fonebrew.data.ProviderStore
import dev.fonebrew.data.SdModelStore
import dev.fonebrew.data.SessionStore
import dev.fonebrew.data.ApkInstaller
import dev.fonebrew.data.BuildsRepo
import dev.fonebrew.data.SharedIntake
import dev.fonebrew.embedding.Embedder
import dev.fonebrew.embedding.EmbeddingLogger
import dev.fonebrew.embedding.PlaceholderEmbedder
import dev.fonebrew.inference.EchoInferenceEngine
import dev.fonebrew.inference.EngineProvider
import dev.fonebrew.inference.InferenceEngine
import dev.fonebrew.inference.ModelRegistry
import dev.fonebrew.inference.echoDevSpecs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Manual, constructor-based dependency wiring — deliberately no annotation-
 * processor DI framework (Hilt/Dagger). The legibility thesis (handoff §0)
 * favours wiring you can read top-to-bottom over generated magic, and it keeps
 * the build surface small.
 *
 * Single instance held by [dev.fonebrew.FonebrewApp].
 */
class AppContainer(context: Context) {
    private val app: Context = context.applicationContext

    // POLICY (data-loss-fix lane — the #1 blocking bug across two prior audits):
    // fallbackToDestructiveMigration() silently WIPES the user's entire append-only message
    // tree on every schema bump. It is retired as of v11 (dev.fonebrew.data.MIGRATION_10_11)
    // and must never come back. Every future @Database version bump on AppDatabase MUST ship:
    //   1. Its own real androidx.room.migration.Migration object in Migrations.kt (a genuine
    //      no-op is fine when the bump adds nothing that needs data moved — see
    //      MIGRATION_10_11's own KDoc for when that's legitimate).
    //   2. A migration test (see src/test/java/dev/fonebrew/data/AppDatabaseMigrationTest.kt)
    //      that builds a database at the prior version with representative rows and asserts
    //      they survive the migration to the new version.
    //   3. An entry in .addMigrations(...) below — never fallbackToDestructiveMigration().
    // exportSchema = true on AppDatabase (core-engine/schemas/) is what makes (2) possible at
    // all; keep every version's exported schema JSON committed, including this one's.
    private val database: AppDatabase = Room.databaseBuilder(
        context.applicationContext,
        AppDatabase::class.java,
        AppDatabase.NAME,
    ).addMigrations(MIGRATION_10_11).build()

    val repository: MessageTreeRepository = MessageTreeRepository(
        nodes = database.messageNodeDao(),
        tokenCounts = database.tokenCountDao(),
        embeddings = database.embeddingDao(),
    )

    /** Usage ledger (Doc 01 §10 / Doc 07): on-device, append-only; backs the Myself views.
     *  Implements [dev.fonebrew.ui.state.LedgerSource]; capture writer hooks in later. */
    val ledgerStore: dev.fonebrew.data.LedgerStore =
        dev.fonebrew.data.LedgerStore(database.ledgerDao(), moneySince = { pricingStore.moneySince })

    /** Fonebrew handoff-pack WP-2: append-only receipt store (FB-RAT-COM-006). Same on-device,
     *  no-telemetry shape as [ledgerStore] — see docs/ratified/COMMON_CONVENTIONS.md and
     *  HANDOFF_STATE.md. No consumer wired in yet; later work packages (execution receipts,
     *  import receipts, loop activation receipts) call [dev.fonebrew.data.ReceiptStore.append]. */
    val receiptStore: dev.fonebrew.data.ReceiptStore =
        dev.fonebrew.data.ReceiptStore(database.receiptDao())

    /** Fonebrew handoff-pack WP-3: Workspace Kernel journal (FB-RAT-WS-003/005) + the LOCAL
     *  provider (FB-RAT-WS-002/004). No consumer wired in yet -- WP-3 is the domain/data layer;
     *  wiring into the live IDE surfaces (Develop tab, RepoWorkLoop) is a later work package's
     *  job per docs/ratified/WORKSPACE_KERNEL_SPEC.md's own scope note.
     *
     *  PARKED (2026-09-15): re-verified still unread — built + JVM-tested, no reader anywhere in
     *  the app. Awaits the Develop-tab workspace surface that would open buffers through this
     *  journal/provider pair. Both are lazy now so a plain chat session never pays for Room DAOs
     *  / filesDir it never touches (their constructors are side-effect-free — verified against
     *  [dev.fonebrew.data.RoomWorkspaceJournal] / [dev.fonebrew.domain.workspace.LocalWorkspaceProvider]
     *  themselves). See docs/STATE.md's "Parked substrate" section. */
    val workspaceJournal: dev.fonebrew.data.RoomWorkspaceJournal by lazy {
        dev.fonebrew.data.RoomWorkspaceJournal(
            journalDao = database.bufferJournalDao(),
            snapshotDao = database.recoverySnapshotDao(),
            registryDao = database.bufferRegistryDao(),
        )
    }

    val localWorkspaceProvider: dev.fonebrew.domain.workspace.LocalWorkspaceProvider by lazy {
        dev.fonebrew.domain.workspace.LocalWorkspaceProvider(context.applicationContext.filesDir)
    }

    /** Fonebrew handoff-pack WP-6: workspace-buffer lexical search, wiring the existing real
     *  LexicalSearch engine (already used for conversation search, data/search/) into the
     *  Workspace Kernel via WorkspaceSearchProjector. Deliberately in-memory, not a new
     *  SQLDelight table -- see WorkspaceSearchIndex's own doc comment. No consumer wired in yet;
     *  a future Develop-tab search surface calls .index()/.search() as buffers open/save. The
     *  semantic stage stays the real, honest default (disabled) until an embedder ships.
     *
     *  PARKED (2026-09-15): re-verified still unread. [workspaceSearchIndex] is lazy now — its
     *  constructor is side-effect-free (a bare `ConcurrentHashMap`), so nothing is indexed until
     *  a Develop-tab search surface exists to call it. [semanticSearchProvider] stays a plain val,
     *  not lazy: [dev.fonebrew.domain.search.DisabledSemanticSearchProvider] is a Kotlin `object`
     *  reference (no construction to defer), and it stays placeholder-blocked on the real
     *  on-device embedder replacing [dev.fonebrew.embedding.PlaceholderEmbedder]
     *  (owner-blocked, docs/STATE.md §4) regardless. See docs/STATE.md's "Parked substrate"
     *  section. */
    val workspaceSearchIndex: dev.fonebrew.domain.search.WorkspaceSearchIndex by lazy {
        dev.fonebrew.domain.search.WorkspaceSearchIndex()
    }
    val semanticSearchProvider: dev.fonebrew.domain.search.SemanticSearchProvider by lazy {
        dev.fonebrew.data.search.semantic.EmbeddingSemanticSearchProvider(semanticSearchService)
    }

    /** Fonebrew handoff-pack WP-4: the real authority policy engine (default-deny, no transitive
     *  delegation, purpose/target/time binding -- docs/ratified/CAPABILITY_AUTHORITY_MODEL.md).
     *  Grant/principal storage is in-memory only this pass (no consumer or persistence need yet,
     *  same "no consumer wired in yet" note WP-2/WP-3 each left for similar pieces); decisions
     *  are audited through [receiptStore] via [dev.fonebrew.domain.authority.AuditedAuthorityEngine]. */
    val grantStore: dev.fonebrew.domain.authority.InMemoryGrantStore = dev.fonebrew.domain.authority.InMemoryGrantStore()
    val principalStore: dev.fonebrew.domain.authority.InMemoryPrincipalStore = dev.fonebrew.domain.authority.InMemoryPrincipalStore()
    val authorityEngine: dev.fonebrew.domain.authority.AuditedAuthorityEngine =
        dev.fonebrew.domain.authority.AuditedAuthorityEngine(
            engine = dev.fonebrew.domain.authority.AuthorityEngine(
                grants = grantStore, principals = principalStore, policyVersion = "1.0.0"
            ),
            receiptStore = receiptStore,
            producer = dev.fonebrew.contracts.common.ProducerRef(name = "core-engine", version = "1.0.0"),
        )

    /** The one root-of-authority [dev.fonebrew.contracts.authority.Principal] this app has --
     *  every grant [dev.fonebrew.ui.develop.RunFacet] issues is scoped to this id. Seeded once,
     *  in-memory (matches [grantStore]/[principalStore] themselves -- no persistence need yet,
     *  same "no consumer wired in yet" pattern this file used before something needed it). */
    /** The agent and Loops are not "you": a grant the user gave themselves never covers them. */
    val agentPrincipal: dev.fonebrew.contracts.authority.Principal = dev.fonebrew.contracts.authority.Principal(
        principalId = "agent.local", kind = dev.fonebrew.contracts.authority.PrincipalKind.LOCAL_AGENT_PERSONA, displayName = "The agent",
        parentPrincipalId = "user.local", status = dev.fonebrew.contracts.authority.PrincipalStatus.ACTIVE, createdAtUtc = java.time.Instant.now(),
    ).also { principalStore.add(it) }
    val loopPrincipal: dev.fonebrew.contracts.authority.Principal = dev.fonebrew.contracts.authority.Principal(
        principalId = "loop.local", kind = dev.fonebrew.contracts.authority.PrincipalKind.LOOP_RUN, displayName = "Loops",
        parentPrincipalId = "user.local", status = dev.fonebrew.contracts.authority.PrincipalStatus.ACTIVE, createdAtUtc = java.time.Instant.now(),
    ).also { principalStore.add(it) }

    val localUserPrincipal: dev.fonebrew.contracts.authority.Principal = dev.fonebrew.contracts.authority.Principal(
        principalId = "user.local",
        kind = dev.fonebrew.contracts.authority.PrincipalKind.USER,
        displayName = "You",
        parentPrincipalId = null,
        status = dev.fonebrew.contracts.authority.PrincipalStatus.ACTIVE,
        createdAtUtc = java.time.Instant.now(),
    ).also { principalStore.add(it) }

    /** WP-4: reference (non-Keystore) secret-handle broker -- see that class's own doc comment
     *  for why a real Keystore-backed implementation is owner-verified, not built here.
     *
     *  PARKED (2026-09-15): re-verified still unread — the live Develop -> Run authority chain
     *  below ([authorityEngine] / [grantStore] / [localExecutionProvider] / [runSessionDriver])
     *  never reaches into this broker, it only exists as the WP-4 reference implementation.
     *  Lazy so an unused empty map isn't allocated on every app start (constructor is
     *  side-effect-free). Awaits a real `security/KeystoreSecret.kt`-backed
     *  [dev.fonebrew.domain.authority.SecretHandleBroker] swapped in here once a caller needs
     *  purpose-bound secret resolution (binding rule 5). See docs/STATE.md's "Parked substrate"
     *  section. */
    val secretHandleBroker: dev.fonebrew.domain.authority.InMemorySecretHandleBroker by lazy {
        dev.fonebrew.domain.authority.InMemorySecretHandleBroker(emptyMap())
    }

    /** WP-4/WP-5: the LOCAL_ANDROID/SSH_HOST/CI ExecutionProviders. Consumed by
     *  [runSessionDriver] below (Develop -> Run facet) -- the "no consumer wired in yet" note
     *  this line used to carry is resolved; see that driver's own doc comment for the full path
     *  (authority check -> provider -> receipt). [localExecutionProvider] is the one true
     *  singleton (stateless besides its own run bookkeeping); SSH/CI providers are per-target by
     *  construction (a distinct host each), so [runSessionDriver] builds those itself rather than
     *  this file baking in one host. */
    val localExecutionProvider: dev.fonebrew.domain.execution.LocalProcessExecutionProvider by lazy {
        dev.fonebrew.domain.execution.LocalProcessExecutionProvider(
            // commands from the app may only run inside project trees and the terminal home (canonical-path checked)
            allowedRoots = listOf(java.io.File(context.applicationContext.filesDir, "projects/trees"), java.io.File(context.applicationContext.filesDir, "terminal/home")),
            journal = runJournal,
        )
    }

    /** Durable memory of started runs: what lets a relaunched app say what a job is REALLY doing. */
    val runJournal: dev.fonebrew.data.execution.FileRunJournal by lazy {
        // Every command used to leave all it printed here, up to 8 MB, and nothing ever read it.
        java.io.File(context.applicationContext.filesDir, "runs/logs").deleteRecursively()
        dev.fonebrew.data.execution.FileRunJournal(java.io.File(context.applicationContext.filesDir, "runs/journal"))
    }

    /** The one RUN_COMMAND hop into the user's Termux (correlated, nonce-checked; runtime owner-verified). */
    val termuxTransport: dev.fonebrew.data.runtime.AndroidTermuxTransport by lazy { dev.fonebrew.data.runtime.AndroidTermuxTransport(context.applicationContext) }
    val termuxJobRunner: dev.fonebrew.domain.runtime.termux.TermuxJobRunner by lazy { dev.fonebrew.domain.runtime.termux.TermuxJobRunner(termuxTransport) }
    val termuxExecutionProvider: dev.fonebrew.domain.execution.TermuxExecutionProvider by lazy {
        dev.fonebrew.domain.execution.TermuxExecutionProvider(
            runner = termuxJobRunner, readiness = termuxTransport::readiness, journal = runJournal,
            architecture = { runtimeProfiles.termuxReceipt.value?.architecture ?: "aarch64" },
        )
    }
    val workspaceMirror: dev.fonebrew.domain.runtime.termux.WorkspaceMirror by lazy { dev.fonebrew.domain.runtime.termux.WorkspaceMirror(termuxTransport) }

    /** What Termux can actually do, as last observed (fresh for 30 minutes; every capability earned by its own check). */
    val runtimeProfiles: dev.fonebrew.domain.runtime.RuntimeProfileRegistry by lazy {
        val health = dev.fonebrew.data.runtime.AndroidRuntimeHealthProbe(context.applicationContext)
        dev.fonebrew.domain.runtime.RuntimeProfileRegistry(
            readinessHint = { (termuxTransport.readiness() as? dev.fonebrew.domain.execution.TermuxExecutionProvider.Readiness.NotReady)?.why },
            probe = {
                val r = termuxTransport.run(dev.fonebrew.domain.runtime.termux.TermuxRun(dev.fonebrew.domain.runtime.termux.TermuxPaths.SH, listOf("-c", dev.fonebrew.domain.runtime.termux.TermuxProbe.SCRIPT), timeoutMs = 120_000))
                if (r.ok) dev.fonebrew.domain.runtime.termux.TermuxProbe.parse(r.stdout) else null
            },
            health = { health.inspect().let { dev.fonebrew.domain.runtime.RuntimeProfileRegistry.RuntimeHealth(it.batteryPercent, it.charging, it.thermalState) } },
        )
    }

    /** For the agent and Loops: runs a command under THEIR principal (never the user's), through the same guarded launcher. */
    val commandService: dev.fonebrew.data.execution.ProjectCommandService by lazy {
        dev.fonebrew.data.execution.ProjectCommandService(projectRegistry, ::projectWorkspace, projectRunner) { runSessionDriver.grantForOneStart(it) }
    }

    /** The commands each loop may run, as the person said. On this phone only. */
    val loopCommandYes: dev.fonebrew.data.loop.LoopCommandYes by lazy {
        dev.fonebrew.data.loop.LoopCommandYes(java.io.File(context.applicationContext.filesDir, "loops/commands-allowed.json"))
    }

    /** Runs a command IN a project (this phone: its directory; Termux: a mirrored per-run copy), only ever through the guarded launcher. */
    val projectRunner: dev.fonebrew.domain.execution.ProjectRunner by lazy {
        dev.fonebrew.domain.execution.ProjectRunner(
            launcher = { req, c -> runSessionDriver.launch(req, c) }, preflight = { req -> runSessionDriver.preflight(req) }, mirror = workspaceMirror,
            away = awayRuns, hold = ::keepAlive,
        )
    }
    private val awayRuns by lazy { dev.fonebrew.data.execution.FileAwayRuns(java.io.File(context.applicationContext.filesDir, "runs/away")) }

    /** Files of Termux runs that were still there when the app was closed. With none, this reaches nobody. */
    fun bringRunsBack() { workScope.launch {
        if (awayRuns.all().isNotEmpty()) projectRunner.takeUp(
            projectOf = { id -> projectRegistry.find(id)?.let { dev.fonebrew.domain.execution.ProjectRef(it.name, projectRegistry.directoryOf(it).absolutePath, projectWorkspace(it)) } },
            endedAs = { id -> runJournal.get(id)?.finalState?.let { s -> runCatching { dev.fonebrew.contracts.execution.ExecutionExitState.valueOf(s) }.getOrNull() } },
            reconnect = { token -> termuxExecutionProvider.reconnect(dev.fonebrew.contracts.execution.ReconnectTokenHandle(token))?.let { dev.fonebrew.domain.execution.Launch.Started(it, termuxExecutionProvider) } },
        )
    } }

    // Placeholder until the Phase 2 local embedder lands (§5b). Cold-start
    // logging is live regardless (§5c).
    val embedder: Embedder = PlaceholderEmbedder()

    val embeddingLogger: EmbeddingLogger = EmbeddingLogger(embedder, repository)

    /**
     * The echo stand-in runs the chat loop without the native library; it backs
     * every ECHO_DEV model in the registry. The real LlamaCppEngine takes over
     * for LOCAL_GGUF models once the native build is enabled.
     */
    private val echoEngine: InferenceEngine = EchoInferenceEngine()

    /** Cloud provider configs + encrypted API keys (Android Keystore). */
    val providerStore: ProviderStore = ProviderStore(context)

    /** Downloaded GGUF models on this device. */
    val localModelStore: LocalModelStore = LocalModelStore(context)

    val modelDownloader: ModelDownloader =
        ModelDownloader(localModelStore.dir) { localModelStore.refresh() }

    /** Process-wide downloads (LLM + SD): survive screen changes, feed the FGS notification. */
    val downloadCenter: DownloadCenter = DownloadCenter(context.applicationContext)

    /** KV-cache session snapshots for fast branch resume (§8.3). */
    val kvCacheStore: KvCacheStore = KvCacheStore(context)

    /** Image generation (§4c): saved images + watched image-provider configs. */
    val imageStore: ImageStore = ImageStore(context)
    val imageProviderStore: ImageProviderStore = ImageProviderStore(context)

    /** User-node photo/file attachments (daily-driver.md W1 — vision input): downscaled
     *  copies saved to filesDir/attachments/, same shape as [imageStore]. */
    val attachmentStore: dev.fonebrew.data.AttachmentStore = dev.fonebrew.data.AttachmentStore(context)

    /** The documents you have added, for chats to answer from and loops to work from. */
    val documentStore: dev.fonebrew.data.docs.DocumentStore by lazy {
        dev.fonebrew.data.docs.DocumentStore(
            root = java.io.File(context.filesDir, "documents"),
            cache = java.io.File(context.cacheDir, "documents"),
            reader = dev.fonebrew.domain.docs.DocumentReader(
                dev.fonebrew.data.docs.PdfBoxPages(context), dev.fonebrew.data.docs.PhotoPages(),
            ),
        )
    }

    /** 3D object generation/import (docs/design/objects-3d.md): saved model files + watched
     *  3D-cloud-provider configs — same shape as the image pair above. */
    val object3dStore: dev.fonebrew.data.Object3dStore = dev.fonebrew.data.Object3dStore(context)
    val object3dProviderStore: dev.fonebrew.data.Object3dProviderStore = dev.fonebrew.data.Object3dProviderStore(context)
    /** Themes added from a file. */
    val installedThemes: dev.fonebrew.data.InstalledThemes by lazy { dev.fonebrew.data.InstalledThemes(java.io.File(context.filesDir, "themes")) }
    val videoProviderStore: dev.fonebrew.data.video.VideoProviderStore by lazy { dev.fonebrew.data.video.VideoProviderStore(context) }
    /** Videos being made by a provider the person added, and the ones that are here. */
    val videoJobs: dev.fonebrew.data.video.VideoJobs by lazy {
        val app = context.applicationContext
        dev.fonebrew.data.video.VideoJobs(
            java.io.File(app.filesDir, "videos"), syncScope, { videoProviderStore.key(it) }, { dev.fonebrew.inference.video.OkHttpVideoNet(it) }, backgroundJobs,
            { on -> if (on) dev.fonebrew.service.GenerationService.start(app, "video") else dev.fonebrew.service.GenerationService.stop(app, "video") },
        )
    }

    /** Content routed in from share / process-text / assist (§7). */
    val sharedIntake: SharedIntake = SharedIntake()

    /** The shared Regular/asoc choice (`com.asystemofcells:interaction-mode`). Rooms (asoc) are how
     *  Fonebrew opens until someone picks tabs, so the module's `legacySignal`, its own way to say
     *  "this install lives in rooms", is always on. An explicit choice still wins. */
    val interactionModeStore: com.asystemofcells.interactionmode.InteractionModeStore =
        com.asystemofcells.interactionmode.PrefsInteractionModeStore(
            prefs = context.applicationContext.getSharedPreferences("fonebrew.interaction_mode", Context.MODE_PRIVATE),
            legacySignal = true,
        )

    /** Compose-observable wrapper over [interactionModeStore] — see
     *  [dev.fonebrew.data.InteractionModeBridge]'s own KDoc for why this exists on top of a
     *  store the shared module deliberately ships without a `Flow`. [dev.fonebrew.ui.AppRoot]
     *  reads this to branch ASOC → [dev.fonebrew.ui.spatial.SpatialRoot] / REGULAR →
     *  [dev.fonebrew.ui.regular.RegularShell], recomposing immediately when Settings → General's
     *  "Interaction style" picker calls [dev.fonebrew.data.InteractionModeBridge.setMode]. */
    val interactionMode: dev.fonebrew.data.InteractionModeBridge =
        dev.fonebrew.data.InteractionModeBridge(interactionModeStore)

    /** Where the user was (leaf/model) + small UI prefs — survives process death. */
    val sessionStore: SessionStore = SessionStore(context, modeProvider = { interactionMode.mode.value })

    /** Conversations room source (Doc 02): folds the tree + session (stars/projects/opens) +
     *  ledger into the room's row model. Implements [dev.fonebrew.ui.state.ConversationsSource];
     *  consumed by a [dev.fonebrew.ui.state.ConversationsViewModel] once the room is mounted.
     *
     *  PARKED (2026-09-15): re-verified still unread — that ViewModel/room still doesn't exist.
     *  Lazy so it costs nothing until the Conversations room actually mounts (constructor just
     *  stores its three collaborators, no side effects). See docs/STATE.md's "Parked substrate"
     *  section. */
    val conversationsSource: dev.fonebrew.data.ConversationsStore by lazy {
        dev.fonebrew.data.ConversationsStore(repository, sessionStore, ledgerStore)
    }

    /** User-set per-model prices (Cost epic G1/P2). Reads price a finished cloud turn. */
    val pricingStore: dev.fonebrew.data.PricingStore = dev.fonebrew.data.PricingStore(context)

    /** Project-room notes (local-first, plain text). */
    val notesStore: dev.fonebrew.data.NotesStore = dev.fonebrew.data.NotesStore(context)
    val incidentsStore: dev.fonebrew.data.IncidentsStore = dev.fonebrew.data.IncidentsStore(context)
    val councilStore: dev.fonebrew.data.CouncilStore = dev.fonebrew.data.CouncilStore(context)

    /** The Task substrate (free floor's To-do; paid Board/List/Waterfall lenses read the
     *  same table, CORE_PHASES.md P1). */
    val taskStore: dev.fonebrew.data.TaskStore = dev.fonebrew.data.TaskStore(database.taskDao())


    /** The Conversation Instrument's data gateway (verdicts, message-level bookmarks, versions,
     *  compaction directives, ghost branches, form state — STUDIO_UX_SPEC.md §5.1). */
    val curationStore: dev.fonebrew.data.CurationStore = dev.fonebrew.data.CurationStore(
        database.verdictDao(),
        database.messageBookmarkDao(),
        database.versionDao(),
        database.compactionDirectiveDao(),
        database.ghostBranchDao(),
        database.formStateDao(),
    )

    /** THREAD_TOPOLOGY_PLAN.md WP1's thread-topology stores: retroactive markers (chapters,
     *  session starts) and delegation ("choose for me") records, both shaped like
     *  [curationStore] — fronting their own Room tables (`thread_markers`/`delegation_events`,
     *  AppDatabase v9), never writing to MessageNode.metadata. */
    val threadMarkerStore: dev.fonebrew.data.ThreadMarkerStore =
        dev.fonebrew.data.ThreadMarkerStore(database.threadMarkerDao())
    val delegationStore: dev.fonebrew.data.DelegationStore =
        dev.fonebrew.data.DelegationStore(database.delegationEventDao())

    /** The Aarso event log's write side (STUDIO_UX_SPEC.md §10) — off by default, per-signal
     *  toggles; see [dev.fonebrew.domain.mirror.AarsoCaptureSettings]. No settings UI exists yet to
     *  flip these on, so [aarsoCaptureSettings] currently always resolves to
     *  [dev.fonebrew.domain.mirror.AarsoCaptureSettings.OFF] — wiring a real toggle is a named
     *  follow-up, not a silent gap: the log is inert (writes nothing) until one exists. */
    private var aarsoCaptureSettings: dev.fonebrew.domain.mirror.AarsoCaptureSettings =
        dev.fonebrew.domain.mirror.AarsoCaptureSettings.OFF
    val aarsoEventLog: dev.fonebrew.domain.mirror.AarsoEventLog = dev.fonebrew.domain.mirror.AarsoEventLog(
        sink = dev.fonebrew.data.AarsoFileEventSink.forContext(context),
        settings = { aarsoCaptureSettings },
    )

    /** THREAD_TOPOLOGY_PLAN.md WP8: the shared "record twice" writer (queryable [delegationStore]
     *  row + inert [aarsoEventLog] line) for every "choose for me" surface — [dev.fonebrew.ui.ChatViewModel]
     *  and [dev.fonebrew.ui.loops.LoopRoom] (the `GATEWAY_AUTO` surface) both use this one instance
     *  rather than duplicating the two-write sequence. See [dev.fonebrew.data.DelegationRecorder]'s KDoc. */
    val delegationRecorder: dev.fonebrew.data.DelegationRecorder =
        dev.fonebrew.data.DelegationRecorder(delegationStore, aarsoEventLog)

    /** THREAD_TOPOLOGY_PLAN.md WP9: the graph observer, gated by [sessionStore]'s
     *  `observerEnabled` toggle (default off — owner decision 5). Reads [repository]/
     *  [threadMarkerStore]/[delegationStore] only, never [aarsoEventLog] (binding constraint 3).
     *  No consumer wired in yet — WP10's observer remark card is the first UI reader; this exists
     *  so the substrate is real ahead of that surface, same "no consumer wired in yet" pattern
     *  this file uses throughout. */
    val threadObserver: dev.fonebrew.data.ThreadObserver = dev.fonebrew.data.ThreadObserver(
        repository = repository,
        markerStore = threadMarkerStore,
        delegationStore = delegationStore,
        enabled = { sessionStore.observerEnabled.value },
    )

    /** The free-tier guide (bundled JSON, Nooz-refreshed) + per-provider free-tier usage. */
    val freeTierStore: dev.fonebrew.data.FreeTierStore = dev.fonebrew.data.FreeTierStore(context)
    val freeTierUsageStore: dev.fonebrew.data.FreeTierUsageStore = dev.fonebrew.data.FreeTierUsageStore(context)
    /** Consented online refresh of the free-tier guide (never automatic without opt-in). */
    val freeTierUpdater: dev.fonebrew.data.FreeTierUpdater = dev.fonebrew.data.FreeTierUpdater(context)

    /** The shared model catalog (bundled JSON, Nooz-refreshed — see docs/STATE.md): one-click
     *  download entries for chat GGUFs and SD checkpoints alike. Fonebrew no longer hand-maintains
     *  its own model list. */
    val modelCatalogStore: dev.fonebrew.data.ModelCatalogStore = dev.fonebrew.data.ModelCatalogStore(context)
    /** Fetches the newest model list when the owner asks for it ("This list", under the models). Lazy so
     *  its `OkHttpClient()` isn't made on every app start. */
    val modelCatalogUpdater: dev.fonebrew.data.ModelCatalogUpdater by lazy { dev.fonebrew.data.ModelCatalogUpdater(context) }

    /** Saved Loops (visual-editor definitions as BPMN + lifecycle envelope). */
    val loopStore: dev.fonebrew.data.LoopStore = dev.fonebrew.data.LoopStore(context)

    // One-time seed of the curated Loop patterns (LoopCatalog: MoA, self-consistency, reflexion,
    // debate) so a fresh install's Loops list isn't empty. Gated by SessionStore's persisted
    // flag, not list emptiness -- see LoopCatalogSeeder's KDoc. Same synchronous SharedPreferences
    // path every other store already takes in this constructor; nothing here is suspend/blocking.
    init {
        dev.fonebrew.domain.loop.LoopCatalogSeeder.seedIfNeeded(
            alreadySeeded = sessionStore.loopCatalogSeeded.value,
            markSeeded = { sessionStore.setLoopCatalogSeeded() },
            save = { loopStore.save(it) },
        )
        dev.fonebrew.domain.loop.LoopCatalogSeeder.correct(loopStore.loops.value) { loopStore.save(it) }
    }

    /** Loops being worked on, with changes that aren't saved yet. On this phone only. */
    val loopDrafts: dev.fonebrew.data.LoopDraftStore by lazy { dev.fonebrew.data.LoopDraftStore(context, loopStore) }

    /** Connected Git hosts (watched) + their Keystore-encrypted tokens, and the
     *  thin REST transport that talks only to the user's host. */
    val gitHostStore: dev.fonebrew.data.GitHostStore = dev.fonebrew.data.GitHostStore(context)
    val gitTransport: dev.fonebrew.data.GitTransport = dev.fonebrew.data.GitTransport()
    /** The newest version of each connected repository, for hosts read and written with Git alone. */
    val gitMirrors: dev.fonebrew.data.GitMirrors by lazy {
        dev.fonebrew.data.GitMirrors(java.io.File(context.applicationContext.cacheDir, "git")) { host, token ->
            gitClientWith(dev.fonebrew.data.gitcore.GitHostCredentialProvider({ listOf(host) }, { token }))
        }
    }
    /** For work a person started that goes on after they leave the screen: sending and bringing back chats. */
    val syncScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    val nodePages: dev.fonebrew.domain.sync.NodePages by lazy { dev.fonebrew.data.RoomNodePages(database.nodeSyncDao(), repository) }
    val gitBackup: dev.fonebrew.data.GitBackup by lazy { dev.fonebrew.data.GitBackup(nodePages, gitMirrors, chatReaders) }
    /** Who can read the repository that chats go to, looked at before each send. */
    val chatReaders: dev.fonebrew.domain.backup.ChatRepoReaders by lazy {
        val stranger = dev.fonebrew.domain.gitcore.client.GitClient(
            dev.fonebrew.domain.gitcore.JvmFileSystem(), dev.fonebrew.data.gitcore.GitTransports(credentials = dev.fonebrew.domain.gitcore.transport.CredentialProvider.NONE),
        )
        dev.fonebrew.domain.backup.ChatRepoReaders({ r -> gitTransport.execute(r).let { it.code to it.body } }, gitHostStore::agreedReaders) { stranger.lsRemote(it) }
    }
    val gitBrowse: dev.fonebrew.data.GitBrowse by lazy { dev.fonebrew.data.GitBrowse(gitTransport, gitMirrors) }
    /** HTTPS logins, SSH keys and the pending host-key decision for project Git (Keystore-encrypted). */
    val gitAccessStore: dev.fonebrew.data.project.GitAccessStore by lazy { dev.fonebrew.data.project.GitAccessStore(context) }

    /** The real git engine's network facade (clone/fetch/pull/push; docs/design/git-transport.md).
     *  HTTPS credentials come ONLY after a 401, per exact host: first the connected Git hosts' tokens
     *  ([gitHostStore]), then the saved logins ([gitAccessStore]), and the next one when one is refused. SSH uses the saved keys, and a host
     *  key is trusted only when pinned in [remoteHostStore]'s known hosts (the same record SSH terminals
     *  use); an unknown or CHANGED key is refused and surfaced through [gitAccessStore.pendingTrust] for
     *  the user to decide. Runtime is owner-verified. */
    val gitClient: dev.fonebrew.domain.gitcore.client.GitClient by lazy {
        gitClientWith(dev.fonebrew.data.gitcore.GitHostCredentialProvider({ gitHostStore.hosts.value }, { gitHostStore.token(it) }))
    }

    private fun gitClientWith(tokens: dev.fonebrew.domain.gitcore.transport.CredentialProvider) =
        dev.fonebrew.domain.gitcore.client.GitClient(
            dev.fonebrew.domain.gitcore.JvmFileSystem(),
            dev.fonebrew.data.gitcore.GitTransports(
                credentials = dev.fonebrew.domain.project.ChainedCredentialProvider(
                    tokens,
                    dev.fonebrew.domain.project.SavedHttpsCredentialProvider({ gitAccessStore.logins.value }, { gitAccessStore.loginSecret(it) }),
                ),
                sshKeys = dev.fonebrew.domain.project.SavedSshKeyProvider({ gitAccessStore.keys.value }, { gitAccessStore.keyMaterial(it) }),
                knownHosts = { remoteHostStore.knownHosts.value },
                hostKeyPolicy = dev.fonebrew.domain.project.PromptingHostKeyPolicy { gitAccessStore.setPendingTrust(it) },
            ),
        )

    /** Projects: Git working trees in app-private storage (not shared storage; see ProjectWorkspace). */
    val projectRegistry: dev.fonebrew.data.project.ProjectRegistry by lazy {
        dev.fonebrew.data.project.ProjectRegistry(java.io.File(context.applicationContext.filesDir, "projects")).also { r -> r.leftovers().takeIf { it.isNotEmpty() }?.let { old -> workScope.launch(kotlinx.coroutines.Dispatchers.IO) { r.clear(old) } } }
    }
    private val draftsDir = java.io.File(context.applicationContext.filesDir, "projects/drafts")
    /** Crash journal for a project's unsaved editor buffers; lives beside, never inside, the working trees. */
    fun draftJournal(p: dev.fonebrew.data.project.ProjectRecord): dev.fonebrew.data.project.FileDraftJournal =
        dev.fonebrew.data.project.FileDraftJournal(java.io.File(draftsDir, p.id), shared = draftsDir) { d ->
            // From when all projects shared one folder. With one project there is nobody else's it could be.
            projectRegistry.projects.value.size == 1 || d.baseRevision != null && runCatching { projectWorkspace(p).revisionOf(d.path) }.getOrNull() == d.baseRevision
        }
    /** The Projects tab's own state. It outlives the screen, so leaving the tab loses neither the project nor the open file. */
    val projectDesk: dev.fonebrew.ui.develop.project.ProjectController by lazy {
        dev.fonebrew.ui.develop.project.ProjectController(
            workScope, projectRegistry, projectGit, gitAccessStore, ::projectWorkspace, ::draftJournal,
            dev.fonebrew.data.project.ProjectPlaceStore(java.io.File(context.applicationContext.filesDir, "projects/place.json")),
            filesOf = ::projectFiles, whenGone = { p -> auditBook.value = auditBook.value.forget(p.id); projectSuggestions.forget(p); projectAgentWork.forget(p.id) },
            agentOn = { id -> projectAgentWork.worksOn(id) },
            hold = { on -> keepAlive("project", on) },
        )
    }
    /** What a person may do by hand to a project's files. Its trash is beside the working trees, where no search or commit sees it. */
    private fun projectFiles(p: dev.fonebrew.data.project.ProjectRecord) = dev.fonebrew.domain.project.ProjectFiles(
        p.id, p.name, projectRegistry.directoryOf(p), dev.fonebrew.domain.workspace.files.Trash(projectRegistry.trashOf(p)), draftJournal(p),
    )
    /** Android may close an app that is out of sight at any moment, except while [who] is holding this. */
    fun keepAlive(who: String, on: Boolean) = if (on) dev.fonebrew.service.GenerationService.start(app, who) else dev.fonebrew.service.GenerationService.stop(app, who)
    /** "Use my own key" was pressed, so Settings opens where a key goes in. */
    val ownKeyWanted = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Writing to a board, over the network and over the cable, and publishing what an agent made. */
    val boardWork by lazy { dev.fonebrew.ui.develop.PageWork<Unit> { keepAlive("board", it) } }
    val cableWork by lazy { dev.fonebrew.ui.develop.PageWork<Unit> { keepAlive("cable", it) } }
    val publishWork by lazy { dev.fonebrew.ui.develop.PageWork<dev.fonebrew.ui.develop.Published> { keepAlive("publish", it) } }
    /** What the Run panel started. It goes on, and stays to be seen, when its page is left. */
    val panelRun: dev.fonebrew.ui.develop.PanelRun by lazy { dev.fonebrew.ui.develop.PanelRun(workScope) { keepAlive("panel run", it) } }
    /** What to ask the agent about a project, by its id, until that project's agent page has taken it up. */
    val forTheAgent = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)
    /** How the checks under Develop, Audit went, for as long as the app runs. */
    val auditBook = kotlinx.coroutines.flow.MutableStateFlow(dev.fonebrew.domain.audit.AuditBook())
    /** The single door for project Git: Develop → Project and the agent's git_* tools both call this. */
    val projectGit: dev.fonebrew.domain.project.ProjectGit by lazy { dev.fonebrew.domain.project.ProjectGit(gitClient) }
    fun projectWorkspace(p: dev.fonebrew.data.project.ProjectRecord): dev.fonebrew.domain.project.ProjectWorkspace =
        dev.fonebrew.data.project.PrivateProjectWorkspace(p.id, projectRegistry.directoryOf(p))
    /** Commits a file changed by hand in the Git host browser. */
    val gitFileCommit: dev.fonebrew.data.GitFileCommit by lazy {
        val publisher = dev.fonebrew.data.AgentPublisher(gitTransport, mirrors = gitMirrors)
        dev.fonebrew.data.GitFileCommit({ h, t -> dev.fonebrew.data.agentRepoFor(gitTransport, gitMirrors, h, t) }, publisher::commitTo)
    }
    val buildsRepo: BuildsRepo = BuildsRepo(gitTransport, gitHostStore)
    /** Push/pull loop .bpmn files to the user's Git host (P6 made real). */
    val loopSyncRepo: dev.fonebrew.data.LoopSyncRepo by lazy { dev.fonebrew.data.LoopSyncRepo(gitMirrors, gitHostStore, loopStore, context.applicationContext.getSharedPreferences("fonebrew.loopsync", Context.MODE_PRIVATE)) { loopCommandYes.forget(it) } }
    /** PARKED (2026-09-15): re-verified still unread — the Project-room Kanban board over a Git
     *  host's issues (domain/pm/IssueBoard.kt) is built + JVM-tested but has no UI reader yet,
     *  awaiting the board surface docs/design/project-management.md names. Lazy so it costs
     *  nothing until that surface mounts. See docs/STATE.md's "Parked substrate" section. */
    val issueBoardRepo: dev.fonebrew.data.IssueBoardRepo by lazy {
        dev.fonebrew.data.IssueBoardRepo(gitTransport, gitHostStore)
    }
    /** IDE last mile: create a repo + push a scaffold. Side-effectful — gate the UI.
     *
     *  PARKED (2026-09-15): re-verified still unread — no UI reader exists yet for this
     *  confirm-before-network action. Lazy so it costs nothing until that action exists. See
     *  docs/STATE.md's "Parked substrate" section. */
    val scaffoldPublishRepo: dev.fonebrew.data.ScaffoldPublishRepo by lazy {
        dev.fonebrew.data.ScaffoldPublishRepo(gitTransport, gitHostStore)
    }
    val apkInstaller: ApkInstaller = ApkInstaller(context.applicationContext)

    /** SSH remotes (the remote-exec spine): host configs + trust pins + Keystore-encrypted
     *  keys, and a factory for the sshj transport that talks only to the user's machines
     *  (runtime owner-verified — no SSH server in CI). */
    val remoteHostStore: dev.fonebrew.data.RemoteHostStore = dev.fonebrew.data.RemoteHostStore(context)
    fun newSshTransport(): dev.fonebrew.domain.remote.RemoteTransport =
        dev.fonebrew.data.remote.SshjTransport(secretProvider = { remoteHostStore.secret(it) })

    /** Develop -> Run: the panel that lets a user run their own product's commands/tests from
     *  the phone, through the Execution Contract + Authority engine, against whichever real
     *  provider the target resolves to (this phone / a saved SSH host / a connected Git host's
     *  CI). See [dev.fonebrew.data.execution.RunSessionDriver]'s own doc comment. */
    val runSessionDriver: dev.fonebrew.data.execution.RunSessionDriver by lazy {
        dev.fonebrew.data.execution.RunSessionDriver(
            authorityEngine = authorityEngine,
            principalId = localUserPrincipal.principalId,
            agentPrincipalId = agentPrincipal.principalId,
            loopPrincipalId = loopPrincipal.principalId,
            grantStore = grantStore,
            receiptStore = receiptStore,
            localProvider = localExecutionProvider,
            termuxProvider = { termuxExecutionProvider },
            remoteHostStore = remoteHostStore,
            newSshTransport = ::newSshTransport,
            gitHostStore = gitHostStore,
            gitTransport = gitTransport,
            producer = dev.fonebrew.contracts.common.ProducerRef(name = "core-engine", version = "1.0.0"),
            ciJournal = dev.fonebrew.domain.builds.FileCiRunJournal(java.io.File(context.filesDir, "ci-runs")),
        )
    }

    /** THE terminal session — one per process, shared by both terminal doors (Chat's Terminal
     *  tab and Develop's Terminal tab; see [dev.fonebrew.data.remote.TerminalSessionHolder]'s
     *  doc for the two-shells bug this ends). Lazy: nothing spawns until a door is opened. */
    val terminalSession: dev.fonebrew.data.remote.TerminalSessionHolder by lazy {
        dev.fonebrew.data.remote.TerminalSessionHolder(
            filesDir = context.applicationContext.filesDir,
            hostStore = remoteHostStore,
            newTransport = ::newSshTransport,
            onLiveCount = terminalKeeper::onLiveCount,
            platform = dev.fonebrew.data.terminal.AndroidTerminalPlatform(context.applicationContext as android.app.Application),
            flipperLauncher = dev.fonebrew.data.terminal.SessionLauncher { _, io ->
                flipperDevice.openConsole(flipperScope, io)
            },
        )
    }

    /** L14: the one language-server session (explicit command, selected project folder; nothing auto-starts). */
    val lspService: dev.fonebrew.data.language.LspService by lazy {
        dev.fonebrew.data.language.LspService(
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
            projectRegistry, ::projectWorkspace,
        )
    }

    /** S02: the one docked-pane workbench (layout, focus, undo) shared across tab switches and displays. */
    val workbenchHolder: dev.fonebrew.ui.layout.WorkbenchHolder by lazy {
        dev.fonebrew.ui.layout.WorkbenchHolder(dev.fonebrew.ui.layout.SharedPreferencesLayoutStore(context.applicationContext))
    }

    private val flipperScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    /** H02/H06/H07: the one device lease and USB glue for a Flipper. Lazy: nothing touches USB until used. */
    internal val flipperDevice: dev.fonebrew.data.device.FlipperDeviceService by lazy {
        dev.fonebrew.data.device.FlipperDeviceService(context.applicationContext)
    }

    /** Mirrors the live terminal-session count onto the keep-alive foreground service (full flavor). */
    private val terminalKeeper: dev.fonebrew.domain.terminal.ServiceKeeper by lazy {
        dev.fonebrew.domain.terminal.ServiceKeeper(
            dev.fonebrew.service.TerminalServiceController(context.applicationContext),
        )
    }

    /** Durable, retrying queue for network journeys so they survive the subway (P5). The worker
     *  drains it against per-kind handlers; a permanent error (auth/no-host) parks the op for the
     *  user instead of retrying forever. */
    val operationQueueStore: dev.fonebrew.data.OperationQueueStore = dev.fonebrew.data.OperationQueueStore(context)
    val operationWorker: dev.fonebrew.domain.net.OperationWorker by lazy {
        dev.fonebrew.domain.net.OperationWorker(
            load = { operationQueueStore.queue.value },
            save = { operationQueueStore.set(it) },
            handlers = mapOf(
                "loop.push" to dev.fonebrew.domain.net.OpHandler { loopSyncRepo.push().map {} },
            ),
            isRetryable = { e ->
                val m = e.message ?: ""
                // Auth / config problems are permanent — don't hammer; park for the user.
                !(m.contains("401") || m.contains("403") || m.contains("connect a Git host", ignoreCase = true) || m.contains("needs a token"))
            },
        )
    }

    /** On-device Stable Diffusion models (separate from LLM models) + downloader. */
    val sdModelStore: SdModelStore = SdModelStore(context)
    val sdModelDownloader: ModelDownloader =
        ModelDownloader(sdModelStore.dir) { sdModelStore.refresh() }

    /** Downloads that were under way when the app closed are there again, paused, with what had come of them. */
    fun bringDownloadsBack() = downloadCenter.comeBack(mapOf("chat" to modelDownloader, "pictures" to sdModelDownloader, "search" to embeddingModelDownloader))

    // Echo stand-ins exist only in debug builds; release has no fake engine, and
    // "no model yet" is an explicit UI state rather than an echo default.
    val modelRegistry: ModelRegistry = ModelRegistry(
        providerStore,
        localModelStore,
        devSpecs = if (BuildConfig.DEBUG) echoDevSpecs() else emptyList(),
        // A copy brought over from another build may say yes; only a build that has it lists it.
        aiCoreEnabled = { dev.fonebrew.flavor.GeminiNano.IN_THIS_BUILD && sessionStore.aiCoreEnabled.value },
        freeAllowance = { freeAllowanceStore.pick()?.let { ModelRegistry.FreeSeat(it.use?.let { u -> providerStore.byId(u.providerId) }) } },
        standIn = { chooser.standIn() },
    )

    /** A model on this phone that chooses which model answers. Off until it is turned on. */
    val chooser: dev.fonebrew.data.Chooser by lazy {
        dev.fonebrew.data.Chooser(
            context, modelRegistry::allSpecs,
            sizeOf = { s -> localModelStore.models.value.firstOrNull { it.path == s.modelPath }?.sizeBytes },
            engineFor = { engineProvider.engineFor(it) },
        )
    }

    /** The free cloud allowances the owner lets chats use, in their order. */
    val freeAllowanceStore: dev.fonebrew.data.FreeAllowanceStore by lazy {
        dev.fonebrew.data.FreeAllowanceStore(context, providerStore, freeTierUsageStore, freeTierStore::catalog)
    }

    /** What was in hand when the app was last closed. */
    val pickUpStore: dev.fonebrew.data.PickUpStore by lazy { dev.fonebrew.data.PickUpStore(context) }

    /** The most each chat may take from the cloud. */
    val chatLimitStore: dev.fonebrew.data.ChatLimitStore by lazy { dev.fonebrew.data.ChatLimitStore(context) }

    /** What each cloud provider has used this month, and where the owner said to stop. */
    val cloudUse: dev.fonebrew.data.CloudUseStore = dev.fonebrew.data.CloudUseStore(context)
    val engineProvider: EngineProvider = EngineProvider(
        echoEngine, providerStore, context.applicationContext, cloudUse::meterFor, wantsLogprobs = { sessionStore.entropyColoring.value },
    )

    /** On-device benchmark (docs/design/on-device-benchmark.md): explicit-tap only, local models
     *  only, results kept in a local bounded JSON file. Process-wide so a run survives leaving
     *  the screen; holds the existing generation foreground service while it runs. */
    val benchmarkHistoryStore: dev.fonebrew.data.benchmark.BenchmarkHistoryStore =
        dev.fonebrew.data.benchmark.BenchmarkHistoryStore(
            java.io.File(context.filesDir, dev.fonebrew.data.benchmark.BenchmarkHistoryStore.FILE_NAME),
        )

    val benchmarkController: dev.fonebrew.data.benchmark.BenchmarkController =
        dev.fonebrew.data.benchmark.BenchmarkController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
            engineFor = { spec -> engineProvider.engineFor(spec)?.let { dev.fonebrew.data.benchmark.InferenceEngineBenchmarkAdapter(it) } },
            unavailableReason = { engineProvider.unavailableReason(it) },
            residentModelLoaded = { engineProvider.engineFor(it)?.isLoaded == true },
            unloadResidentModel = { engineProvider.unloadLocalModel() },
            store = benchmarkHistoryStore,
            clock = dev.fonebrew.data.benchmark.Probes.systemClock(),
            thermal = dev.fonebrew.data.benchmark.Probes.androidThermal(context.applicationContext),
            memory = dev.fonebrew.data.benchmark.Probes.androidMemory(),
            battery = dev.fonebrew.data.benchmark.Probes.androidBattery(context.applicationContext),
            device = { dev.fonebrew.data.benchmark.Probes.androidFingerprint() },
            foreground = object : dev.fonebrew.data.benchmark.ForegroundHold {
                override fun acquire() = dev.fonebrew.service.GenerationService.start(context.applicationContext, "benchmark")
                override fun release() = dev.fonebrew.service.GenerationService.stop(context.applicationContext, "benchmark")
            },
        )

    val appVersion: String? = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()

    /** One open-format file for every agent and loop run (docs/format/run-record.md), kept on this phone. */
    val runRecords: dev.fonebrew.data.record.RunRecords by lazy {
        dev.fonebrew.data.record.RunRecords(
            dir = java.io.File(context.filesDir, "runs"),
            secrets = {
                providerStore.providers.value.mapNotNull { providerStore.apiKey(it.id) } + gitHostStore.hosts.value.mapNotNull { gitHostStore.token(it.id) } +
                    gitAccessStore.logins.value.mapNotNull { gitAccessStore.loginSecret(it.host) }
            },
        )
    }

    /** A chat written down as a run, and a run carried on as a chat. */
    val chatRecords: dev.fonebrew.data.record.ChatRecords by lazy {
        dev.fonebrew.data.record.ChatRecords(
            repository, ledgerStore, receiptStore, threadMarkerStore, runRecords,
            identify = { id ->
                identify(id?.let(modelRegistry::byId)).let {
                    if (id == null || it.place != dev.fonebrew.domain.record.Place.UNKNOWN) it
                    else it.copy(model = id, place = when (dev.fonebrew.domain.provenance.MadeWhere.cloud(id)) { true -> dev.fonebrew.domain.record.Place.CLOUD; false -> dev.fonebrew.domain.record.Place.DEVICE; null -> it.place })
                }
            },
            currency = { pricingStore.currencyCode.value }, appVersion = appVersion,
        )
    }

    /** Who a record says answered. */
    fun identify(spec: dev.fonebrew.domain.model.ModelSpec?): dev.fonebrew.domain.record.ModelIdentity =
        dev.fonebrew.data.record.ModelIdentities.of(spec, spec?.providerId?.let(providerStore::byId))

    // Agentic repo loop (IA: agentic-ide #1): read repo → model proposes a ChangeSet → review → commit.
    // Graph-wave lane D: `repository` is wired so a successful commit mints a queryable
    // CommitAnchor node into the real message tree (dev.fonebrew.data.AgentRepoRunner's own KDoc).
    val backgroundTime: dev.fonebrew.data.BackgroundTime = dev.fonebrew.data.BackgroundTime()
    val agentRepoRunner: dev.fonebrew.data.AgentRepoRunner =
        dev.fonebrew.data.AgentRepoRunner(
            gitTransport, gitHostStore, modelRegistry, engineProvider, repository,
            appendLedger = { ledgerStore.append(it) },
            mayGoOn = { backgroundTime.whenAllowed() },
            chatIsQuiet = ::modelIsFree,
            priceFor = { pricingStore.book.value.priceFor(it) },
            isPriced = { pricingStore.book.value.isExplicit(it) },
            till = { pricingStore.till("agent") },
            recordFreeTier = { providerId, tokensIn, tokensOut -> freeTierUsageStore.record(providerId, tokensIn, tokensOut) },
            writeDown = dev.fonebrew.data.AgentRepoRunner.RunWriting(
                begin = { runRecords.begin(it) }, addTo = { id, events -> runRecords.addTo(id, events) },
                identify = { identify(it) }, currency = { pricingStore.currencyCode.value }, appVersion = appVersion,
            ),
            mirrors = { gitMirrors },
        )

    // Concurrent work in progress elsewhere in the app (a Loop run, the Agent proposing a
    // change) — surfaced together in Chat's background-tasks strip.
    val backgroundJobs: dev.fonebrew.data.BackgroundJobs = dev.fonebrew.data.BackgroundJobs()

    // Home-screen widgets (docs/widgets.md). Three small process-scoped holders the widgets read,
    // each written by the screen that owns the data (the chat reports its generation phase, the
    // Develop room offers/clears its pending proposal, MainActivity hands over a widget tap's route),
    // plus the redraw hub, lazy so it is built only once a widget is actually placed.
    val generationStatus: dev.fonebrew.data.GenerationStatus = dev.fonebrew.data.GenerationStatus()
    val agentReview: dev.fonebrew.data.AgentReviewHolder = dev.fonebrew.data.AgentReviewHolder()

    /** For work that outlives the screen that started it: a loop, the agent. Main, as those screens expect. */
    val workScope: kotlinx.coroutines.CoroutineScope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    val loopRun: dev.fonebrew.ui.loops.LoopRunState = dev.fonebrew.ui.loops.LoopRunState()
    val loopRunner: dev.fonebrew.ui.loops.LoopRunner by lazy { dev.fonebrew.ui.loops.LoopRunner(this, context) }
    /** The key loops are signed with, and the names given to other people's. */
    val loopKeys: dev.fonebrew.data.loop.LoopKeys by lazy { dev.fonebrew.data.loop.LoopKeys(context) }
    /** Loops that start at a time the owner set. None until they set one. */
    val loopsByThemselves: dev.fonebrew.data.loop.LoopsByThemselves by lazy { dev.fonebrew.data.loop.LoopsByThemselves(context, loopStore, backgroundJobs) { loopRunner } }
    val agentWork: dev.fonebrew.data.AgentWork = dev.fonebrew.data.AgentWork(
        scope = workScope,
        run = { ask, cancel, observer -> agentRepoRunner.runAgent(ask.objective, ask.picks, ask.modelId, budgets = ask.budgets, cancel = cancel, observer = observer) },
        jobs = backgroundJobs,
        review = agentReview,
        keepAlive = { on ->
            if (on) dev.fonebrew.service.GenerationService.start(context.applicationContext, "agent")
            else dev.fonebrew.service.GenerationService.stop(context.applicationContext, "agent")
        },
        kept = dev.fonebrew.data.project.SuggestionFile(java.io.File(context.applicationContext.filesDir, "agent/suggestion.json")),
        restored = { ask -> if (agentRepoRunner.chosenHostId == null) agentRepoRunner.chosenHostId = ask.from },
    )

    /** The agent suggesting changes to the projects on this phone, and what it suggested. */
    val projectSuggestions: dev.fonebrew.data.ProjectSuggestions by lazy {
        dev.fonebrew.data.ProjectSuggestions(
            workScope,
            run = { repo, project, ask, cancel, observer ->
                agentRepoRunner.runAgentOn(
                    repo, ask.objective, emptyList(), ask.modelId, ask.budgets, cancel, observer, subject = dev.fonebrew.data.AgentRepoRunner.Subject(project.name),
                )
            },
            jobs = backgroundJobs, workspaceOf = ::projectWorkspace, journalOf = ::draftJournal,
            keptOf = { dev.fonebrew.data.project.SuggestionFile(projectRegistry.suggestionOf(it)) },
            recordApplied = agentRepoRunner::recordApplied,
            keepAlive = { on ->
                if (on) dev.fonebrew.service.GenerationService.start(context.applicationContext, "agent-suggest")
                else dev.fonebrew.service.GenerationService.stop(context.applicationContext, "agent-suggest")
            },
        )
    }

    val agentChoices: dev.fonebrew.data.AgentChoiceStore by lazy { dev.fonebrew.data.AgentChoiceStore(context) }

    /** The person's currency and every amount typed in it. */
    val moneySettings: dev.fonebrew.data.MoneySettings by lazy { dev.fonebrew.data.MoneySettings(pricingStore, agentChoices, chatLimitStore) { loopsByThemselves } }

    /** Whether a price is set for what [spec] would cost; on this phone nothing has a price. */
    fun isPriced(spec: dev.fonebrew.domain.model.ModelSpec): Boolean =
        spec.isOnDevice || engineProvider.engineFor(spec)?.let { pricingStore.book.value.isExplicit(it.tokenizerId) } == true

    /** The agent at work on a project on this phone, until it is done or stopped. */
    val projectAgentWork: dev.fonebrew.data.ProjectAgentWork by lazy {
        dev.fonebrew.data.ProjectAgentWork(
            workScope, agentRepoRunner, projectGit, pathOf = { projectRegistry.directoryOf(it).absolutePath }, workspaceOf = ::projectWorkspace,
            journalOf = ::draftJournal, commands = { commandService }, identity = { gitAccessStore.identity() },
            allowCommands = { t ->
                runSessionDriver.grant(
                    if (t == "termux") dev.fonebrew.domain.execution.RunTarget.Termux else dev.fonebrew.domain.execution.RunTarget.Local,
                    dev.fonebrew.domain.execution.LaunchSource.AGENT,
                )
            },
            judge = ::judgeFor, jobs = backgroundJobs, chooser = chooser,
            keepAlive = { on ->
                if (on) dev.fonebrew.service.GenerationService.start(context.applicationContext, "agent-project")
                else dev.fonebrew.service.GenerationService.stop(context.applicationContext, "agent-project")
            },
            lastRun = dev.fonebrew.data.project.LastRunFile(java.io.File(context.applicationContext.filesDir, "projects/agent-run.json")), projectOf = projectRegistry::find,
        )
    }

    /** The model that is doing the work if it runs here, or else the first one on this phone; null with none. */
    internal suspend fun judgeFor(spec: dev.fonebrew.domain.model.ModelSpec, engine: dev.fonebrew.inference.InferenceEngine): dev.fonebrew.domain.drift.OnTaskJudge? {
        if (spec.isOnDevice) return dev.fonebrew.data.OnPhoneJudge(spec.displayName, engine)
        val here = modelRegistry.allSpecs().firstOrNull { it.isOnDevice && engineProvider.isRunnable(it) && it.modelPath != null } ?: return null
        val local = engineProvider.engineFor(here) ?: return null
        return try { local.loadWhenFree(here.modelPath!!, here.contextWindow); dev.fonebrew.data.OnPhoneJudge(here.displayName, local) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    }

    /** Files a cloud model's use that belongs to no turn of a chat: amounts only, under [under]. */
    internal suspend fun countCloud(spec: dev.fonebrew.domain.model.ModelSpec, engine: dev.fonebrew.inference.InferenceEngine, under: String) {
        val u = (engine as? dev.fonebrew.inference.cloud.CloudEngine)?.lastUsage?.takeIf { it.totalTokens > 0 } ?: return
        spec.providerId?.let { freeTierUsageStore.record(it, u.inputTokens.toLong(), u.outputTokens.toLong()) }
        ledgerStore.append(
            dev.fonebrew.domain.ledger.LedgerCapture.singleTurn(
                System.currentTimeMillis(), under, java.util.UUID.randomUUID().toString(), null, spec.id, spec.providerId ?: "cloud",
                dev.fonebrew.domain.ledger.Tier.CLOUD, u.inputTokens.toLong(), u.outputTokens.toLong(),
                pricingStore.till(under).take(u, pricingStore.book.value.priceFor(engine.tokenizerId)), 0, dev.fonebrew.domain.ledger.Status.COMPLETE, false,
            ),
        )
    }

    /** Returns when neither a chat nor a picture needs this phone's one place for a model. */
    suspend fun modelIsFree() { kotlinx.coroutines.flow.combine(chatBusy, engineProvider.putAway) { chat, picture -> !chat && !picture }.first { it } }

    private val chatBusy: kotlinx.coroutines.flow.Flow<Boolean>
        get() = generationStatus.state.map { it.phase != dev.fonebrew.data.GenerationStatus.Phase.IDLE }.distinctUntilChanged()

    /** Small jobs of writing for the app itself, by a model on this phone. */
    val onPhoneWriter: dev.fonebrew.data.OnPhoneWriter by lazy {
        dev.fonebrew.data.OnPhoneWriter(
            modelRegistry::allSpecs, { sessionStore.activeModelId.value }, { engineProvider.engineFor(it) }, chatBusy,
        ) { spec, engine -> countCloud(spec, engine, "tidying") }
    }

    /** Suggests names, tags and groups for chats, beside the tree and never in it. */
    val organiser: dev.fonebrew.data.organise.Organiser by lazy {
        dev.fonebrew.data.organise.Organiser(workScope, repository, sessionStore, dev.fonebrew.data.organise.OrganiseStore(context), onPhoneWriter)
    }
    fun startOrganiser(context: Context) { organiser.watch(chatBusy) { sessionStore.activeLeafId.value }; organiser.schedule(context) }

    /** Chats and loops sent to one Git host by themselves, when a person turned that on. */
    val gitCopiesByItself: dev.fonebrew.data.backup.GitCopiesByItself by lazy {
        dev.fonebrew.data.backup.GitCopiesByItself(context, { id ->
            val h = gitHostStore.hosts.value.firstOrNull { it.id == id }
            when {
                h == null -> Result.failure(IllegalStateException("that host isn't connected any more"))
                !gitHostStore.canSignIn(h) -> Result.failure(IllegalStateException("it needs a token"))
                else -> {
                    val token = gitHostStore.token(id).orEmpty()
                    gitBackup.backUp(h, token, byItself = true).mapCatching { loopSyncRepo.push(h to token).getOrThrow(); Unit }
                }
            }
        })
    }

    val branchNoteStore: dev.fonebrew.data.BranchNoteStore by lazy { dev.fonebrew.data.BranchNoteStore(context) }

    /** The chat that is never kept. Everything it is handed is here to see: models, and a count of cloud amounts. */
    val incognito: dev.fonebrew.data.incognito.IncognitoChat by lazy {
        dev.fonebrew.data.incognito.IncognitoChat(
            workScope, modelRegistry::byId, { engineProvider.engineFor(it) },
            busy = { if (generationStatus.state.value.phase == dev.fonebrew.data.GenerationStatus.Phase.IDLE) null else "Another chat is still being answered. Try again when it is done." },
            keepAlive = { on ->
                if (on) dev.fonebrew.service.GenerationService.start(context.applicationContext, "incognito")
                else dev.fonebrew.service.GenerationService.stop(context.applicationContext, "incognito")
            },
            count = { spec, engine -> countCloud(spec, engine, dev.fonebrew.data.incognito.IncognitoChat.USAGE_ID) },
        )
    }

    /** Opens it on the chat's own model when that one runs here, or else the first one that does: never on a cloud model by itself. */
    fun openIncognito() {
        val here = listOfNotNull(sessionStore.activeModelId.value?.let(modelRegistry::byId)) + modelRegistry.allSpecs()
        incognito.open(here.firstOrNull { it.isOnDevice && it.runtime != dev.fonebrew.domain.model.Runtime.ECHO_DEV && engineProvider.isRunnable(it) }?.id
            ?: sessionStore.activeModelId.value?.let(modelRegistry::byId)?.takeIf { it.isOnDevice }?.id)
    }

    /** One file with everything in it, out and back in. */
    val copyOfEverything: dev.fonebrew.data.backup.CopyOfEverything by lazy { dev.fonebrew.data.backup.CopyOfEverything(this, context.filesDir) }
    /** The same file, saved into a folder the owner chose without being asked each time. Off until turned on. */
    val copiesByItself: dev.fonebrew.data.backup.CopiesByItself by lazy { dev.fonebrew.data.backup.CopiesByItself(context) { copyOfEverything } }

    /** Per-widget privacy switches (task titles, loop names), default OFF. */
    val widgetPrivacy: dev.fonebrew.data.WidgetPrivacyStore = dev.fonebrew.data.WidgetPrivacyStore.forContext(context)
    val widgetRoutes: dev.fonebrew.widget.WidgetRouteInbox = dev.fonebrew.widget.WidgetRouteInbox()
    val widgetUpdates: dev.fonebrew.widget.WidgetUpdates by lazy {
        dev.fonebrew.widget.WidgetUpdates(context.applicationContext, this)
    }

    // Device recipes over the SSH spine (IA: agentic-ide #3): RPi / Arduino-via-Pi / ESP-OTA.
    val deviceRepo: dev.fonebrew.data.DeviceRepo = dev.fonebrew.data.DeviceRepo { newSshTransport() }

    /**
     * WatchBrew phone-side relay (docs/design/watchbrew.md; `data/watch/`). The one seam through which
     * [dev.fonebrew.data.watch.WearRelayService] reaches the phone's stores, **lazy on purpose**: nothing
     * here is constructed at app start. It is first touched when the first message from a paired watch
     * arrives, so a phone that never pairs a watch never allocates a presenter, a scope or an engine
     * resolver. Same lazy-seam idiom as the parked-substrate properties above.
     *
     * Everything is wired from existing collaborators; the relay owns no store of its own:
     *  - a relayed question runs through [modelRegistry] / [engineProvider] (the same engine factory a
     *    chat turn uses) and is appended to [repository] as a normal turn, with [ledgerStore],
     *    [embeddingLogger], [pricingStore] and [freeTierUsageStore] fed exactly as chat feeds them;
     *  - the model is chosen by the on-device-only policy ([dev.fonebrew.data.watch.WristEngineResolver.onDevice]):
     *    cloud is never an ambient default (binding rule 2), so a wrist question is never sent to a
     *    cloud provider today; the wiring uses no provider key and `providerStore` is not referenced;
     *  - tasks go through [taskStore] (the phone stays the single writer), loop-run glances read
     *    [repository] + [ledgerStore] + [backgroundJobs].
     *
     * The scope is process-lifetime (see [dev.fonebrew.data.watch.WearRelay]).
     */
    val wearRelay: dev.fonebrew.data.watch.WearRelay by lazy {
        val appContext = context.applicationContext
        dev.fonebrew.data.watch.WearRelay(
            presenter = dev.fonebrew.data.watch.WearRelayPresenter(
                turns = dev.fonebrew.data.watch.WristTurnRunner(
                    repository = repository,
                    resolver = dev.fonebrew.data.watch.WristEngineResolver.onDevice(
                        specs = { modelRegistry.allSpecs() },
                        persistedModelId = { sessionStore.activeModelId.value },
                        engineFor = { engineProvider.engineFor(it) },
                        unavailableReason = { engineProvider.unavailableReason(it) },
                    ),
                    appendLedger = { ledgerStore.append(it) },
                    onUserNode = { embeddingLogger.onMessageInserted(it) },
                    priceFor = { pricingStore.book.value.priceFor(it) },
                    tillFor = pricingStore::till,
                    recordFreeTier = { providerId, tokensIn, tokensOut -> freeTierUsageStore.record(providerId, tokensIn, tokensOut) },
                    projectOf = { chatId -> sessionStore.conversationProjects.value[chatId] },
                    kv = dev.fonebrew.data.watch.KvSnapshots(
                        loadPathFor = { nodeId -> if (kvCacheStore.exists(nodeId)) kvCacheStore.pathFor(nodeId) else null },
                        savePathFor = { nodeId -> kvCacheStore.pathToSave(nodeId) },
                    ),
                    keepAlive = dev.fonebrew.data.watch.ProcessKeepAlive { spec ->
                        if (dev.fonebrew.data.watch.ProcessKeepAlive.needsBoost(spec)) {
                            // Same courtesy the chat gives a resident local model. Whether Android lets a Data
                            // Layer callback start this service is device-only; a refusal is logged by the
                            // service itself and the turn runs without the boost.
                            dev.fonebrew.service.GenerationService.start(appContext, "watch")
                            AutoCloseable { dev.fonebrew.service.GenerationService.stop(appContext, "watch") }
                        } else {
                            AutoCloseable { }
                        }
                    },
                ),
                tasks = taskStore,
                loops = dev.fonebrew.data.watch.LedgerLoopRunSource(
                    repository = repository,
                    ledger = ledgerStore,
                    jobs = { backgroundJobs.jobs.value },
                    loopName = { loopId -> loopId?.let { loopStore.get(it)?.name } },
                    currencyCode = { pricingStore.currencyCode.value },
                ),
                phoneAppVersion = runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName }
                    .getOrNull().orEmpty(),
            ),
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
        )
    }

    /** FTS5 search index (separate SQLite file from Room's [database] — see
     *  [dev.fonebrew.data.search.SearchDriverFactory]'s KDoc) + the repository that projects the
     *  message tree into it and serves ranked queries against it. */
    val searchDatabaseHandle: dev.fonebrew.data.search.SearchDatabaseHandle =
        dev.fonebrew.data.search.SearchDriverFactory.create(context)
    val searchRepository: dev.fonebrew.data.search.SearchRepository =
        dev.fonebrew.data.search.SearchRepository(
            repository, sessionStore, ledgerStore, threadMarkerStore, loopStore, taskStore, searchDatabaseHandle.database,
        )

    // --- Semantic search (docs/design/semantic-search.md). Everything is lazy: with the feature
    // never touched, nothing is opened, loaded or allocated. Default OFF; the embedder loads only
    // while the user has enabled it AND chosen an installed embedding model.
    val semanticSettings: dev.fonebrew.data.search.semantic.SemanticSettings by lazy {
        dev.fonebrew.data.search.semantic.PrefsSemanticSettings(context)
    }
    /** Embedding GGUFs, kept apart from [localModelStore] (which feeds the chat-model picker). */
    val embeddingModelStore: dev.fonebrew.data.search.semantic.EmbeddingModelStore by lazy {
        dev.fonebrew.data.search.semantic.EmbeddingModelStore(java.io.File(context.filesDir, "embedding-models"))
    }
    val embeddingModelDownloader: ModelDownloader by lazy {
        ModelDownloader(embeddingModelStore.dir) { embeddingModelStore.afterDownload() }
    }
    val semanticSearchService: dev.fonebrew.data.search.semantic.SemanticSearchService by lazy {
        dev.fonebrew.data.search.semantic.SemanticSearchService(
            settings = semanticSettings,
            models = embeddingModelStore,
            store = dev.fonebrew.data.search.semantic.LazyVectorStore(java.io.File(context.filesDir, "semantic-vectors.db")),
            corpus = dev.fonebrew.data.search.semantic.SearchProjectionCorpus(searchDatabaseHandle.database),
            native = dev.fonebrew.embedding.LlamaEmbedNative(),
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
        )
    }

    /** Finds what bears on a question in every chat and document here. */
    val askEverything: dev.fonebrew.data.search.AskEverything by lazy {
        dev.fonebrew.data.search.AskEverything(repository, sessionStore, searchRepository, documentStore, { semanticSearchService })
    }
}
