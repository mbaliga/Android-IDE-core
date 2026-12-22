// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.di

import android.content.Context
import dev.fonebrew.contracts.common.ProducerRef
import dev.fonebrew.data.*
import dev.fonebrew.data.loop.LoopKeys
import dev.fonebrew.data.record.ChatRecords
import dev.fonebrew.data.record.ModelIdentities
import dev.fonebrew.data.record.RunRecords
import dev.fonebrew.data.search.AskEverything
import dev.fonebrew.data.search.SearchDatabase
import dev.fonebrew.data.search.SearchRepository
import dev.fonebrew.domain.execution.CommandOutcome
import dev.fonebrew.domain.execution.CommandPort
import dev.fonebrew.domain.execution.LaunchSource
import dev.fonebrew.embedding.Embedder
import dev.fonebrew.embedding.EmbeddingLogger
import dev.fonebrew.embedding.PlaceholderEmbedder
import dev.fonebrew.inference.EchoInferenceEngine
import dev.fonebrew.inference.EngineProvider
import dev.fonebrew.inference.InferenceEngine
import dev.fonebrew.inference.ModelRegistry
import dev.fonebrew.inference.echoDevSpecs
import dev.fonebrew.phone.Phone
import dev.fonebrew.service.GenerationService
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The iPhone's wiring. The same parts under the same names as the Android app's AppContainer, so the view
 * models, the loop runner and the copy of everything run unchanged; what only Android can do is not here.
 */
class AppContainer(private val context: Context) {
    private val files get() = context.filesDir
    private val database = AppDatabase(File(files, "data"))

    val repository = MessageTreeRepository(nodes = database.messageNodeDao(), tokenCounts = database.tokenCountDao(), embeddings = database.embeddingDao())
    val ledgerStore = LedgerStore(database.ledgerDao())
    val receiptStore = ReceiptStore(database.receiptDao())
    val embedder: Embedder = PlaceholderEmbedder()
    val embeddingLogger = EmbeddingLogger(embedder, repository)
    private val echoEngine: InferenceEngine = EchoInferenceEngine()

    val providerStore = ProviderStore(context)
    val localModelStore = LocalModelStore(context)
    val modelDownloader = ModelDownloader(localModelStore.dir) { localModelStore.refresh() }
    val downloadCenter = DownloadCenter(context)
    val kvCacheStore = KvCacheStore(context)
    val imageStore = ImageStore(context)
    val imageProviderStore = ImageProviderStore(context)
    val attachmentStore = AttachmentStore(context)
    val documentStore by lazy { dev.fonebrew.data.docs.DocumentStore(root = File(files, "documents"), cache = File(context.cacheDir, "documents"), reader = Phone.documentReader()) }
    val object3dStore = Object3dStore(context)
    val object3dProviderStore = Object3dProviderStore(context)
    val installedThemes by lazy { InstalledThemes(File(files, "themes")) }
    val videoProviderStore by lazy { dev.fonebrew.data.video.VideoProviderStore(context) }
    val videoJobs by lazy {
        dev.fonebrew.data.video.VideoJobs(File(files, "videos"), syncScope, { videoProviderStore.key(it) }, { dev.fonebrew.inference.video.OkHttpVideoNet(it) }, backgroundJobs, keepAwake("video"))
    }
    val sharedIntake = SharedIntake()
    val sessionStore = SessionStore(context)
    val conversationsSource by lazy { ConversationsStore(repository, sessionStore, ledgerStore) }
    val pricingStore = PricingStore(context)
    val notesStore = NotesStore(context)
    val incidentsStore = IncidentsStore(context)
    val councilStore = CouncilStore(context)
    val taskStore = TaskStore(database.taskDao())
    val curationStore = CurationStore(database.verdictDao(), database.messageBookmarkDao(), database.versionDao(), database.compactionDirectiveDao(), database.ghostBranchDao(), database.formStateDao())
    val threadMarkerStore = ThreadMarkerStore(database.threadMarkerDao())
    val delegationStore = DelegationStore(database.delegationEventDao())
    /** Writes nothing: capture is off, and nothing on the iPhone turns it on. */
    val aarsoEventLog = dev.fonebrew.domain.mirror.AarsoEventLog(sink = AarsoFileEventSink.forContext(context), settings = { dev.fonebrew.domain.mirror.AarsoCaptureSettings.OFF })
    val delegationRecorder = DelegationRecorder(delegationStore, aarsoEventLog)
    val threadObserver = ThreadObserver(repository = repository, markerStore = threadMarkerStore, delegationStore = delegationStore, enabled = { sessionStore.observerEnabled.value })
    val freeTierStore = FreeTierStore(context)
    val freeTierUsageStore = FreeTierUsageStore(context)
    val freeTierUpdater = FreeTierUpdater(context)
    val modelCatalogStore = ModelCatalogStore(context)
    val modelCatalogUpdater by lazy { ModelCatalogUpdater(context) }
    val loopStore = LoopStore(context)
    val loopDrafts by lazy { LoopDraftStore(context, loopStore) }
    init {
        dev.fonebrew.domain.loop.LoopCatalogSeeder.seedIfNeeded(alreadySeeded = sessionStore.loopCatalogSeeded.value, markSeeded = { sessionStore.setLoopCatalogSeeded() }, save = { loopStore.save(it) })
    }

    // Git: https only on the iPhone.
    val gitHostStore = GitHostStore(context)
    val gitTransport = GitTransport()
    val gitMirrors by lazy { GitMirrors(File(context.cacheDir, "git")) { host, token -> gitClientWith(dev.fonebrew.data.gitcore.GitHostCredentialProvider({ listOf(host) }, { token })) } }
    val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val nodePages: dev.fonebrew.domain.sync.NodePages by lazy { RoomNodePages(database.nodeSyncDao(), repository) }
    val gitBackup by lazy { GitBackup(nodePages, gitMirrors) }
    val gitBrowse by lazy { GitBrowse(gitTransport, gitMirrors) }
    val gitAccessStore by lazy { dev.fonebrew.data.project.GitAccessStore(context) }
    val gitClient by lazy { gitClientWith(dev.fonebrew.data.gitcore.GitHostCredentialProvider({ gitHostStore.hosts.value }, { gitHostStore.token(it) })) }
    private fun gitClientWith(tokens: dev.fonebrew.domain.gitcore.transport.CredentialProvider) = dev.fonebrew.domain.gitcore.client.GitClient(
        dev.fonebrew.domain.gitcore.JvmFileSystem(),
        dev.fonebrew.data.gitcore.GitTransports(credentials = dev.fonebrew.domain.project.ChainedCredentialProvider(tokens, dev.fonebrew.domain.project.SavedHttpsCredentialProvider({ gitAccessStore.logins.value }, { gitAccessStore.loginSecret(it) }))),
    )
    val projectRegistry by lazy { dev.fonebrew.data.project.ProjectRegistry(File(files, "projects")) }
    private val draftsDir = File(files, "projects/drafts")
    fun draftJournal(p: dev.fonebrew.data.project.ProjectRecord) = dev.fonebrew.data.project.FileDraftJournal(File(draftsDir, p.id), shared = draftsDir)
    val auditBook = kotlinx.coroutines.flow.MutableStateFlow(dev.fonebrew.domain.audit.AuditBook())
    private fun projectFiles(p: dev.fonebrew.data.project.ProjectRecord) = dev.fonebrew.domain.project.ProjectFiles(
        p.id, p.name, projectRegistry.directoryOf(p), dev.fonebrew.domain.workspace.files.Trash(projectRegistry.trashOf(p)), draftJournal(p),
    )
    val projectDesk by lazy {
        dev.fonebrew.ui.develop.project.ProjectController(
            workScope, projectRegistry, projectGit, gitAccessStore, ::projectWorkspace, ::draftJournal, dev.fonebrew.data.project.ProjectPlaceStore(File(files, "projects/place.json")),
            filesOf = ::projectFiles, whenGone = { p -> auditBook.value = auditBook.value.forget(p.id) },
        )
    }
    val projectGit by lazy { dev.fonebrew.domain.project.ProjectGit(gitClient) }
    fun projectWorkspace(p: dev.fonebrew.data.project.ProjectRecord): dev.fonebrew.domain.project.ProjectWorkspace = dev.fonebrew.data.project.PrivateProjectWorkspace(p.id, projectRegistry.directoryOf(p))
    val buildsRepo = BuildsRepo(gitTransport, gitHostStore)
    val loopSyncRepo by lazy { LoopSyncRepo(gitMirrors, gitHostStore, loopStore) }

    /** The agent and loops may ask for a command; an iPhone app can't start one, and says so. */
    val commandService: CommandPort = object : CommandPort {
        override suspend fun run(source: LaunchSource, command: String, target: String, project: String?, waitSeconds: Int) =
            CommandOutcome(CommandOutcome.Kind.UNAVAILABLE, "commands can't run on an iPhone. Push the change and let the project's own checks on GitHub run it, under Develop.")
    }

    val sdModelStore = SdModelStore(context)
    val modelRegistry: ModelRegistry = ModelRegistry(
        providerStore, localModelStore, devSpecs = if (Phone.standInModel) echoDevSpecs() else emptyList(), aiCoreEnabled = { false },
        freeAllowance = { freeAllowanceStore.pick()?.let { ModelRegistry.FreeSeat(it.use?.let { u -> providerStore.byId(u.providerId) }) } }, standIn = { chooser.standIn() },
    )
    val chooser by lazy { Chooser(context, modelRegistry::allSpecs, sizeOf = { s -> localModelStore.models.value.firstOrNull { it.path == s.modelPath }?.sizeBytes }, engineFor = { engineProvider.engineFor(it) }) }
    val freeAllowanceStore by lazy { FreeAllowanceStore(context, providerStore, freeTierUsageStore, freeTierStore::catalog) }
    val pickUpStore by lazy { PickUpStore(context) }
    val chatLimitStore by lazy { ChatLimitStore(context) }
    val cloudUse = CloudUseStore(context)
    val engineProvider: EngineProvider = EngineProvider(echoEngine, providerStore, context, cloudUse::meterFor, wantsLogprobs = { sessionStore.entropyColoring.value })
    val appVersion: String? = context.versionName
    val runRecords by lazy {
        RunRecords(dir = File(files, "runs"), secrets = {
            providerStore.providers.value.mapNotNull { providerStore.apiKey(it.id) } + gitHostStore.hosts.value.mapNotNull { gitHostStore.token(it.id) } + gitAccessStore.logins.value.mapNotNull { gitAccessStore.loginSecret(it.host) }
        })
    }
    val chatRecords by lazy {
        ChatRecords(repository, ledgerStore, receiptStore, threadMarkerStore, runRecords,
            identify = { id -> identify(id?.let(modelRegistry::byId)).let { if (id != null && it.place == dev.fonebrew.domain.record.Place.UNKNOWN) it.copy(model = id) else it } },
            currency = { pricingStore.currencyCode.value }, appVersion = appVersion)
    }
    fun identify(spec: dev.fonebrew.domain.model.ModelSpec?): dev.fonebrew.domain.record.ModelIdentity = ModelIdentities.of(spec, spec?.providerId?.let(providerStore::byId))

    val agentRepoRunner = AgentRepoRunner(
        gitTransport, gitHostStore, modelRegistry, engineProvider, repository, appendLedger = { ledgerStore.append(it) }, priceFor = { pricingStore.book.value.priceFor(it) }, isPriced = { pricingStore.book.value.isExplicit(it) },
        recordFreeTier = { providerId, tokensIn, tokensOut -> freeTierUsageStore.record(providerId, tokensIn, tokensOut) },
        writeDown = AgentRepoRunner.RunWriting(begin = { runRecords.begin(it) }, addTo = { id, events -> runRecords.addTo(id, events) }, identify = { identify(it) }, currency = { pricingStore.currencyCode.value }, appVersion = appVersion),
        mirrors = { gitMirrors },
    )
    val backgroundJobs = BackgroundJobs()
    val generationStatus = GenerationStatus()
    val agentReview = AgentReviewHolder()
    val workScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val loopRun = dev.fonebrew.ui.loops.LoopRunState()
    val loopRunner by lazy { dev.fonebrew.ui.loops.LoopRunner(this, context) }
    val loopsByThemselves by lazy { dev.fonebrew.data.loop.LoopsByThemselves(context, loopStore, backgroundJobs) { loopRunner } }
    val loopKeys by lazy { LoopKeys(context) }
    private fun keepAwake(what: String): (Boolean) -> Unit = { on -> if (on) GenerationService.start(context, what) else GenerationService.stop(context, what) }
    val agentWork = AgentWork(
        scope = workScope, run = { ask, cancel, observer -> agentRepoRunner.runAgent(ask.objective, ask.picks, ask.modelId, budgets = ask.budgets, cancel = cancel, observer = observer) },
        jobs = backgroundJobs, review = agentReview, keepAlive = keepAwake("agent"),
    )
    val agentChoices by lazy { AgentChoiceStore(context) }
    fun isPriced(spec: dev.fonebrew.domain.model.ModelSpec): Boolean = spec.isOnDevice || engineProvider.engineFor(spec)?.let { pricingStore.book.value.isExplicit(it.tokenizerId) } == true
    val projectAgentWork by lazy {
        ProjectAgentWork(workScope, agentRepoRunner, projectGit, pathOf = { projectRegistry.directoryOf(it).absolutePath }, workspaceOf = ::projectWorkspace,
            journalOf = ::draftJournal, commands = { commandService }, identity = { gitAccessStore.identity() }, allowCommands = { }, judge = ::judgeFor, jobs = backgroundJobs, chooser = chooser, keepAlive = keepAwake("agent-project"))
    }
    internal suspend fun judgeFor(spec: dev.fonebrew.domain.model.ModelSpec, engine: InferenceEngine): dev.fonebrew.domain.drift.OnTaskJudge? {
        if (spec.isOnDevice) return OnPhoneJudge(spec.displayName, engine)
        val here = modelRegistry.allSpecs().firstOrNull { it.isOnDevice && engineProvider.isRunnable(it) && it.modelPath != null } ?: return null
        val local = engineProvider.engineFor(here) ?: return null
        return try { local.loadModel(here.modelPath!!, here.contextWindow); OnPhoneJudge(here.displayName, local) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    }

    private val till = dev.fonebrew.domain.cost.Till()
    private suspend fun countCloud(spec: dev.fonebrew.domain.model.ModelSpec, engine: InferenceEngine, under: String) {
        val u = (engine as? dev.fonebrew.inference.cloud.CloudEngine)?.lastUsage?.takeIf { it.totalTokens > 0 } ?: return
        spec.providerId?.let { freeTierUsageStore.record(it, u.inputTokens.toLong(), u.outputTokens.toLong()) }
        ledgerStore.append(dev.fonebrew.domain.ledger.LedgerCapture.singleTurn(
            System.currentTimeMillis(), under, java.util.UUID.randomUUID().toString(), null, spec.id, spec.providerId ?: "cloud", dev.fonebrew.domain.ledger.Tier.CLOUD, u.inputTokens.toLong(), u.outputTokens.toLong(),
            till.take(u, pricingStore.book.value.priceFor(engine.tokenizerId)), 0, dev.fonebrew.domain.ledger.Status.COMPLETE, false))
    }
    private val chatBusy: Flow<Boolean> get() = generationStatus.state.map { it.phase != GenerationStatus.Phase.IDLE }.distinctUntilChanged()
    val onPhoneWriter by lazy { OnPhoneWriter(modelRegistry::allSpecs, { sessionStore.activeModelId.value }, { engineProvider.engineFor(it) }, chatBusy) { spec, engine -> countCloud(spec, engine, "tidying") } }
    val organiser by lazy { dev.fonebrew.data.organise.Organiser(workScope, repository, sessionStore, dev.fonebrew.data.organise.OrganiseStore(context), onPhoneWriter) }
    fun startOrganiser() { organiser.watch(chatBusy) { sessionStore.activeLeafId.value }; organiser.schedule(context) }
    /** Chats and loops sent to one Git host by themselves, when a person turned that on. */
    val gitCopiesByItself by lazy {
        dev.fonebrew.data.backup.GitCopiesByItself(context, { id ->
            val h = gitHostStore.hosts.value.firstOrNull { it.id == id }
            when {
                h == null -> Result.failure(IllegalStateException("that host isn't connected any more"))
                !gitHostStore.canSignIn(h) -> Result.failure(IllegalStateException("it needs a token"))
                else -> { val token = gitHostStore.token(id).orEmpty(); gitBackup.backUp(h, token).mapCatching { loopSyncRepo.push(h to token).getOrThrow(); Unit } }
            }
        })
    }
    val branchNoteStore by lazy { BranchNoteStore(context) }

    val incognito by lazy {
        dev.fonebrew.data.incognito.IncognitoChat(workScope, modelRegistry::byId, { engineProvider.engineFor(it) },
            busy = { if (generationStatus.state.value.phase == GenerationStatus.Phase.IDLE) null else "Another chat is still being answered. Try again when it is done." },
            keepAlive = keepAwake("incognito"), count = { spec, engine -> countCloud(spec, engine, dev.fonebrew.data.incognito.IncognitoChat.USAGE_ID) })
    }
    fun openIncognito() {
        val here = listOfNotNull(sessionStore.activeModelId.value?.let(modelRegistry::byId)) + modelRegistry.allSpecs()
        incognito.open(here.firstOrNull { it.isOnDevice && it.runtime != dev.fonebrew.domain.model.Runtime.ECHO_DEV && engineProvider.isRunnable(it) }?.id ?: sessionStore.activeModelId.value?.let(modelRegistry::byId)?.takeIf { it.isOnDevice }?.id)
    }
    val copyOfEverything by lazy { dev.fonebrew.data.backup.CopyOfEverything(this, files) }

    val searchRepository by lazy { SearchRepository(repository, sessionStore, ledgerStore, threadMarkerStore, loopStore, taskStore, SearchDatabase()) }
    val askEverything by lazy { AskEverything(repository, sessionStore, searchRepository, documentStore, { null }) }
}
