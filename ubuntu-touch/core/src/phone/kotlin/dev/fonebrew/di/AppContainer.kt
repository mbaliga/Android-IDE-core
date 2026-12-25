// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.di

import android.content.Context
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.asystemofcells.interactionmode.PrefsInteractionModeStore
import dev.fonebrew.contracts.authority.Principal
import dev.fonebrew.contracts.authority.PrincipalKind
import dev.fonebrew.contracts.authority.PrincipalStatus
import dev.fonebrew.contracts.common.ProducerRef
import dev.fonebrew.core_engine.BuildConfig
import dev.fonebrew.data.*
import dev.fonebrew.data.docs.DocumentStore
import dev.fonebrew.data.docs.PdfBoxPages
import dev.fonebrew.data.docs.PhotoPages
import dev.fonebrew.data.record.ChatRecords
import dev.fonebrew.data.record.ModelIdentities
import dev.fonebrew.data.record.RunRecords
import dev.fonebrew.data.search.AskEverything
import dev.fonebrew.data.search.SearchDatabaseHandle
import dev.fonebrew.data.search.SearchDriverFactory
import dev.fonebrew.data.search.SearchRepository
import dev.fonebrew.data.search.semantic.EmbeddingModelStore
import dev.fonebrew.data.search.semantic.LazyVectorStore
import dev.fonebrew.data.search.semantic.PrefsSemanticSettings
import dev.fonebrew.data.search.semantic.SearchProjectionCorpus
import dev.fonebrew.data.search.semantic.SemanticSearchService
import dev.fonebrew.domain.docs.DocumentReader
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.domain.record.Place
import dev.fonebrew.embedding.EmbeddingLogger
import dev.fonebrew.embedding.LlamaEmbedNative
import dev.fonebrew.embedding.PlaceholderEmbedder
import dev.fonebrew.inference.EchoInferenceEngine
import dev.fonebrew.inference.EngineProvider
import dev.fonebrew.inference.InferenceEngine
import dev.fonebrew.inference.ModelRegistry
import dev.fonebrew.inference.echoDevSpecs
import dev.fonebrew.service.GenerationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.Instant

/**
 * The same wiring as the Android app's AppContainer.kt, with the same names, for the parts that run on
 * Ubuntu Touch. What is left out needs Android itself: Termux, USB and the Flipper, the watch, widgets,
 * Kindle, the overlay and installing APKs.
 */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    private val files = app.filesDir

    private fun background() = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private fun hold(on: Boolean, who: String) = if (on) GenerationService.start(app, who) else GenerationService.stop(app, who)

    // The message tree. Never add a destructive migration here: see the policy in the Android container.
    // A phone that has no older file needs none of the Android ones either.
    private val database: AppDatabase =
        Room.databaseBuilder<AppDatabase>(app.getDatabasePath(AppDatabase.NAME).absolutePath)
            .setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()

    val repository = MessageTreeRepository(database.messageNodeDao(), database.tokenCountDao(), database.embeddingDao())
    val ledgerStore = LedgerStore(database.ledgerDao())
    val receiptStore = ReceiptStore(database.receiptDao())

    // ---- who may do what
    val grantStore = dev.fonebrew.domain.authority.InMemoryGrantStore()
    val principalStore = dev.fonebrew.domain.authority.InMemoryPrincipalStore()
    private val producer = ProducerRef(name = "core-engine", version = "1.0.0")
    val authorityEngine = dev.fonebrew.domain.authority.AuditedAuthorityEngine(
        engine = dev.fonebrew.domain.authority.AuthorityEngine(grants = grantStore, principals = principalStore, policyVersion = "1.0.0"),
        receiptStore = receiptStore, producer = producer,
    )
    private fun principal(id: String, kind: PrincipalKind, name: String, parent: String?) = Principal(
        principalId = id, kind = kind, displayName = name, parentPrincipalId = parent, status = PrincipalStatus.ACTIVE, createdAtUtc = Instant.now(),
    ).also { principalStore.add(it) }
    /** The agent and Loops are not "you": a grant the user gave themselves never covers them. */
    val localUserPrincipal = principal("user.local", PrincipalKind.USER, "You", null)
    val agentPrincipal = principal("agent.local", PrincipalKind.LOCAL_AGENT_PERSONA, "The agent", "user.local")
    val loopPrincipal = principal("loop.local", PrincipalKind.LOOP_RUN, "Loops", "user.local")

    // ---- commands
    val runJournal by lazy { dev.fonebrew.data.execution.FileRunJournal(File(files, "runs/journal")) }
    val localExecutionProvider by lazy {
        dev.fonebrew.domain.execution.LocalProcessExecutionProvider(
            shell = dev.fonebrew.data.remote.Tools.shell,
            allowedRoots = listOf(File(files, "projects/trees"), File(files, "terminal/home")),
            journal = runJournal, spillDir = File(files, "runs/logs"),
        )
    }
    val remoteHostStore = RemoteHostStore(app)
    fun newSshTransport(): dev.fonebrew.domain.remote.RemoteTransport =
        dev.fonebrew.data.remote.SshjTransport(secretProvider = { remoteHostStore.secret(it) })
    val runSessionDriver by lazy {
        dev.fonebrew.data.execution.RunSessionDriver(
            authorityEngine = authorityEngine, principalId = localUserPrincipal.principalId, agentPrincipalId = agentPrincipal.principalId,
            loopPrincipalId = loopPrincipal.principalId, grantStore = grantStore, receiptStore = receiptStore,
            localProvider = localExecutionProvider, termuxProvider = { null },
            remoteHostStore = remoteHostStore, newSshTransport = ::newSshTransport, gitHostStore = gitHostStore, gitTransport = gitTransport,
            producer = producer, ciJournal = dev.fonebrew.domain.builds.FileCiRunJournal(File(files, "ci-runs")),
        )
    }
    val projectRunner by lazy {
        dev.fonebrew.domain.execution.ProjectRunner(
            launcher = { req, c -> runSessionDriver.launch(req, c) }, preflight = { req -> runSessionDriver.preflight(req) }, mirror = null,
        )
    }
    val commandService by lazy { dev.fonebrew.data.execution.ProjectCommandService(projectRegistry, ::projectWorkspace, projectRunner) }

    // ---- what is kept
    val embeddingLogger = EmbeddingLogger(PlaceholderEmbedder(), repository)
    val providerStore = ProviderStore(app)
    val localModelStore = LocalModelStore(app)
    val modelDownloader = ModelDownloader(localModelStore.dir) { localModelStore.refresh() }
    val downloadCenter = DownloadCenter(app)
    val kvCacheStore = KvCacheStore(app)
    val imageStore = ImageStore(app)
    val imageProviderStore = ImageProviderStore(app)
    val attachmentStore = AttachmentStore(app)
    val documentStore by lazy { DocumentStore(root = File(files, "documents"), cache = File(app.cacheDir, "documents"), reader = DocumentReader(PdfBoxPages(app), PhotoPages())) }
    val object3dStore = Object3dStore(app)
    val object3dProviderStore = Object3dProviderStore(app)
    val installedThemes by lazy { InstalledThemes(File(files, "themes")) }
    val videoProviderStore by lazy { dev.fonebrew.data.video.VideoProviderStore(app) }
    val videoJobs by lazy {
        dev.fonebrew.data.video.VideoJobs(
            File(files, "videos"), syncScope, { videoProviderStore.key(it) }, { dev.fonebrew.inference.video.OkHttpVideoNet(it) }, backgroundJobs, { on -> hold(on, "video") },
        )
    }
    val sharedIntake = SharedIntake()
    val interactionMode = InteractionModeBridge(PrefsInteractionModeStore(app.getSharedPreferences("fonebrew.interaction_mode", Context.MODE_PRIVATE), legacySignal = true))
    val sessionStore = SessionStore(app, modeProvider = { interactionMode.mode.value })
    val pricingStore = PricingStore(app)
    val notesStore = NotesStore(app)
    val incidentsStore = IncidentsStore(app)
    val councilStore = CouncilStore(app)
    val taskStore = TaskStore(database.taskDao())
    val curationStore = CurationStore(
        database.verdictDao(), database.messageBookmarkDao(), database.versionDao(), database.compactionDirectiveDao(), database.ghostBranchDao(), database.formStateDao(),
    )
    val threadMarkerStore = ThreadMarkerStore(database.threadMarkerDao())
    val delegationStore = DelegationStore(database.delegationEventDao())
    val aarsoEventLog = dev.fonebrew.domain.mirror.AarsoEventLog(
        sink = AarsoFileEventSink.forContext(app), settings = { dev.fonebrew.domain.mirror.AarsoCaptureSettings.OFF },
    )
    val delegationRecorder = DelegationRecorder(delegationStore, aarsoEventLog)
    val threadObserver = ThreadObserver(
        repository = repository, markerStore = threadMarkerStore, delegationStore = delegationStore, enabled = { sessionStore.observerEnabled.value },
    )
    val freeTierStore = FreeTierStore(app)
    val freeTierUsageStore = FreeTierUsageStore(app)
    val modelCatalogStore = ModelCatalogStore(app)
    val modelCatalogUpdater by lazy { ModelCatalogUpdater(app) }
    val loopStore = LoopStore(app)
    init {
        dev.fonebrew.domain.loop.LoopCatalogSeeder.seedIfNeeded(
            alreadySeeded = sessionStore.loopCatalogSeeded.value, markSeeded = { sessionStore.setLoopCatalogSeeded() }, save = { loopStore.save(it) },
        )
    }

    // ---- Git and projects
    val gitHostStore = GitHostStore(app)
    val gitTransport = GitTransport()
    val gitMirrors by lazy {
        GitMirrors(File(app.cacheDir, "git")) { host, token -> gitClientWith(dev.fonebrew.data.gitcore.GitHostCredentialProvider({ listOf(host) }, { token })) }
    }
    val syncScope = background()
    val gitAccessStore by lazy { dev.fonebrew.data.project.GitAccessStore(app) }
    val gitClient by lazy { gitClientWith(dev.fonebrew.data.gitcore.GitHostCredentialProvider({ gitHostStore.hosts.value }, { gitHostStore.token(it) })) }
    private fun gitClientWith(tokens: dev.fonebrew.domain.gitcore.transport.CredentialProvider) = dev.fonebrew.domain.gitcore.client.GitClient(
        dev.fonebrew.domain.gitcore.JvmFileSystem(),
        dev.fonebrew.data.gitcore.GitTransports(
            credentials = dev.fonebrew.domain.project.ChainedCredentialProvider(
                tokens, dev.fonebrew.domain.project.SavedHttpsCredentialProvider({ gitAccessStore.logins.value }, { gitAccessStore.loginSecret(it) }),
            ),
            sshKeys = dev.fonebrew.domain.project.SavedSshKeyProvider({ gitAccessStore.keys.value }, { gitAccessStore.keyMaterial(it) }),
            knownHosts = { remoteHostStore.knownHosts.value },
            hostKeyPolicy = dev.fonebrew.domain.project.PromptingHostKeyPolicy { gitAccessStore.setPendingTrust(it) },
        ),
    )
    val projectRegistry by lazy { dev.fonebrew.data.project.ProjectRegistry(File(files, "projects")) }
    fun draftJournal(p: dev.fonebrew.data.project.ProjectRecord) = File(files, "projects/drafts").let { dev.fonebrew.data.project.FileDraftJournal(File(it, p.id), shared = it) }
    fun projectFiles(p: dev.fonebrew.data.project.ProjectRecord) = dev.fonebrew.domain.project.ProjectFiles(
        p.id, p.name, projectRegistry.directoryOf(p), dev.fonebrew.domain.workspace.files.Trash(projectRegistry.trashOf(p)), draftJournal(p),
    )
    val projectGit by lazy { dev.fonebrew.domain.project.ProjectGit(gitClient) }
    fun projectWorkspace(p: dev.fonebrew.data.project.ProjectRecord): dev.fonebrew.domain.project.ProjectWorkspace =
        dev.fonebrew.data.project.PrivateProjectWorkspace(p.id, projectRegistry.directoryOf(p))

    // ---- models
    private val echoEngine: InferenceEngine = EchoInferenceEngine()
    val sdModelStore = SdModelStore(app)
    val modelRegistry: ModelRegistry = ModelRegistry(
        providerStore, localModelStore,
        devSpecs = if (BuildConfig.DEBUG) echoDevSpecs() else emptyList(),
        aiCoreEnabled = { false },
        freeAllowance = { freeAllowanceStore.pick()?.let { ModelRegistry.FreeSeat(it.use?.let { u -> providerStore.byId(u.providerId) }) } },
        standIn = { chooser.standIn() },
    )
    val chooser: Chooser by lazy {
        Chooser(app, modelRegistry::allSpecs, sizeOf = { s -> localModelStore.models.value.firstOrNull { it.path == s.modelPath }?.sizeBytes }, engineFor = { engineProvider.engineFor(it) })
    }
    val freeAllowanceStore: FreeAllowanceStore by lazy { FreeAllowanceStore(app, providerStore, freeTierUsageStore, freeTierStore::catalog) }
    val pickUpStore by lazy { PickUpStore(app) }
    val chatLimitStore by lazy { ChatLimitStore(app) }
    val cloudUse = CloudUseStore(app)
    val engineProvider: EngineProvider = EngineProvider(echoEngine, providerStore, app, cloudUse::meterFor, wantsLogprobs = { sessionStore.entropyColoring.value })

    // ---- what agents and loops did
    val appVersion: String? = AppContainer::class.java.getResource("/fonebrew.version")?.readText()
    val runRecords by lazy {
        RunRecords(dir = File(files, "runs"), secrets = {
            providerStore.providers.value.mapNotNull { providerStore.apiKey(it.id) } + gitHostStore.hosts.value.mapNotNull { gitHostStore.token(it.id) } +
                gitAccessStore.logins.value.mapNotNull { gitAccessStore.loginSecret(it.host) }
        })
    }
    val chatRecords by lazy {
        ChatRecords(
            repository, ledgerStore, receiptStore, threadMarkerStore, runRecords,
            identify = { id -> identify(id?.let(modelRegistry::byId)).let { if (id != null && it.place == Place.UNKNOWN) it.copy(model = id) else it } },
            currency = { pricingStore.currencyCode.value }, appVersion = appVersion,
        )
    }
    fun identify(spec: ModelSpec?): dev.fonebrew.domain.record.ModelIdentity = ModelIdentities.of(spec, spec?.providerId?.let(providerStore::byId))

    val agentRepoRunner = AgentRepoRunner(
        gitTransport, gitHostStore, modelRegistry, engineProvider, repository,
        appendLedger = { ledgerStore.append(it) },
        priceFor = { pricingStore.book.value.priceFor(it) }, isPriced = { pricingStore.book.value.isExplicit(it) },
        recordFreeTier = { providerId, tokensIn, tokensOut -> freeTierUsageStore.record(providerId, tokensIn, tokensOut) },
        writeDown = AgentRepoRunner.RunWriting(
            begin = { runRecords.begin(it) }, addTo = { id, events -> runRecords.addTo(id, events) },
            identify = { identify(it) }, currency = { pricingStore.currencyCode.value }, appVersion = appVersion,
        ),
        mirrors = { gitMirrors },
    )
    val backgroundJobs = BackgroundJobs()
    val generationStatus = GenerationStatus()
    /** For work that outlives the screen that started it: a loop, the agent. */
    val workScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val loopRun = dev.fonebrew.ui.loops.LoopRunState()
    val loopRunner by lazy { dev.fonebrew.ui.loops.LoopRunner(this, app) }
    val loopsByThemselves by lazy { dev.fonebrew.data.loop.LoopsByThemselves(app, loopStore, backgroundJobs) { loopRunner } }
    val agentChoices by lazy { AgentChoiceStore(app) }
    val projectAgentWork: ProjectAgentWork by lazy {
        ProjectAgentWork(
            workScope, agentRepoRunner, projectGit, pathOf = { projectRegistry.directoryOf(it).absolutePath }, workspaceOf = ::projectWorkspace,
            journalOf = ::draftJournal, commands = { commandService }, identity = { gitAccessStore.identity() },
            allowCommands = { runSessionDriver.grant(dev.fonebrew.domain.execution.RunTarget.Local, dev.fonebrew.domain.execution.LaunchSource.AGENT) },
            judge = ::judgeFor, jobs = backgroundJobs, chooser = chooser, keepAlive = { on -> hold(on, "agent-project") },
        )
    }

    internal suspend fun judgeFor(spec: ModelSpec, engine: InferenceEngine): dev.fonebrew.domain.drift.OnTaskJudge? {
        if (spec.isOnDevice) return OnPhoneJudge(spec.displayName, engine)
        val here = modelRegistry.allSpecs().firstOrNull { it.isOnDevice && engineProvider.isRunnable(it) && it.modelPath != null } ?: return null
        val local = engineProvider.engineFor(here) ?: return null
        return try { local.loadModel(here.modelPath!!, here.contextWindow); OnPhoneJudge(here.displayName, local) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    }

    private val till = dev.fonebrew.domain.cost.Till()
    private suspend fun countCloud(spec: ModelSpec, engine: InferenceEngine, under: String) {
        val u = (engine as? dev.fonebrew.inference.cloud.CloudEngine)?.lastUsage?.takeIf { it.totalTokens > 0 } ?: return
        spec.providerId?.let { freeTierUsageStore.record(it, u.inputTokens.toLong(), u.outputTokens.toLong()) }
        ledgerStore.append(
            dev.fonebrew.domain.ledger.LedgerCapture.singleTurn(
                System.currentTimeMillis(), under, java.util.UUID.randomUUID().toString(), null, spec.id, spec.providerId ?: "cloud",
                dev.fonebrew.domain.ledger.Tier.CLOUD, u.inputTokens.toLong(), u.outputTokens.toLong(),
                till.take(u, pricingStore.book.value.priceFor(engine.tokenizerId)), 0, dev.fonebrew.domain.ledger.Status.COMPLETE, false,
            ),
        )
    }

    private val chatBusy: Flow<Boolean> get() = generationStatus.state.map { it.phase != GenerationStatus.Phase.IDLE }.distinctUntilChanged()
    val onPhoneWriter by lazy {
        OnPhoneWriter(modelRegistry::allSpecs, { sessionStore.activeModelId.value }, { engineProvider.engineFor(it) }, chatBusy) { spec, engine -> countCloud(spec, engine, "tidying") }
    }
    val organiser by lazy {
        dev.fonebrew.data.organise.Organiser(workScope, repository, sessionStore, dev.fonebrew.data.organise.OrganiseStore(app), onPhoneWriter)
    }
    fun startOrganiser() = organiser.watch(chatBusy) { sessionStore.activeLeafId.value }
    val branchNoteStore by lazy { BranchNoteStore(app) }
    val incognito by lazy {
        dev.fonebrew.data.incognito.IncognitoChat(
            workScope, modelRegistry::byId, { engineProvider.engineFor(it) },
            busy = { if (generationStatus.state.value.phase == GenerationStatus.Phase.IDLE) null else "Another chat is still being answered. Try again when it is done." },
            keepAlive = { on -> hold(on, "incognito") },
            count = { spec, engine -> countCloud(spec, engine, dev.fonebrew.data.incognito.IncognitoChat.USAGE_ID) },
        )
    }
    fun openIncognito() {
        val here = listOfNotNull(sessionStore.activeModelId.value?.let(modelRegistry::byId)) + modelRegistry.allSpecs()
        incognito.open(here.firstOrNull { it.isOnDevice && it.runtime != Runtime.ECHO_DEV && engineProvider.isRunnable(it) }?.id
            ?: sessionStore.activeModelId.value?.let(modelRegistry::byId)?.takeIf { it.isOnDevice }?.id)
    }
    val copyOfEverything by lazy { dev.fonebrew.data.backup.CopyOfEverything(this, files) }

    // ---- search
    val searchDatabaseHandle: SearchDatabaseHandle = SearchDriverFactory.create(app)
    val searchRepository = SearchRepository(repository, sessionStore, ledgerStore, threadMarkerStore, loopStore, taskStore, searchDatabaseHandle.database)
    val embeddingModelStore by lazy { EmbeddingModelStore(File(files, "embedding-models")) }
    val embeddingModelDownloader by lazy { ModelDownloader(embeddingModelStore.dir) { embeddingModelStore.afterDownload() } }
    val semanticSettings by lazy { PrefsSemanticSettings(app) }
    val semanticSearchService by lazy {
        SemanticSearchService(
            settings = semanticSettings, models = embeddingModelStore, store = LazyVectorStore(File(files, "semantic-vectors.db")),
            corpus = SearchProjectionCorpus(searchDatabaseHandle.database), native = LlamaEmbedNative(), scope = background(),
        )
    }
    val askEverything by lazy { AskEverything(repository, sessionStore, searchRepository, documentStore, { semanticSearchService }) }
}
