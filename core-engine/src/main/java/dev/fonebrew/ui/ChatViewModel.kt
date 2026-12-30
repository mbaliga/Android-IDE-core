package dev.fonebrew.ui

import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.AttachmentStore
import dev.fonebrew.data.docs.DocumentLookup
import dev.fonebrew.domain.cost.ChatLimits
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocPlace
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.roughTokens
import dev.fonebrew.data.DeviceInfo
import dev.fonebrew.data.DownloadCenter
import dev.fonebrew.data.ImageProviderStore
import dev.fonebrew.data.ImageStore
import dev.fonebrew.data.KvCacheStore
import dev.fonebrew.data.LocalModelStore
import dev.fonebrew.data.MessageTreeRepository
import dev.fonebrew.data.ModelDownloader
import dev.fonebrew.data.PickUpStore
import dev.fonebrew.data.ProviderStore
import dev.fonebrew.data.Intake
import dev.fonebrew.data.SdModelStore
import dev.fonebrew.data.SessionStore
import dev.fonebrew.data.SharedIntake
import dev.fonebrew.domain.catalog.CatalogModel
import dev.fonebrew.domain.catalog.ModelCatalogMapper
import dev.fonebrew.domain.catalog.ModelSizing
import dev.fonebrew.domain.catalog.SizedModel
import dev.fonebrew.flavor.InvocationFeatures
import dev.fonebrew.domain.device.DeviceSpec
import dev.fonebrew.domain.GeneratedToken
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.council.Council
import dev.fonebrew.domain.council.SeveralModels
import dev.fonebrew.domain.image.ImageParams
import dev.fonebrew.domain.image.PictureMaker
import dev.fonebrew.domain.image.PictureMakers
import dev.fonebrew.domain.object3d.Object3dFormat
import dev.fonebrew.domain.object3d.Object3dFormatSniffer
import dev.fonebrew.domain.object3d.ProceduralSceneCodec
import dev.fonebrew.domain.instrument.TokenStats
import dev.fonebrew.domain.model.ContextCheck
import dev.fonebrew.domain.model.DefaultModelPolicy
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.domain.model.checkContext
import dev.fonebrew.domain.net.Trouble
import dev.fonebrew.domain.template.ChatTemplates
import dev.fonebrew.domain.tree.Attachments
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.CutShort
import dev.fonebrew.domain.tree.SummaryRoom
import dev.fonebrew.domain.tree.Nodes
import dev.fonebrew.domain.tree.PathView
import dev.fonebrew.domain.tree.Sources
import dev.fonebrew.domain.tree.TreeOutline
import dev.fonebrew.domain.tree.Voices
import dev.fonebrew.domain.tree.forModel
import dev.fonebrew.domain.text.Thinking
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import dev.fonebrew.data.Object3dNodeMeta
import dev.fonebrew.data.Object3dSource
import dev.fonebrew.embedding.EmbeddingLogger
import dev.fonebrew.inference.EngineGenerator
import dev.fonebrew.inference.EngineProvider
import dev.fonebrew.inference.InferenceEngine
import dev.fonebrew.inference.ModelRegistry
import dev.fonebrew.inference.image.ImageEngineFactory
import dev.fonebrew.inference.object3d.CloudObject3dEngineFactory
import dev.fonebrew.inference.object3d.ProceduralObjectEngine
import dev.fonebrew.inference.object3d.ProceduralOutcome
import dev.fonebrew.service.GenerationService
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The slice of [EngineProvider] the chat loop uses. A seam so a JVM test can hand the real
 * [ChatViewModel] a scripted engine (EngineProvider itself is final and reaches for native
 * libraries and the Keystore); production wraps the real provider in [ProviderChatEngines].
 */
interface ChatEngines {
    fun engineFor(spec: ModelSpec, webSearchEnabled: Boolean = false): InferenceEngine?
    fun isRunnable(spec: ModelSpec): Boolean
    fun unavailableReason(spec: ModelSpec): String?
    suspend fun unloadLocalModel()
}

/** Pure delegation to the real [EngineProvider] — no behaviour of its own. */
class ProviderChatEngines(private val provider: EngineProvider) : ChatEngines {
    override fun engineFor(spec: ModelSpec, webSearchEnabled: Boolean): InferenceEngine? =
        provider.engineFor(spec, webSearchEnabled)
    override fun isRunnable(spec: ModelSpec): Boolean = provider.isRunnable(spec)
    override fun unavailableReason(spec: ModelSpec): String? = provider.unavailableReason(spec)
    override suspend fun unloadLocalModel() = provider.unloadLocalModel()
}

/** Where a turn is in its lifecycle, for the progress indicator. */
enum class GenPhase { IDLE, LOADING, GENERATING }

/** A switchable model as shown in the picker. */
data class ModelOption(
    val id: String,
    val displayName: String,
    val contextWindow: Int,
    val runnable: Boolean,
    val watched: Boolean,
    /** File size for downloaded on-device models; null for cloud/dev specs. */
    val sizeBytes: Long? = null,
    /** The debug build's echo stand-in: it repeats the message and is never offered as a model. */
    val standIn: Boolean = false,
)

/**
 * The composer mode: one voice, a council of them (never labelled "MoE"), an
 * image turn (§6 of the spatial redesign — Images is a mode, not a room), or a
 * 3D-object turn (docs/design/objects-3d.md §1 — same "mode, not a room" shape).
 */
enum class ComposerMode { SINGLE, PERSONAS, MODELS, IMAGE, OBJECT3D }

/** docs/design/objects-3d.md §1's mini-chooser: which engine a 3D generation uses.
 *  On-device is always the default (binding rule 2); cloud is the explicit, per-use opt-in. */
enum class Object3dGenScope { ON_DEVICE, CLOUD }

/** One voice in the council panel (§4b) — streaming or persisted. */
data class CouncilCard(
    val agent: String,
    val text: String,
    val done: Boolean,
    val nodeId: String?,
    /** What this voice was given to read, and any document it should have had and didn't. */
    val places: List<DocPlace> = emptyList(),
    val missing: List<DocRef> = emptyList(),
    /** Set where it ended before it was done: how, in a sentence. */
    val cut: String? = null,
)

/** A model in the cloud that is about to be sent what is written. */
data class CloudVoice(val modelId: String, val name: String)

/**
 * A photo picked or captured but not yet sent (daily-driver.md W1 — vision input): already
 * downscaled + re-encoded and saved via [AttachmentStore] (so the strip can thumbnail it via
 * [com.asystemofcells.hyle.cells.FileImage] like any other on-disk image), just not yet attached to a
 * sent user node. [id] is a local-only key for the composer strip's remove action, not a tree id.
 */
data class PendingAttachment(
    val id: String,
    val path: String,
    val mime: String,
)

data class ChatUiState(
    val steps: List<PathView.Step> = emptyList(),
    /** Per-token while streaming, so the UI can colour by entropy/confidence (§5a). */
    val streamingTokens: List<GeneratedToken> = emptyList(),
    val isGenerating: Boolean = false,
    val models: List<ModelOption> = emptyList(),
    val activeModelId: String = "",
    val activeModelLabel: String = "",
    val context: ContextCheck? = null,
    /** Input/output token ratio for the visible path (§5a). */
    val tokenStats: TokenStats? = null,
    /** THREAD_TOPOLOGY_PLAN.md WP7: the last completed turn's per-token stream, kept past the
     *  point [Transient.stream] resets to empty when generation finishes — so the Instruments
     *  panel's TokenHeatmap can inspect the turn that just finished, not only a still-streaming
     *  one. Empty until a turn has completed this session. */
    val lastTurnTokens: List<GeneratedToken> = emptyList(),
    /** THREAD_TOPOLOGY_PLAN.md WP7: "what does the model see" for the active leaf's effective
     *  (compaction-boundary-aware) path — [dev.fonebrew.domain.scope.ContextAssembly]'s own ledger,
     *  wired for the first time by [dev.fonebrew.domain.instrument.InstrumentsAssembly]. Null with
     *  no active leaf. */
    val instrumentsAssembly: dev.fonebrew.domain.scope.ContextAssembly.Assembled? = null,
    /** THREAD_TOPOLOGY_PLAN.md WP8: this conversation's "delegated N · kept N · reverted N"
     *  rollup for the Instruments panel's descriptive card — see [dev.fonebrew.domain.thread.DelegationCounts]. */
    val delegationCounts: dev.fonebrew.domain.thread.DelegationCounts.Counts = dev.fonebrew.domain.thread.DelegationCounts.EMPTY,
    val prefillPending: Boolean = false,
    val engineAvailable: Boolean = true,
    /** True when no model is active at all — the first-run / setup state. */
    val noModelActive: Boolean = false,
    /** The active "model" is the debug build's echo stand-in, which only repeats the message back. */
    val standInActive: Boolean = false,
    /** The 3D object asked for last is still being made at its service, and paid for. */
    val beingMade: Boolean = false,
    /** The last few messages alone, which shortening leaves word for word, are more than the model can read. */
    val newestTooLong: Boolean = false,
    /** With no model on this phone: one in the cloud that could answer, the last one picked first. It is only ever offered, because the cloud is a choice each time. */
    val cloudOffer: CloudVoice? = null,
    /** …and the user picked it by name, so sending to it is what they asked for. */
    val standInChosen: Boolean = false,
    /** Why the active model can't run (cloud needs a key, GGUF needs native build). */
    val unavailableReason: String? = null,
    /** A runtime error from the last turn (model load / generation failure). */
    val error: String? = null,
    /** The visible path ends on a user turn with no reply — Retry can regenerate. */
    val canRegenerate: Boolean = false,
    val genPhase: GenPhase = GenPhase.IDLE,
    /** On-demand prompt rewrite (§6b): a suggested rewrite of the input, or null. */
    val promptSuggestion: String? = null,
    val rewriting: Boolean = false,
    /** Council (§4b): whether council mode is on, and the current panel of voices. */
    val councilEnabled: Boolean = false,
    val councilCards: List<CouncilCard> = emptyList(),
    /** While several answer: the ones of them that would answer from the cloud. */
    val cloudVoices: List<CloudVoice> = emptyList(),
    /** Council diversity: false = personas (one model, many hats), true = different models. */
    val modelDiversity: Boolean = false,
    /** Image mode (§6): send generates an image turn instead of a text turn. */
    val imageMode: Boolean = false,
    /** Who makes the next image; null while nobody has been picked and no model on this phone can. */
    val pictureMaker: PictureMaker? = null,
    /** 3D-object mode (docs/design/objects-3d.md §1): send generates/imports a 3D-object turn
     *  instead of a text turn, against [object3dScope]. */
    val object3dMode: Boolean = false,
    val object3dScope: Object3dGenScope = Object3dGenScope.ON_DEVICE,
    /** Can the active model take image input (W1)? Gates the composer's Photo/Camera rows —
     *  they stay visible-but-disabled-with-reason when this is false, never hidden (legibility). */
    val activeSupportsVision: Boolean = false,
    /** The composer's globe-chip toggle (W2 — web search): per-turn opt-in, default off
     *  (cloud extras are opt-in — CLAUDE.md rule 2). Lives here, not a bare `remember{}` in
     *  ChatScreen — same reasoning as [pendingAttachments]. */
    val webSearchOn: Boolean = false,
    /** Can the active model use server-side web search (W2)? Gates the globe chip the same
     *  way [activeSupportsVision] gates Photo/Camera — visible-but-disabled-with-reason. */
    val activeSupportsSearch: Boolean = false,
    /** The documents this chat answers from: what the next message will carry. */
    val documents: List<DocRef> = emptyList(),
    /** The question this chat stands at has an answer further on, as after a branch from it. */
    val answered: Boolean = false,
    /** The service that would make a 3D object in the cloud. */
    val object3dMaker: String? = null,
    /** The active model answers off this phone, so passages it is given leave the phone. */
    val activeIsCloud: Boolean = false,
    /** Who would answer on a free allowance now; null while those are off. */
    val free: dev.fonebrew.domain.cost.FreePick? = null,
    /** This chat asks whoever has room in a free allowance, and [activeModelId] is who that is now. */
    val onFree: Boolean = false,
    /** A model on this phone chooses who answers each message; [activeModelId] only stands in for it. */
    val choosing: Boolean = false,
    /** That choice can be offered: it is turned on, and there is more than one model to choose from. */
    val canChoose: Boolean = false,
    /** It is choosing right now. */
    val deciding: Boolean = false,
    /** A summary is being written, for a chat or a branch that starts from one. */
    val summarizing: Boolean = false,
    /** What is being written now comes from the cloud. */
    val answeringInCloud: Boolean = false,
) {
    val composerMode: ComposerMode
        get() = when {
            imageMode -> ComposerMode.IMAGE
            object3dMode -> ComposerMode.OBJECT3D
            councilEnabled && modelDiversity -> ComposerMode.MODELS
            councilEnabled -> ComposerMode.PERSONAS
            else -> ComposerMode.SINGLE
        }
    /** No model that can answer is ready: the new-chat screen offers the downloads. */
    val offersModel: Boolean get() = noModelActive || standInActive

    /** Sending waits for a real model, unless the stand-in was picked on purpose. */
    val sendWaitsForModel: Boolean get() = noModelActive || (standInActive && !standInChosen)
    val streamingText: String? get() = if (isGenerating) streamingTokens.joinToString("") { it.text } else null
    val councilPending: Boolean get() = councilCards.isNotEmpty()
}

private data class Transient(
    val stream: StreamState = StreamState(),
    val newestTooLong: Boolean = false,
        val context: ContextCheck? = null,
    val tokenStats: TokenStats? = null,
    /** THREAD_TOPOLOGY_PLAN.md WP7 — see [ChatUiState.lastTurnTokens]. */
    val lastTurnTokens: List<GeneratedToken> = emptyList(),
    /** THREAD_TOPOLOGY_PLAN.md WP7 — see [ChatUiState.instrumentsAssembly]. */
    val instrumentsAssembly: dev.fonebrew.domain.scope.ContextAssembly.Assembled? = null,
    /** THREAD_TOPOLOGY_PLAN.md WP8 — see [ChatUiState.delegationCounts]. */
    val delegationCounts: dev.fonebrew.domain.thread.DelegationCounts.Counts = dev.fonebrew.domain.thread.DelegationCounts.EMPTY,
    val prefillPending: Boolean = false,
    val error: String? = null,
    val genPhase: GenPhase = GenPhase.IDLE,
    val promptSuggestion: String? = null,
    val rewriting: Boolean = false,
    val whoAfter: String? = null,
    val councilMode: Boolean = false,
    val modelDiversity: Boolean = false,
    val imageMode: Boolean = false,
    val pictureMaker: PictureMaker? = null,
    val object3dMode: Boolean = false,
    /** Which of the 3D services was picked; the first one with a key when none was. */
    val object3dService: String? = null,
    val object3dScope: Object3dGenScope = Object3dGenScope.ON_DEVICE,
    /** Live per-agent streaming during a council fan-out; null when not fanning. */
    val councilStreaming: List<CouncilCard>? = null,
    /** W2: the composer's globe-chip search toggle. Default off. */
    val webSearchOn: Boolean = false,
    /** Documents added or taken off since the last message; null while nothing has changed. */
    val documents: List<DocRef>? = null,
    val deciding: Boolean = false,
    /** A summary is being written, for a chat or a branch that starts from one. */
    val summarizing: Boolean = false,
    /** The model writing now, which is not the chat's own when this phone chose another. */
    val answering: String? = null,
)

/** This phone suggests a cloud model for a message, and nothing goes there until the person says so. */
class CloudSuggestion(
    val to: String,
    val line: String,
    /** The model that would answer here instead, or null when there is none that can. */
    val here: String?,
    internal val go: () -> Unit,
    internal val stay: (() -> Unit)?,
    internal val words: String?,
)

private data class StreamState(
    val tokens: List<GeneratedToken> = emptyList(),
    val isGenerating: Boolean = false,
)

/**
 * Drives the chat loop, branching, model switching, and the light instrumentation
 * (handoff §2/§3/§5a). The visible conversation is the path from the root to
 * [activeLeafId]; the active model sets the template, tokenizer, and window.
 */
class ChatViewModel(
    private val repository: MessageTreeRepository,
    private val registry: ModelRegistry,
    private val engines: ChatEngines,
    private val providers: ProviderStore,
    private val locals: LocalModelStore,
    private val embeddingLogger: EmbeddingLogger,
    private val kvCache: KvCacheStore,
    private val sharedIntake: SharedIntake,
    private val session: SessionStore,
    private val downloadCenter: DownloadCenter,
    private val downloader: ModelDownloader,
    private val imageStore: ImageStore,
    private val attachmentStore: AttachmentStore,
    private val imageProviders: ImageProviderStore,
    private val object3dStore: dev.fonebrew.data.Object3dStore,
    private val object3dProviders: dev.fonebrew.data.Object3dProviderStore,
    private val sdModels: SdModelStore,
    private val pricingStore: dev.fonebrew.data.PricingStore,
    private val freeTierUsage: dev.fonebrew.data.FreeTierUsageStore,
    private val councilStore: dev.fonebrew.data.CouncilStore,
    private val ledgerStore: dev.fonebrew.data.LedgerStore,
    private val catalogStore: dev.fonebrew.data.ModelCatalogStore,
    private val curationStore: dev.fonebrew.data.CurationStore,
    private val threadMarkerStore: dev.fonebrew.data.ThreadMarkerStore,
    private val delegationStore: dev.fonebrew.data.DelegationStore,
    private val delegationRecorder: dev.fonebrew.data.DelegationRecorder,
    private val receiptStore: dev.fonebrew.data.ReceiptStore,
    private val aarsoEventLog: dev.fonebrew.domain.mirror.AarsoEventLog,
    private val threadObserver: dev.fonebrew.data.ThreadObserver,
    private val taskStore: dev.fonebrew.data.TaskStore,
    private val appContext: Context,
    /** Test seam: the live hardware read. Production default is [DeviceInfo.read] on [appContext]. */
    deviceSpecReader: () -> DeviceSpec = { DeviceInfo.read(appContext) },
    /** Process-scoped mirror of [GenPhase] for the home-screen widgets (docs/widgets.md); null in
     *  callers that don't wire one. The chat stays the only writer and the source of truth. */
    private val generationStatus: dev.fonebrew.data.GenerationStatus? = null,
    /** Test seam: the foreground service that keeps an on-device turn alive. Production default is [GenerationService]. */
    private val startGenerationService: () -> Unit = { GenerationService.start(appContext) },
    private val stopGenerationService: () -> Unit = { GenerationService.stop(appContext) },
    /** Test seam: the one-shot `!` shell escape runner. Production default is [dev.fonebrew.data.remote.LocalExec]. */
    private val shellExec: suspend (String, File) -> String = { command, dir -> dev.fonebrew.data.remote.LocalExec.run(command, dir) },
    /** Test seam: replaces only the BitmapFactory decode/downscale/save step of a pending photo. Null = the real one. */
    private val photoStore: ((ByteArray) -> String?)? = null,
    /** Finds the documents a chat was given; null in callers that don't wire one. */
    private val documents: DocumentLookup? = null,
    /** Makes videos with a provider the person added; null in callers that don't wire one. */
    private val videos: dev.fonebrew.data.video.VideoJobs? = null,
    private val chatLimits: dev.fonebrew.data.ChatLimitStore? = null,
    private val freeAllowance: dev.fonebrew.data.FreeAllowanceStore? = null,
    private val pickUp: PickUpStore? = null,
    private val chooser: dev.fonebrew.data.Chooser? = null,
    /** Where a whole chat is looked through, away from the screen. A test puts it on its own clock. */
    private val aside: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
    private val writer: dev.fonebrew.data.OnPhoneWriter? = null,
    private val branchNoteStore: dev.fonebrew.data.BranchNoteStore? = null,
    /** Test seam: keeps the app going while a model on this phone chooses who answers. */
    private val choosingService: (Boolean) -> Unit = { if (it) GenerationService.start(appContext, "choosing") else GenerationService.stop(appContext, "choosing") },
) : ViewModel() {

    /** The question an answer was cut off for before a word of it was written, when the app was closed. */
    private val _unanswered = MutableStateFlow<String?>(null)
    val unanswered: StateFlow<String?> = _unanswered.asStateFlow()

    /** Which chat the message box belongs to: its first message, or [PickUpStore.NEW]. */
    val draftKey: StateFlow<String> get() = _draftKey
    /** Whether [draftKey] is the open chat's already. What another app shares waits for that, or it would land in another chat's words. */
    val settled: StateFlow<Boolean> get() = _settled
    private val _settled = MutableStateFlow(false)
    private val _draftKey = MutableStateFlow(PickUpStore.NEW)
    private var carryDraft = false
    /** The chat that is being opened, until [draftKey] is its. */
    private var headed: String? = null
    fun draft(): String = waiting?.takeIf { it.chat == _draftKey.value }?.typed ?: pickUp?.draft(_draftKey.value).orEmpty()
    fun keepDraft(chat: String, text: String) {
        val w = waiting?.takeIf { it.chat == chat }?.also { it.typed = text }
        pickUp?.setDraft(chat, if (w == null) text else listOf(w.words, text).filter { it.isNotBlank() }.joinToString("\n\n"))
    }

    /** Words that left the box and aren't in the chat yet, because it is still being chosen who gets them. Until they are, they stay a draft, with what is [typed] since. */
    private class Waiting(val chat: String, val words: String, var typed: String)
    private var waiting: Waiting? = null
    private fun waitWith(words: String) {
        val since = draft().takeIf { it.trim() != words.trim() }.orEmpty()
        waiting = Waiting(_draftKey.value, words, since)
        keepDraft(_draftKey.value, since)
    }
    /** They are in the chat, or on their way back to the box. */
    private fun doneWaiting() {
        waiting?.let { waiting = null; pickUp?.setDraft(it.chat, it.typed) }
        choosingService(false)
    }
    private fun giveBack(words: String?) { doneWaiting(); _givenBack.value = words }

    /** Where someone was reading when the app was closed; given once, and only for the chat that is open. */
    fun placeToReturnTo(): PickUpStore.Place? = pickUp?.place?.takeIf { it.leafId == activeLeafId.value }
    fun keepPlace(nodeId: String?, offset: Int) {
        val leaf = activeLeafId.value
        pickUp?.place = if (nodeId == null || leaf == null) null else PickUpStore.Place(leaf, nodeId, offset)
    }

    /**
     * What an answer had come to when the app was closed, or when it couldn't be written down. It leaves the store only
     * once it stands in the chat: false when that didn't work, as on a full phone. Then it goes on waiting.
     */
    private suspend fun bringBack(store: PickUpStore, u: PickUpStore.Unfinished): Boolean {
        try {
            val asked = repository.node(u.parentId)
            when {
                asked == null || repository.node(u.id) != null -> Unit
                u.text.isBlank() -> if (repository.tree().childrenOf(u.parentId).isEmpty()) _unanswered.value = u.parentId
                else -> {
                    repository.insert(
                        Nodes.child(
                            asked, Role.ASSISTANT, u.text.trim(), u.at, modelId = u.modelId,
                            metadata = mapOf("stopped" to "true", Conversations.INTERRUPTED_KEY to "true"), idGen = { u.id },
                        ),
                    )
                    if (activeLeafId.value == u.parentId) moveLeaf(u.id)
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            transient.value = transient.value.copy(error = if (Trouble.isFull(e)) ANSWER_WAITS else Trouble.of(e, ANSWER_WAITS))
            return false
        }
        if (store.unfinished?.id == u.id) store.unfinished = null
        return true
    }

    private suspend fun pickUpWhereItStopped(store: PickUpStore) {
        val left = store.unfinished // now, before a new question can put its own here
        kotlinx.coroutines.yield() // called from init: let the rest of this object be built first
        left?.let { bringBack(store, it) }
        val root = activeLeafId.value?.let { Conversations.rootOf(repository.tree(), it) } ?: PickUpStore.NEW
        _draftKey.value = root
        store.documents(root)?.let { transient.value = transient.value.copy(documents = it) }
        viewModelScope.launch {
            combine(activeLeafId, repository.observeTree()) { leaf, tree -> if (leaf == null) PickUpStore.NEW else Conversations.rootOf(tree, leaf) }
                .collect { key ->
                    if (key == null || key == _draftKey.value) return@collect // the new message hasn't reached the tree yet
                    // Another chat was opened with the question about the cloud still up. It was about the old one, where the words stay.
                    if (_cloudSuggestion.value != null) { _cloudSuggestion.value = null; waiting = null }
                    if (carryDraft && _draftKey.value == PickUpStore.NEW) store.moveDraft(PickUpStore.NEW, key)
                    carryDraft = false
                    headed = null
                    _draftKey.value = key
                    // The documents that were picked there and not sent are back with the words.
                    if (transient.value.documents == null) store.documents(key)?.let { transient.value = transient.value.copy(documents = it) }
                }
        }
        viewModelScope.launch { transient.map { it.documents }.distinctUntilChanged().collect {
            // On the way to another chat they leave the box, not the chat they were picked in.
            if (headed == null || headed == _draftKey.value) store.setDocuments(_draftKey.value, it)
        } }
        viewModelScope.launch { _pendingAttachments.collect { l -> store.photos = l.map { PickUpStore.Photo(it.id, it.path, it.mime) } } }
    }

    /** Has the model go on with an answer that was cut off. What it wrote stays where it is. */
    fun goOn() = send("Go on from where you stopped.")

    fun answerNow() { _unanswered.value = null; regenerate() }

    /** Content routed in from share / text-selection / assist (§7). */
    val intake: StateFlow<Intake?> get() = sharedIntake.pending
    fun consumeIntake(): Intake? = sharedIntake.consume()

    // Restored from the previous session and written through on every change,
    // so the app reopens where the user left it instead of an empty chat.
    private val activeLeafId = MutableStateFlow(session.activeLeafId.value)
    private val activeModelId = MutableStateFlow(
        if (choosing(session.activeModelId.value)) session.activeModelId.value
        else DefaultModelPolicy.resolveActive(registry.allSpecs(), session.activeModelId.value)?.id,
    )
    /**
     * Where the turn in flight runs, for the home-screen widgets' provenance mark (binding rule 2), when
     * it is not simply the active model: set by the image, 3D and Council paths before they start and
     * cleared when they end. Null for every turn that runs on [activeModelId].
     */
    private val turnRunOnDevice = MutableStateFlow<Boolean?>(null)

    private data class MirroredTurn(
        val phase: GenPhase,
        val mode: dev.fonebrew.data.GenerationStatus.Mode,
        val modelId: String?,
        val runOnDevice: Boolean?,
    )

    /** Who answers from here on: one, personas or several models. An image or an object is made by one. */
    private fun Transient.answeredBy(who: String): Transient = (who != Voices.SINGLE && !imageMode && !object3dMode).let { several ->
        copy(councilMode = several, modelDiversity = several && who == Voices.MODELS, whoAfter = who.takeIf { imageMode || object3dMode })
    }

    /** Who answers once a picture or an object is made: whoever did before. */
    private fun Transient.whoAnswers(): String = whoAfter ?: if (!councilMode) Voices.SINGLE else if (modelDiversity) Voices.MODELS else Voices.PERSONAS

    /** What was picked for one chat doesn't go along into another: its documents, the web, and a service that makes pictures or objects. */
    private fun Transient.forAnotherChat(chat: String) = if (chat == _draftKey.value) this else copy(documents = null).withoutServices()

    private fun Transient.withoutServices() = copy(
        webSearchOn = false,
        imageMode = imageMode && pictureMaker?.cloud != true,
        object3dMode = object3dMode && object3dScope != Object3dGenScope.CLOUD,
    )

    private val transient = MutableStateFlow(
        // A chat that is opened again is set to its own in a moment, below.
        Transient().answeredBy(session.councilDefault.value),
    )

    init {
        // A persisted leaf can be stale only if the DB was wiped (the tree is
        // append-only); fall back to a fresh chat rather than a broken path.
        viewModelScope.launch {
            val leaf = activeLeafId.value
            if (leaf != null && repository.node(leaf) == null) moveLeaf(null)
            // Unless another chat was opened meanwhile, as from the home screen.
            else if (leaf != null) Voices.answering(repository.tree(), leaf).let { who -> if (activeLeafId.value == leaf) transient.value = transient.value.answeredBy(who) }
            try { pickUp?.let { pickUpWhereItStopped(it) } } finally { _settled.value = true }
        }
        // When a download lands and no real model is active yet, adopt it. On-device
        // only — DefaultModelPolicy never resolves to a cloud model.
        viewModelScope.launch {
            var seen: Set<String>? = null
            locals.models.collect { models ->
                val names = models.mapTo(HashSet()) { it.name }
                val landed = seen?.let { (names - it).isNotEmpty() } ?: false
                seen = names
                adoptRealModel(landed)
            }
        }
        // Same adoption, for the moment the onboarding wizard confirms on-device Gemini Nano.
        viewModelScope.launch {
            var before: Boolean? = null
            session.aiCoreEnabled.collect { on ->
                adoptRealModel(landed = before == false && on)
                before = on
            }
        }
        // Home-screen widgets: mirror the phase (and which composer mode it belongs to) plus the
        // active model id to process scope. Read-only from here on; no turn logic changes.
        generationStatus?.let { status ->
            viewModelScope.launch {
                combine(
                    transient.map { t ->
                        val mode = when {
                            t.imageMode -> dev.fonebrew.data.GenerationStatus.Mode.IMAGE
                            t.object3dMode -> dev.fonebrew.data.GenerationStatus.Mode.OBJECT_3D
                            t.councilMode -> dev.fonebrew.data.GenerationStatus.Mode.COUNCIL
                            else -> dev.fonebrew.data.GenerationStatus.Mode.TEXT
                        }
                        t.genPhase to mode
                    }.distinctUntilChanged(),
                    activeModelId,
                    turnRunOnDevice,
                ) { (phase, mode), modelId, runOnDevice -> MirroredTurn(phase, mode, modelId, runOnDevice) }
                    .distinctUntilChanged()
                    .collect { t ->
                        val mirrored = when (t.phase) {
                            GenPhase.IDLE -> dev.fonebrew.data.GenerationStatus.Phase.IDLE
                            GenPhase.LOADING -> dev.fonebrew.data.GenerationStatus.Phase.LOADING
                            GenPhase.GENERATING -> dev.fonebrew.data.GenerationStatus.Phase.GENERATING
                        }
                        status.report(mirrored, t.mode, t.modelId, t.runOnDevice)
                    }
            }
        }
    }

    // The in-flight token collection; cancelling it is how Stop works. The local
    // engine's Flow already requests a native stop in its awaitClose, and cloud
    // engines cancel their SSE call — partial text survives and is persisted.
    private var generationJob: Job? = null
    private var stopRequested = false

    /** Stop the current generation, keeping whatever streamed so far. */
    fun stopGeneration() {
        stopRequested = true
        generationJob?.cancel()
    }

    /**
     * Run [collect] as a cancellable child, swallowing the cancellation (a stop
     * keeps partial output) but re-throwing real engine errors in the caller.
     */
    private suspend fun collectCancellable(collect: suspend () -> Unit) {
        var genError: Throwable? = null
        val job = viewModelScope.launch {
            try {
                collect()
            } catch (t: Throwable) {
                if (t !is CancellationException) genError = t
            }
        }
        generationJob = job
        job.join()
        generationJob = null
        genError?.let { throw it }
    }

    private fun moveLeaf(id: String?) {
        activeLeafId.value = id
        session.setActiveLeafId(id)
    }

    private fun setActiveModel(id: String?) {
        activeModelId.value = id
        session.setActiveModelId(id)
    }

    /**
     * Give the chat a real model the moment one exists. The echo stand-in a debug build registers is
     * not a model: it gives way as soon as there is something to replace it with, unless the user
     * picked it by name (then only a download that has just [landed] replaces it).
     */
    private fun adoptRealModel(landed: Boolean) {
        if (choosing()) return
        val current = activeModelId.value?.let { registry.byId(it) }
        val replaceable = current == null ||
            (current.runtime == Runtime.ECHO_DEV && (landed || session.activeModelId.value != current.id))
        if (!replaceable) return
        val specs = registry.allSpecs()
        val real = DefaultModelPolicy.resolveActive(
            specs.filter { it.runtime != Runtime.ECHO_DEV }, session.activeModelId.value,
        )
        when {
            real != null -> setActiveModel(real.id)
            current == null -> DefaultModelPolicy.resolveActive(specs, session.activeModelId.value)
                ?.let { activeModelId.value = it.id }
        }
    }

    // A new chat with no model offers one download per size, judged against this phone. The init
    // collector above makes the file the active model the moment it lands.
    val device = deviceSpecReader()
    private val catalog: List<CatalogModel> =
        ModelCatalogMapper.chatModels(catalogStore.catalog(), InvocationFeatures.CATALOG_POLICY_SAFE_ONLY)
    val modelSizes: List<SizedModel> = ModelSizing.choices(catalog, device)
    val preselectedSize: SizedModel? = ModelSizing.preselect(modelSizes, device)

    /** Everything in flight, by catalog id: progress, paused or failed. */
    val modelDownloads: StateFlow<Map<String, DownloadCenter.State>> = downloadCenter.active

    fun downloadModel(model: CatalogModel) {
        val url = model.downloadUrl ?: return
        downloadCenter.enqueue(model.id, url, model.fileName, downloader, model.sizeBytes)
    }

    fun pauseDownload(id: String) = downloadCenter.pause(id)
    fun resumeDownload(id: String) = downloadCenter.retry(id)
    fun cancelDownload(id: String) = downloadCenter.cancel(id)

    /** Start a fresh conversation: the next send becomes a new root in the tree. */
    fun newChat() {
        if (transient.value.genPhase != GenPhase.IDLE) return
        carryDraft = false
        headed = PickUpStore.NEW
        // Someone who asks for a new chat while one lies here unwritten keeps what they put in it, and starts at this phone all the same.
        val next = transient.value.forAnotherChat(PickUpStore.NEW).withoutServices()
        transient.value = next
        moveLeaf(null)
        transient.value = next.copy(documents = transient.value.documents).copy(
            context = null,
            tokenStats = null,
            error = null,
            promptSuggestion = null,
        ).answeredBy(session.councilDefault.value) // and so is who answers
    }

    /** Let this chat answer from [doc] too. It counts from the next message on. */
    fun addDocument(doc: DocRef) {
        val now = uiState.value.documents
        transient.value = transient.value.copy(documents = now.filterNot { it.id == doc.id } + doc)
    }

    /** Stop using a document from the next message on. Earlier messages keep the ones they had. */
    fun removeDocument(id: String) {
        transient.value = transient.value.copy(documents = uiState.value.documents.filterNot { it.id == id })
    }

    /** A new chat that already has [doc] to answer from. */
    fun askAbout(doc: DocRef) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        newChat()
        transient.value = transient.value.copy(documents = listOf(doc))
    }

    /** Emits whenever the available model set changes (cloud providers or downloads). */
    private val registryChanges = combine(
        providers.providers, locals.models, freeAllowance?.choices ?: MutableStateFlow(null), freeTierUsage.usage, chooser?.choices ?: MutableStateFlow(null),
    ) { _, _, _, _, _ -> Unit }.let { models -> combine(models, councilStore.participants, councilStore.cloudModels, object3dProviders.waiting) { _, _, _, _ -> Unit } }

    /** True while this chat leaves it to the phone, and there is still something to choose from. */
    private fun choosing(modelId: String? = activeModelId.value) = modelId == dev.fonebrew.data.Chooser.MODEL_ID && chooser?.ready() == true

    /** This chat leaves the choice to the phone, which has nothing on it to choose. A cloud model it once could have asked about never steps in. */
    private fun sayNobodyHere() {
        if (activeModelId.value == dev.fonebrew.data.Chooser.MODEL_ID) transient.value = transient.value.copy(error = "There is no model on this phone to answer. Pick one yourself, or get one.")
    }

    private val _cloudSuggestion = MutableStateFlow<CloudSuggestion?>(null)
    val cloudSuggestion: StateFlow<CloudSuggestion?> = _cloudSuggestion.asStateFlow()

    /** Words that weren't sent after all, for the box they came from. */
    private val _givenBack = MutableStateFlow<String?>(null)
    val givenBack: StateFlow<String?> = _givenBack.asStateFlow()
    fun tookBack() { _givenBack.value = null }

    fun acceptCloud() { _cloudSuggestion.value?.let { _cloudSuggestion.value = null; it.go() } }
    fun stayHere() { _cloudSuggestion.value?.let { _cloudSuggestion.value = null; it.stay?.invoke() } }
    fun dropSuggestion() { _cloudSuggestion.value?.let { _cloudSuggestion.value = null; giveBack(it.words) } }

    /**
     * Has a model on this phone choose who answers [words], then hands over that model. A cloud model is
     * asked about first unless the person said not to, and [spoken] words, which have nobody looking at the
     * screen to ask, then stay on this phone. [giveBack] returns to the box when nothing comes of it.
     */
    private fun letPhoneChoose(words: String, pictures: Boolean, spoken: Boolean, giveBack: String?, again: MessageNode? = null, then: (ModelSpec, dev.fonebrew.domain.choose.Verdict) -> Unit) {
        val c = chooser ?: return
        giveBack?.let(::waitWith)
        choosingService(true)
        viewModelScope.launch {
            transient.value = transient.value.copy(error = null, deciding = true, genPhase = GenPhase.GENERATING)
            stopRequested = false
            val seats = c.seats()
            suspend fun ask(stay: String?): dev.fonebrew.domain.choose.Verdict {
                // What would be sent: a shortened chat is short, thinking isn't sent again, and a second try is asked from its question.
                val whole = (again?.let { repository.path(it.id).dropLast(1) } ?: activeLeafId.value?.let { repository.path(it) }).orEmpty()
                val before = effectivePromptPath(whole)
                val q = dev.fonebrew.domain.choose.ToAnswer(
                    words, tokens = (before.sumOf { it.forModel().length.toLong() } + words.length) / 3,
                    secretAlong = seats.any { it.cloud } && holdsSecret(before, whole),
                    // With the question first, someone who sees the earlier photos is offered. Without it, they are no reason to leave this phone.
                    pictures = pictures || c.choices.value.askFirst && before.any(::hasPhoto), search = transient.value.webSearchOn, stayHere = stay,
                )
                // Someone who sees the earlier photos comes first. With nobody like that, they don't stand in the way.
                val v = c.choose(q)
                if (pictures || !q.pictures) return v
                val blind = q.copy(pictures = false)
                // Whoever is on this phone can still be asked. They are told that there was a photo.
                return if (v.seat == null) c.choose(blind) else v.copy(options = v.options + v.passed.map { it.first }.filter { !it.cloud && dev.fonebrew.domain.choose.WhoAnswers.whyNot(it, blind) == null })
            }
            val v = try {
                val cloud = seats.firstOrNull { it.cloud }?.let { registry.byId(it.modelId) }
                val stay = when {
                    cloud != null && limitReached(cloud) -> "this chat has used what you allowed it in the cloud"
                    spoken && c.choices.value.askFirst -> "you talk with it, and it has to ask before it uses the cloud"
                    else -> null
                }
                ask(stay)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                null
            } finally {
                transient.value = transient.value.copy(deciding = false, genPhase = GenPhase.IDLE)
            }
            if (stopRequested) { giveBack(giveBack); return@launch }
            val spec = v?.let(c::spec)
            when {
                v == null || spec == null -> {
                    transient.value = transient.value.copy(error = v?.why ?: "This phone couldn't choose a model. Pick one yourself.")
                    giveBack(giveBack)
                }
                !spec.isOnDevice && c.choices.value.askFirst -> {
                    val here = v.options.firstOrNull { !it.cloud }?.let { s -> registry.byId(s.modelId)?.let { it to v.copy(seat = s, by = null, why = "You kept this on the phone.") } }
                    choosingService(false) // nothing runs while the question is up
                    _cloudSuggestion.value = CloudSuggestion(
                        v.seat!!.name, v.line, here?.second?.seat?.name, go = { then(spec, v) }, stay = here?.let { (s, w) -> { then(s, w) } }, words = giveBack,
                    )
                }
                else -> then(spec, v)
            }
        }
    }

    /** The whole chat goes to whoever answers, with passages from its documents, so all of that is looked through and not only the last message. */
    private suspend fun holdsSecret(sent: List<MessageNode>, path: List<MessageNode>): Boolean = kotlinx.coroutines.withContext(aside) {
        sent.any { dev.fonebrew.domain.choose.WhoAnswers.holdsSecret(it.content) } ||
            (transient.value.documents ?: DocMetadata.current(path.map { it.metadata })).any { ref ->
                documents?.search(ref.id)?.document?.sections.orEmpty().any { dev.fonebrew.domain.choose.WhoAnswers.holdsSecret(it.text) }
            }
    }

    private fun onFree(modelId: String? = activeModelId.value) = modelId == dev.fonebrew.data.FreeAllowanceStore.MODEL_ID

    /** What this chat has taken from the cloud, and the most it may. */
    data class ChatSpend(
        val rootId: String? = null,
        val use: dev.fonebrew.domain.cost.ChatUse = dev.fonebrew.domain.cost.ChatUse(),
        val limit: dev.fonebrew.domain.cost.ChatLimit? = null,
    ) {
        val state: ChatLimits.State get() = ChatLimits.state(use, limit)
    }

    val chatSpend: StateFlow<ChatSpend> =
        if (chatLimits == null) MutableStateFlow(ChatSpend())
        else combine(activeLeafId, repository.observeTree(), ledgerStore.entries(), chatLimits.limits) { leaf, tree, entries, limits ->
            val root = leaf?.let { Conversations.rootOf(tree, it) }
            ChatSpend(root, ChatLimits.useOf(entries, root), limits.of(root))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatSpend())

    fun setChatLimit(limit: dev.fonebrew.domain.cost.ChatLimit, everyChat: Boolean) {
        chatLimits?.set(chatSpend.value.rootId, limit, everyChat)
    }

    /** Read afresh, not from [chatSpend]: nothing may slip out because a screen hadn't caught up. */
    private suspend fun limitReached(spec: ModelSpec): Boolean = !spec.isOnDevice && limitReached()

    /** For anything that goes to the cloud, a chat model or not. */
    private suspend fun limitReached(): Boolean {
        val limits = chatLimits?.limits?.value ?: return false
        val root = activeLeafId.value?.let { Conversations.rootOf(repository.tree(), it) }
        val limit = limits.of(root) ?: return false
        return ChatLimits.state(ChatLimits.useOf(ledgerStore.entries().first(), root), limit) == ChatLimits.State.REACHED
    }

    private fun sayLimitReached() {
        transient.value = transient.value.copy(
            genPhase = GenPhase.IDLE, error = "This chat has used what you allowed it, so nothing was sent. Raise its limit, or carry on with a model on this phone.",
        )
    }

    /** What the provider says one request used, counted against its free allowance. Null for anything on this phone. */
    private class CloudBill(val usage: dev.fonebrew.domain.cost.UsageReport, val costMinor: Long, val exact: Long, val estimated: Boolean) {
        /** Shown under the answer, so only what the provider said and never an estimate. */
        val metadata: Map<String, String> get() = if (estimated) emptyMap() else
            mapOf("costMinor" to "$costMinor", "tokensIn" to "${usage.inputTokens}", "tokensOut" to "${usage.outputTokens}", dev.fonebrew.ui.state.TurnCostMetadata.EXACT_KEY to "$exact")
    }

    /**
     * Many providers say what a request used only once it is over, so one that was stopped or broke off
     * would count as free. What was [asked] and [said] is then counted here instead, and marked as a guess.
     */
    private suspend fun billOf(spec: ModelSpec, engine: InferenceEngine, asked: String, said: String, free: Boolean = onFree()): CloudBill? {
        if (spec.isOnDevice) return null
        val told = (engine as? dev.fonebrew.inference.cloud.CloudEngine)?.lastUsage?.takeIf { it.totalTokens > 0 }
        val guessed = said.takeIf { it.isNotEmpty() }?.let {
            runCatching { dev.fonebrew.domain.cost.UsageReport(engine.countTokens(asked).toLong(), engine.countTokens(it).toLong()) }.getOrNull()
        }
        // Some say a number at the start and the real one at the end, so one that was stopped has far too little.
        val early = told != null && guessed != null && told.outputTokens < guessed.outputTokens / 2
        val usage = when {
            told == null -> guessed ?: return null
            early -> told.copy(outputTokens = guessed!!.outputTokens)
            else -> told
        }
        spec.providerId?.let { freeTierUsage.record(it, usage.inputTokens.toLong(), usage.outputTokens.toLong()) }
        // On a free allowance no money changes hands, whatever the price list says the model costs.
        val price = if (free) dev.fonebrew.domain.cost.UsagePricing.FREE else pricingStore.book.value.priceFor(engine.tokenizerId)
        val till = pricingStore.till(activeLeafId.value?.let { rootIdFor(it) } ?: "chat")
        return CloudBill(usage, till.take(usage, price), price.millionthsFor(usage), estimated = told == null || early)
    }

    /** One line in the usage record for something other than the plain turn, such as one voice of several. Never fails the turn. */
    private suspend fun recordBill(spec: ModelSpec, bill: CloudBill?, root: String?, nodeId: String, startedAt: Long, member: String? = null, broke: Boolean = false) {
        if (bill == null || root == null) return
        runCatching {
            val entry = dev.fonebrew.domain.ledger.LedgerCapture.singleTurn(
                timestampMillis = System.currentTimeMillis(), chatId = root, nodeId = nodeId,
                projectId = session.conversationProjects.value[root], model = spec.id, provider = spec.providerId ?: "cloud",
                tier = dev.fonebrew.domain.ledger.Tier.CLOUD, inputTokens = bill.usage.inputTokens.toLong(), outputTokens = bill.usage.outputTokens.toLong(),
                estCostMinor = bill.costMinor, latencyMs = System.currentTimeMillis() - startedAt,
                status = if (broke) dev.fonebrew.domain.ledger.Status.ERROR else if (stopRequested) dev.fonebrew.domain.ledger.Status.STOPPED else dev.fonebrew.domain.ledger.Status.COMPLETE,
                estimated = bill.estimated,
            )
            ledgerStore.append(if (member == null) entry else entry.copy(
                interactionModel = if (transient.value.modelDiversity) dev.fonebrew.domain.ledger.InteractionModel.COUNCIL_MODELS else dev.fonebrew.domain.ledger.InteractionModel.COUNCIL_PERSONAS,
                councilMemberId = member))
        }
    }

    /** A downloaded file's catalog name ("Gemma 3 4B Instruct") instead of its file name. */
    private val catalogNames: Map<String, String> by lazy {
        ModelCatalogMapper.chatModels(catalogStore.catalog(), false).associate { "local:${it.fileName}" to it.name }
    }

    private fun cloudOffer(): CloudVoice? = registry.allSpecs().filter { !it.isOnDevice && engines.isRunnable(it) }
        .let { all -> all.firstOrNull { it.id == session.activeModelId.value } ?: all.firstOrNull() }?.let { CloudVoice(it.id, SeveralModels.name(it)) }

    private fun readableName(spec: ModelSpec): String = catalogNames[spec.id] ?: spec.displayName

    /** The name a download should be shown under. */
    fun downloadName(state: DownloadCenter.State): String =
        catalogNames["local:${state.request.fileName}"] ?: state.request.fileName

    private fun ModelSpec.toOption() = ModelOption(
        id = id,
        displayName = readableName(this),
        contextWindow = contextWindow,
        standIn = runtime == Runtime.ECHO_DEV,
        runnable = engines.isRunnable(this),
        watched = watched,
        sizeBytes = locals.models.value.firstOrNull { "local:${it.name}" == id }?.sizeBytes,
    )

    /** UI prefs (persisted): instruments disclosure and entropy colouring. */
    val instrumentsExpanded: StateFlow<Boolean> get() = session.instrumentsExpanded
    fun setInstrumentsExpanded(expanded: Boolean) = session.setInstrumentsExpanded(expanded)
    val entropyColoring: StateFlow<Boolean> get() = session.entropyColoring
    fun setEntropyColoring(enabled: Boolean) = session.setEntropyColoring(enabled)

    /** The image models on this phone, then the providers there is a key for. */
    private fun makersNow() = PictureMakers.all(
        sdModels.models.value.map { it.name }, imageProviders.providers.value.filter { imageProviders.hasApiKey(it.id) },
    )
    val pictureMakers: StateFlow<List<PictureMaker>> =
        combine(sdModels.models, imageProviders.providers) { _, _ -> makersNow() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** An image or a 3D object is being made: the line that says who makes it has to stay true until it is done. */
    private val making: Boolean get() = transient.value.let { it.genPhase != GenPhase.IDLE && (it.imageMode || it.object3dMode) }

    /** The next message makes an image. False when who makes it has to be asked first. */
    fun startImage(): Boolean {
        if (PictureMakers.mustChoose(makersNow())) return false
        setComposerMode(ComposerMode.IMAGE)
        return true
    }

    /** The next message makes an image, and [maker] makes it: the one way a provider ever comes to do it. */
    fun makeImagesWith(maker: PictureMaker) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        setComposerMode(ComposerMode.IMAGE)
        transient.value = transient.value.copy(pictureMaker = maker)
    }

    /** Out of making pictures or objects, back to whoever answered before. */
    fun leaveMaking() {
        if (making) return
        transient.value = transient.value.let { t -> t.copy(pictureMaker = null, imageMode = false, object3dMode = false).answeredBy(t.whoAnswers()) }
    }

    fun setComposerMode(mode: ComposerMode) {
        if (making || mode == ComposerMode.IMAGE && transient.value.genPhase != GenPhase.IDLE) return
        val who = if (mode == ComposerMode.IMAGE) transient.value.whoAnswers() else mode.name
        transient.value = transient.value.copy(
            pictureMaker = if (mode == ComposerMode.IMAGE) PictureMakers.unpicked(makersNow()) else null,
            imageMode = mode == ComposerMode.IMAGE,
            // OBJECT3D is entered via enterObject3dMode(scope) instead (it needs a scope from
            // the composer's mini-chooser) — routing it through here just exits it, same as
            // every other mode switch does to imageMode.
            object3dMode = false,
        ).answeredBy(who)
    }

    /** docs/design/objects-3d.md §1: enter 3D-object composer mode against the mini-chooser's
     *  [scope] pick. Exit the same way image mode does — [setComposerMode] to any other mode. */
    fun enterObject3dMode(scope: Object3dGenScope, service: String? = null) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        val who = transient.value.whoAnswers()
        transient.value = transient.value.copy(
            imageMode = false,
            object3dMode = true,
            object3dScope = scope,
            object3dService = service ?: transient.value.object3dService,
        ).answeredBy(who)
    }

    private fun object3dMaker(t: Transient) = object3dProviders.providers.value.filter { object3dProviders.hasApiKey(it.id) }.let { l -> l.firstOrNull { it.id == t.object3dService } ?: l.firstOrNull() }

    // ── Interaction-model immutability (IA §B4) ──────────────────────────────
    // Once a conversation has started, its interaction model (Single / Council·personas /
    // Council·models) is locked. Changing it doesn't mutate in place — it branches, with a
    // summary of the conversation so far folded into the new branch. Image is a transient
    // generation mode, not an interaction model, so it never triggers this.
    private val _pendingInteractionChange = MutableStateFlow<ComposerMode?>(null)
    val pendingInteractionChange: StateFlow<ComposerMode?> = _pendingInteractionChange.asStateFlow()

    private fun currentInteractionMode(): ComposerMode {
        val t = transient.value
        return when {
            t.councilMode && t.modelDiversity -> ComposerMode.MODELS
            t.councilMode -> ComposerMode.PERSONAS
            else -> ComposerMode.SINGLE
        }
    }

    /** Called by the composer's interaction chips. Branches-with-summary if the conversation
     *  has already started and the interaction model genuinely changes; else switches directly. */
    fun requestComposerMode(mode: ComposerMode) {
        val started = activeLeafId.value != null
        if (mode == ComposerMode.IMAGE || !started || mode == currentInteractionMode()) {
            setComposerMode(mode)
            return
        }
        _pendingInteractionChange.value = mode
    }

    fun cancelInteractionChange() { _pendingInteractionChange.value = null }

    private fun interactionModeLabel(mode: ComposerMode): String = when (mode) {
        ComposerMode.MODELS -> "Council · models"
        ComposerMode.PERSONAS -> "Council · personas"
        else -> "Single"
    }

    /** The [dev.fonebrew.domain.provenance.ProvenanceState] a text call on [spec] would carry — the
     *  same watched-object honesty every other provenance-tagged surface in this app uses. Null
     *  [spec] (no model call happened at all, e.g. a bare-excerpt fallback) is [ProvenanceState.LOCAL]:
     *  trivially true, since nothing left the device when nothing ran. */
    private fun provenanceFor(spec: ModelSpec?): dev.fonebrew.domain.provenance.ProvenanceState =
        if (spec?.runtime == Runtime.CLOUD) dev.fonebrew.domain.provenance.ProvenanceState.CLOUD else dev.fonebrew.domain.provenance.ProvenanceState.LOCAL

    /** [MessageNode] path -> [dev.fonebrew.domain.bridge.PriorTurn]s, the shared adapter every bridge
     *  builder ([confirmInteractionChange], [spawnFrom]) feeds into [dev.fonebrew.domain.bridge.SummaryBridges.selectCarryForward]. */
    private fun priorTurnsOf(path: List<MessageNode>): List<dev.fonebrew.domain.bridge.PriorTurn> =
        path.filter { it.role != Role.SYSTEM && it.content.isNotBlank() }
            .map { dev.fonebrew.domain.bridge.PriorTurn(role = it.role.wire, text = it.content, tokenEstimate = it.content.length / 4) }

    /**
     * Confirmed: summarize the active path, append it as a new branch, then switch the model.
     * The branch's node carries both its long-standing plain-text content (fed to future model
     * calls) and, since THREAD_TOPOLOGY_PLAN.md WP2 (`bridge`/`bridge.payload` metadata — see
     * [dev.fonebrew.domain.bridge.BridgeCodec]), a [dev.fonebrew.domain.bridge.SummaryBridge] structural
     * payload ChatScreen mounts via [dev.fonebrew.ui.components.SummaryNodeCard] instead of a plain
     * bubble — this is the exact mid-conversation-switch case that component's own KDoc names.
     */
    fun confirmInteractionChange() {
        val mode = _pendingInteractionChange.value ?: return
        _pendingInteractionChange.value = null
        if (transient.value.genPhase != GenPhase.IDLE) return
        viewModelScope.launch {
            try {
                val leaf = activeLeafId.value
                val summary = summarizeInView(leaf) ?: return@launch
                val parent = leaf?.let { repository.node(it) }
                val label = interactionModeLabel(mode)
                val spec = activeModelId.value?.let { registry.byId(it) }
                val ancestors = leaf?.let { repository.tree().pathToRoot(it) }.orEmpty()
                val switchEvent = dev.fonebrew.domain.bridge.SwitchEvent(
                    kind = dev.fonebrew.domain.bridge.SwitchKind.INTERACTION_MODEL,
                    from = interactionModeLabel(currentInteractionMode()),
                    to = label,
                )
                val bridge = dev.fonebrew.domain.bridge.SummaryBridges.build(
                    event = switchEvent,
                    priorTurns = priorTurnsOf(ancestors),
                    authorModel = spec?.id,
                    authorProvenance = provenanceFor(spec),
                )
                val node = Nodes.child(
                    parent = parent,
                    role = Role.SYSTEM,
                    content = "Interaction model → $label. Summary of the conversation so far:\n\n$summary",
                    now = System.currentTimeMillis(),
                    metadata = mapOf(
                        Voices.SWITCH to mode.name,
                        "summary" to "true",
                        dev.fonebrew.domain.bridge.BridgeCodec.BRIDGE_KEY to "interaction_switch",
                        dev.fonebrew.domain.bridge.BridgeCodec.BRIDGE_PAYLOAD_KEY to dev.fonebrew.domain.bridge.BridgeCodec.encode(bridge),
                        // Fixed (WP2 known defect): this bridge lives in the SAME tree/root as
                        // before the switch (a branch, not a fork/spawn new root), so it never had
                        // a cross-root lineage.srcRoot to stamp — the "View full prior context"
                        // button in SummaryNodeCard resolved that key, found it always null, and
                        // silently no-op'd. lineage.srcNode instead names the immediate pre-switch
                        // node, which IS on this same path — ChatScreen falls back to scrolling to
                        // it when lineage.srcRoot is absent. Empty string (never a null map value)
                        // when there's somehow no parent, so the ChatScreen-side lookup fails an
                        // honest indexOfFirst rather than crashing on a null metadata value.
                        dev.fonebrew.domain.tree.TreeFork.LINEAGE_SRC_NODE_KEY to (parent?.id ?: ""),
                    ),
                )
                repository.insert(node)
                moveLeaf(node.id)
                setComposerMode(mode)
                recomputeStatusAsync()
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, "Who answers couldn't be changed. Try again."))
            }
        }
    }

    /**
     * A concise brief of the path ending at [leafId] — model-made if a model is runnable, else an
     * excerpt. Defaults to the active leaf (its original caller, [confirmInteractionChange]);
     * generalized to take an explicit anchor so [spawnFrom] (THREAD_TOPOLOGY_PLAN.md WP2) can reuse
     * the exact same prose pattern for an arbitrary spawn point rather than duplicating it.
     */
    /** Null when it was stopped: then nothing starts from it. */
    private suspend fun summarizeInView(leafId: String?): String? {
        transient.value = transient.value.copy(error = null, summarizing = true, genPhase = GenPhase.GENERATING)
        stopRequested = false
        var done: String? = null
        startGenerationService()
        try { collectCancellable { done = summarizeActivePath(leafId) }; return done?.takeIf { !stopRequested } } finally { stopGenerationService(); transient.value = transient.value.copy(summarizing = false, genPhase = GenPhase.IDLE) }
    }

    private suspend fun summarizeActivePath(leafId: String? = activeLeafId.value): String {
        val leaf = leafId ?: return "(no conversation yet)"
        val path = withVoices(repository.tree().pathToRoot(leaf))
        val transcript = path.filter { it.role != Role.SYSTEM && it.content.isNotBlank() }
            .joinToString("\n") {
                val who = if (it.role == Role.USER) "User" else "Assistant"
                "$who: ${it.forModel().take(800)}"
            }
        if (transcript.isBlank()) return "(no conversation yet)"
        val spec = activeModelId.value?.let { registry.byId(it) }
        val engine = spec?.let { engines.engineFor(it) }
        var none = "There was no model to sum this up"
        if (engine != null && spec != null && !limitReached(spec)) {
            val now = System.currentTimeMillis()
            val sb = StringBuilder()
            val asked = SummaryRoom.fit(transcript, spec.contextWindow)
            var broke = false
            try {
                engine.loadModel(spec.modelPath ?: "(dev)", spec.contextWindow)
                val msgs = listOf(
                    MessageNode("sum-sys", null, Role.SYSTEM, SUMMARY_SYSTEM, createdAt = now),
                    MessageNode("sum-usr", "sum-sys", Role.USER, asked, createdAt = now + 1),
                )
                engine.generate(msgs, SamplingParams()).collect { sb.append(it.text) }
                Thinking.answer(sb.toString()).trim().takeIf { it.isNotEmpty() }?.let { return it }
            } catch (stopped: CancellationException) {
                throw stopped // Then nothing starts from it, so it isn't filled in either.
            } catch (_: Throwable) {
                broke = true // The switch or the new chat still happens, with the beginning of this one in its place.
            } finally {
                // However it ended, a cloud model is paid for what it had said.
                if (sb.isNotEmpty()) withContext(kotlinx.coroutines.NonCancellable) {
                    recordBill(spec, billOf(spec, engine, asked, sb.toString()), rootIdFor(leaf), java.util.UUID.randomUUID().toString(), now, broke = broke)
                }
            }
            none = "The model couldn't sum this up"
        }
        return "$none, so here is how the chat began:\n\n" + transcript.take(1200)
    }

    fun clearError() {
        transient.value = transient.value.copy(error = null)
    }

    val uiState: StateFlow<ChatUiState> =
        combine(
            repository.observeTree(),
            activeLeafId,
            activeModelId,
            transient,
            registryChanges, // rebuild options when providers or downloads change
        ) { tree, leaf, modelId, t, _ ->
            val spec = modelId?.let { registry.byId(it) }
            val steps = if (leaf == null) emptyList() else PathView.annotate(tree, leaf)
            // Council panel: live stream if fanning out, else the persisted set of
            // agent siblings under a user leaf (the lateral axis, §4b).
            val councilCards = t.councilStreaming ?: run {
                val leafNode = leaf?.let { tree.node(it) }
                if (leafNode != null && leafNode.role == Role.USER) {
                    tree.childrenOf(leafNode.id)
                        .filter { it.metadata.containsKey("agent") }
                        .map {
                            CouncilCard(
                                it.metadata["agent"] ?: "voice", it.content, true, it.id,
                                DocMetadata.decodePlaces(it.metadata[DocMetadata.PLACES_KEY]), DocMetadata.decodeRefs(it.metadata[DocMetadata.MISSING_KEY]),
                                cut = CutShort.line(it.metadata),
                            )
                        }
                } else {
                    emptyList()
                }
            }
            ChatUiState(
                steps = steps,
                streamingTokens = t.stream.tokens,
                isGenerating = t.stream.isGenerating,
                models = registry.allSpecs().map { it.toOption() },
                activeModelId = spec?.id ?: "",
                activeModelLabel = spec?.let { readableName(it) } ?: "No model",
                context = t.context, newestTooLong = t.newestTooLong,
                tokenStats = t.tokenStats,
                lastTurnTokens = t.lastTurnTokens,
                instrumentsAssembly = t.instrumentsAssembly,
                delegationCounts = t.delegationCounts,
                prefillPending = t.prefillPending,
                engineAvailable = choosing(modelId) || spec != null && engines.isRunnable(spec),
                noModelActive = spec == null && !choosing(modelId),
                standInActive = spec?.runtime == Runtime.ECHO_DEV,
                cloudOffer = if (choosing(modelId) || spec != null && spec.runtime != Runtime.ECHO_DEV) null else cloudOffer(),
                standInChosen = spec?.runtime == Runtime.ECHO_DEV && session.activeModelId.value == spec.id,
                unavailableReason = spec?.let { if (it.providerId == null && onFree(modelId)) dev.fonebrew.domain.cost.FreeAllowance.NOBODY else engines.unavailableReason(it) },
                error = t.error,
                answered = steps.lastOrNull()?.node?.let { last -> last.role == Role.USER && tree.childrenOf(last.id).any { it.role == Role.ASSISTANT } } == true,
                object3dMaker = object3dMaker(t)?.displayName,
                beingMade = leaf != null && leaf in object3dProviders.waiting.value,
                canRegenerate = steps.lastOrNull()?.node?.role == Role.USER && leaf !in object3dProviders.waiting.value &&
                    councilCards.isEmpty() && t.genPhase == GenPhase.IDLE,
                genPhase = t.genPhase,
                promptSuggestion = t.promptSuggestion,
                rewriting = t.rewriting,
                councilEnabled = t.councilMode,
                councilCards = councilCards,
                cloudVoices = if (!t.councilMode) emptyList() else seats(t.modelDiversity, spec).filter { !it.spec.isOnDevice && engines.isRunnable(it.spec) }
                    .map { CloudVoice(it.spec.id, SeveralModels.name(it.spec)) }.distinctBy { it.name },
                modelDiversity = t.modelDiversity,
                imageMode = t.imageMode,
                pictureMaker = t.pictureMaker,
                object3dMode = t.object3dMode,
                object3dScope = t.object3dScope,
                activeSupportsVision = if (choosing(modelId)) chooser?.seats().orEmpty().any { it.seesPictures } else spec?.supportsVision ?: false,
                webSearchOn = t.webSearchOn,
                activeSupportsSearch = if (choosing(modelId)) chooser?.seats().orEmpty().any { it.searches } else spec?.supportsSearch ?: false,
                documents = t.documents ?: DocMetadata.current(steps.map { it.node.metadata }),
                activeIsCloud = spec != null && !spec.isOnDevice,
                free = freeAllowance?.pick(),
                onFree = onFree(modelId),
                choosing = choosing(modelId),
                canChoose = chooser?.ready() == true,
                deciding = t.deciding,
                summarizing = t.summarizing,
                answeringInCloud = t.genPhase != GenPhase.IDLE && !t.deciding && if (t.imageMode) t.pictureMaker?.cloud == true else if (t.object3dMode) t.object3dScope == Object3dGenScope.CLOUD else (t.answering?.let { registry.byId(it) } ?: spec)?.isOnDevice == false,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ChatUiState(
                models = registry.allSpecs().map { it.toOption() },
                activeModelId = activeModelId.value ?: "",
                activeModelLabel = activeModelId.value
                    ?.let { registry.byId(it) }?.let { readableName(it) } ?: "No model",
                noModelActive = activeModelId.value == null,
                standInActive = activeModelId.value?.let { registry.byId(it)?.runtime } == Runtime.ECHO_DEV,
                standInChosen = activeModelId.value != null && session.activeModelId.value == activeModelId.value,
                activeSupportsVision = activeModelId.value?.let { registry.byId(it)?.supportsVision } ?: false,
                activeSupportsSearch = activeModelId.value?.let { registry.byId(it)?.supportsSearch } ?: false,
            ),
        )

    /** Pending photo attachments (W1): picked/captured but not yet sent, shown as a thumbnail
     *  strip above the composer. Lives here rather than a bare `remember{}` in ChatScreen — the
     *  same class of bug as the composer-draft-text one this codebase already has (W3), which
     *  this is deliberately not repeating. Cleared on successful send. */
    private val _pendingAttachments = MutableStateFlow(
        pickUp?.photos.orEmpty().filter { File(it.path).exists() }.map { PendingAttachment(it.id, it.path, it.mime) },
    )
    val pendingAttachments: StateFlow<List<PendingAttachment>> = _pendingAttachments.asStateFlow()

    /** Set by [newCameraCaptureUri] just before the camera intent launches; consumed by
     *  [onCameraCaptureResult] when it returns. Single in-flight capture at a time, which
     *  matches the composer's own one-sheet-at-a-time flow. */
    private var pendingCameraPath: String? = pickUp?.camera
        set(p) { field = p; pickUp?.camera = p }

    /** A fresh `content://` Uri under the attachments dir (this app's own [AttachmentStore]
     *  authority, shared with [dev.fonebrew.data.ApkInstaller]'s FileProvider precedent) for
     *  `ActivityResultContracts.TakePicture` to write a full-resolution photo into. */
    fun newCameraCaptureUri(): Uri {
        val path = attachmentStore.newPath("jpg")
        pendingCameraPath = path
        return FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", File(path))
    }

    /** Called with the camera activity's result. On success, downscales the full-res capture
     *  into a pending attachment and drops the temp full-res file either way. */
    fun onCameraCaptureResult(success: Boolean) {
        val path = pendingCameraPath
        pendingCameraPath = null
        if (path == null) return
        if (!success) {
            attachmentStore.delete(path)
            return
        }
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { File(path).readBytes() }.getOrNull() }
            attachmentStore.delete(path) // the downscaled copy is the one we keep
            val before = _pendingAttachments.value.size
            bytes?.let { addPendingAttachmentFromBytes(it) }
            if (_pendingAttachments.value.size == before) transient.value = transient.value.copy(error = "That photo couldn't be read. Take it again.")
        }
    }

    /** A gallery pick (`ActivityResultContracts.PickVisualMedia`) — read via contentResolver
     *  since it's a SAF/MediaStore Uri, not one of ours. */
    fun addPendingAttachmentFromUri(uri: Uri) {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            val before = _pendingAttachments.value.size
            bytes?.let { addPendingAttachmentFromBytes(it) }
            if (_pendingAttachments.value.size == before) transient.value = transient.value.copy(error = "That picture couldn't be opened.")
        }
    }

    /** A picture handed over by another app: only what that app itself offers, never a file or a place of ours. */
    fun addSharedPicture(address: String) {
        val uri = Uri.parse(address)
        if (uri.scheme != "content" || uri.authority.orEmpty().startsWith(appContext.packageName)) {
            transient.value = transient.value.copy(error = "That picture couldn't be opened."); return
        }
        addPendingAttachmentFromUri(uri)
    }

    internal suspend fun addPendingAttachmentFromBytes(bytes: ByteArray) {
        val path = withContext(Dispatchers.IO) { if (photoStore != null) photoStore.invoke(bytes) else downscaleAndStore(bytes) } ?: return
        _pendingAttachments.value = _pendingAttachments.value +
            PendingAttachment(id = java.util.UUID.randomUUID().toString(), path = path, mime = "image/jpeg")
    }

    /** Longest edge to [ATTACHMENT_MAX_EDGE], JPEG re-encode q85 (plan §Composer) — bounds
     *  token cost across providers regardless of source resolution. Decode+scale is real CPU
     *  work on a full-res photo, so this always runs off the main thread (caller is on IO). */
    private fun downscaleAndStore(bytes: ByteArray): String? = runCatching {
        // A photo of a modern camera takes hundreds of megabytes at full size, for a picture that is made smaller right after.
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        var skip = 1
        while (maxOf(size.outWidth, size.outHeight) / (skip * 2) >= ATTACHMENT_MAX_EDGE) skip *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = skip }) ?: return null
        val original = dev.fonebrew.data.docs.Upright.of(decoded, dev.fonebrew.data.docs.Upright.turn(bytes.inputStream()))
        val longestEdge = maxOf(original.width, original.height)
        val scaled = if (longestEdge > ATTACHMENT_MAX_EDGE) {
            val scale = ATTACHMENT_MAX_EDGE.toFloat() / longestEdge
            val w = (original.width * scale).toInt().coerceAtLeast(1)
            val h = (original.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(original, w, h, true)
        } else {
            original
        }
        try {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            attachmentStore.save(out.toByteArray(), "jpg")
        } finally {
            // Always recycle both the decoded source and (when downscaling happened) the
            // scaled copy — previously only `original` was recycled, and only when
            // `scaled !== original`, which leaked the held bitmap on every attach when no
            // downscale was needed (already-small source: gallery thumbnail, screenshot,
            // re-picking an already-downscaled attachment) and leaked `scaled` itself
            // whenever downscaling did happen.
            if (scaled !== original) scaled.recycle()
            original.recycle()
        }
    }.getOrNull()

    /** Remove one not-yet-sent attachment (✕ on the strip) and delete its downscaled file —
     *  nothing else can reference it yet, so there's no orphan-cleanup tradeoff here. */
    fun removePendingAttachment(id: String) {
        val target = _pendingAttachments.value.firstOrNull { it.id == id } ?: return
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
        if (_pendingAttachments.value.isEmpty()) _pendingVideo.value = null
        attachmentStore.delete(target.path)
    }

    private fun clearPendingAttachments() {
        _pendingAttachments.value = emptyList()
        _pendingVideo.value = null
    }

    /** A video being attached: what goes with its pictures, or that it is still being read. */
    data class PendingVideo(val note: String?, val line: String)
    private val _pendingVideo = MutableStateFlow<PendingVideo?>(null)
    val pendingVideo: StateFlow<PendingVideo?> = _pendingVideo.asStateFlow()

    /** Takes the pictures out of a video on this phone, and what is said in it where the phone can write that out. */
    fun attachVideo(uri: Uri) {
        if (_pendingVideo.value != null) return
        _pendingVideo.value = PendingVideo(null, "Taking pictures out of the video")
        viewModelScope.launch {
            try {
                val read = dev.fonebrew.data.video.VideoReader(appContext).read(uri)
                read.pictures.forEach { addPendingAttachmentFromBytes(it) }
                val ears = dev.fonebrew.service.SpeechInFile(appContext)
                val cant = if (read.hasSound) ears.whyNot() else null
                var said: String? = null
                if (read.hasSound && cant == null) {
                    _pendingVideo.value = PendingVideo(null, "Writing out what is said")
                    said = ears.words(uri)
                }
                if (_pendingAttachments.value.isEmpty()) { _pendingVideo.value = null; return@launch }
                _pendingVideo.value = PendingVideo(
                    dev.fonebrew.domain.video.VideoFrames.note(read.durationMs, read.times, said),
                    "Video, ${dev.fonebrew.domain.video.VideoFrames.clock(read.durationMs)}. The model sees these pictures" +
                        (if (said != null) " and what is said." else ". ${cant ?: if (read.hasSound) "No words were made out." else "It has no sound."}"),
                )
            } catch (e: java.io.IOException) {
                _pendingVideo.value = null
                transient.value = transient.value.copy(error = Trouble.of(e, "The video couldn't be read."))
            }
        }
    }

    /** What is being made and what is here, by job. */
    val videoJobs: StateFlow<Map<String, dev.fonebrew.domain.video.VideoJob>> = videos?.jobs ?: MutableStateFlow(emptyMap())
    fun videoFile(job: String): File? = videos?.file(job)
    fun stopVideo(job: String) { videos?.stop(job) }
    fun lookAgainForVideo(job: String) { videos?.lookAgain(job) }

    /**
     * Starts one video after the person has seen what it costs and said yes. What was asked and the video's
     * place in the chat are two ordinary messages, so the chat can go on while it is being made.
     */
    fun makeVideo(provider: dev.fonebrew.data.video.VideoProviderConfig, ask: dev.fonebrew.domain.video.VideoAsk) {
        val makes = videos ?: return
        if (transient.value.genPhase != GenPhase.IDLE) { _givenBack.value = ask.prompt; return }
        val picture = _pendingAttachments.value.firstOrNull()?.takeIf { ask.picture != null }
        viewModelScope.launch {
            if (limitReached()) { sayLimitReached(); _givenBack.value = ask.prompt; return@launch }
            var started = false
            try {
                val parent = activeLeafId.value?.let { repository.node(it) }
                val asked = Nodes.child(
                    parent, Role.USER, ask.prompt, System.currentTimeMillis(),
                    metadata = picture?.let { mapOf(Conversations.ATTACHMENTS_KEY to Attachments.encode(listOf(Attachments.Attachment(it.path, it.mime)))) }.orEmpty() + (Conversations.ASKS_KEY to Conversations.ASKS_VIDEO),
                )
                // First, so that one that isn't started leaves nothing behind in the chat.
                val job = makes.start(provider, ask)
                started = true
                repository.insert(asked)
                embeddingLogger.onMessageInserted(asked)
                val made = Nodes.child(
                    asked, Role.ASSISTANT, "A ${ask.seconds} second video from ${provider.name}.", System.currentTimeMillis(), modelId = "cloud:video:${provider.kind.name.lowercase()}",
                    metadata = dev.fonebrew.data.video.VideoJobs.metadata(job, provider.kind, ask.seconds),
                )
                repository.insert(made)
                moveLeaf(made.id)
                // Only the one it starts from has gone with it.
                if (picture != null) _pendingAttachments.value = _pendingAttachments.value - picture
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, if (started) "The video is being made, but its place in this chat couldn't be kept." else "The video wasn't started. Try again."))
                if (!started) _givenBack.value = ask.prompt
            }
        }
    }

    /** The names someone gave their chats, by root. */
    val chatNames: StateFlow<Map<String, String>> = session.conversationTitles

    /** Every conversation (one per root), newest activity first, for the map. */
    val conversations: StateFlow<List<Conversations.Summary>> =
        combine(repository.observeTree(), session.conversationTitles) { tree, names ->
            Conversations.summarize(tree).map { c -> names[c.rootId]?.let { c.copy(title = it) } ?: c }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * The active conversation as an indented outline (§8.5). Scoped to the active
     * root: the cross-conversation view is the [conversations] list above it.
     */
    val treeOutline: StateFlow<List<TreeOutline.Row>> =
        combine(repository.observeTree(), activeLeafId) { tree, leaf ->
            val rows = TreeOutline.build(tree, leaf)
            val activeRoot = leaf?.let { Conversations.rootOf(tree, it) }
                ?: return@combine rows.takeIf { tree.roots().size <= 1 }.orEmpty()
            // Rows are grouped by root in walk order; keep the active root's slice.
            val start = rows.indexOfFirst { it.depth == 0 && it.node.id == activeRoot }
            if (start < 0) return@combine emptyList()
            val next = rows.drop(start + 1).indexOfFirst { it.depth == 0 }
            val end = if (next < 0) rows.size else start + 1 + next
            rows.subList(start, end)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList(),
        )

    /** Open a conversation from the map: land on the tip of its newest branch. */
    fun openConversation(rootId: String, at: String = rootId, words: String = ""): Boolean {
        if (transient.value.genPhase != GenPhase.IDLE) {
            transient.value = transient.value.copy(error = "An answer is being written here. Wait for it or stop it, and open the other chat then.")
            return false
        }
        // Honest "most used" signal for the Conversations room: count the open here, where the
        // user actually opens a chat (on-device only; nothing leaves the device).
        session.recordConversationOpen(rootId)
        carryDraft = false
        headed = rootId
        transient.value = transient.value.forAnotherChat(rootId)
        viewModelScope.launch {
            val tree = repository.tree()
            val leaf = tree.descendToLeaf(at) ?: return@launch
            // The newest branch may not be the one that holds the words this was found by.
            val end = if (words.isBlank()) Voices.leafFor(tree, leaf) else tree.leafSaying(rootId, leaf) { dev.fonebrew.ui.search.InChatFindPresenter.find(listOf("" to it.content), words, dev.fonebrew.ui.search.InChatFindPresenter.FindOptions(anyWord = true)).hits.isNotEmpty() }
            transient.value = transient.value.answeredBy(Voices.answering(tree, end))
            moveLeaf(end)
            recomputeStatusAsync()
        }
        return true
    }

    /** Opens the chat that [nodeId] is in, at it: a picture, say. */
    fun openWhere(nodeId: String) {
        viewModelScope.launch { rootIdFor(nodeId)?.let { openConversation(it, at = nodeId) } }
    }

    /** A question put differently: its words go back to the box, and the answer to them starts a branch beside the old one. */
    fun askDifferently(nodeId: String) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        viewModelScope.launch {
            val node = repository.node(nodeId) ?: return@launch
            // Copies, because taking a photo off the box deletes it.
            val photos = Attachments.decode(node.metadata[Conversations.ATTACHMENTS_KEY]).mapNotNull { a ->
                withContext(Dispatchers.IO) { runCatching { attachmentStore.save(File(a.path).readBytes(), File(a.path).extension.ifEmpty { "jpg" }) }.getOrNull() }
                    ?.let { PendingAttachment(java.util.UUID.randomUUID().toString(), it, a.mime) }
            }
            moveLeaf(node.parentId)
            // The documents it was asked about came with it, so they are back beside the box too.
            node.metadata[DocMetadata.DOCS_KEY]?.let { transient.value = transient.value.copy(documents = DocMetadata.decodeRefs(it)) }
            _givenBack.value = node.content
            if (photos.isNotEmpty()) _pendingAttachments.value = _pendingAttachments.value + photos
            recomputeStatusAsync()
        }
    }

    /**
     * One thing said out loud. It goes to the one model that answers, marked as spoken so the reply
     * comes back short enough to listen to. False when nothing could be sent.
     */
    fun sendSpoken(text: String): Boolean {
        val s = uiState.value
        if (text.isBlank() || transient.value.genPhase != GenPhase.IDLE || !s.engineAvailable || s.sendWaitsForModel) return false
        spokenNext = true
        send(text)
        return true
    }
    private var spokenNext = false

    fun send(text: String) = send(text, null, null)

    private fun send(text: String, chosen: ModelSpec?, verdict: dev.fonebrew.domain.choose.Verdict?) {
        val spoken = spokenNext
        spokenNext = false
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (transient.value.genPhase != GenPhase.IDLE) { if (chosen != null) giveBack(text) else _givenBack.value = text; return }
        if (activeLeafId.value == null) carryDraft = true
        if (waiting == null) pickUp?.let { p -> if (p.draft(_draftKey.value).trim() == trimmed) p.setDraft(_draftKey.value, "") }
        // Something else was picked while it was chosen who answers. Then these words go there, and nothing waits for the choice any more.
        if (chosen != null && transient.value.let { it.imageMode || it.object3dMode || it.councilMode }) doneWaiting()
        if (dev.fonebrew.ui.components.isShellEscape(trimmed)) { sendShellEscape(trimmed); return }
        if (transient.value.imageMode) { sendImage(trimmed); return }
        if (transient.value.object3dMode) { sendObject3d(trimmed, transient.value.object3dScope); return }
        if (_pendingVideo.value?.let { it.note == null } == true) { transient.value = transient.value.copy(error = "The video is still being read. Send it in a moment."); if (chosen != null) giveBack(trimmed); return }
        val content = _pendingVideo.value?.note?.let { "$trimmed\n\n$it" } ?: trimmed
        if (transient.value.councilMode) { sendCouncil(content); return }
        if (chosen == null && choosing()) {
            letPhoneChoose(content, _pendingAttachments.value.isNotEmpty(), spoken, trimmed) { spec, v -> spokenNext = spoken; send(text, spec, v) }
            return
        }
        val spec = chosen ?: activeModelId.value?.let { registry.byId(it) } ?: run { sayNobodyHere(); giveBack(trimmed); return }
        // W2: the globe toggle only ever takes effect on a model that actually supports search
        // (defense in depth — the composer chip is already disabled otherwise).
        val webSearchOn = transient.value.webSearchOn && spec.supportsSearch
        val engine = engines.engineFor(spec, webSearchEnabled = webSearchOn) ?: run { giveBack(trimmed); return } // not runnable yet

        // W1: a vision-blind model with pending photos never silently drops them — refuse the
        // send with a visible error instead (plan §Send path). Nothing is inserted.
        val attachments = _pendingAttachments.value
        if (attachments.isNotEmpty() && !spec.supportsVision) {
            transient.value = transient.value.copy(
                error = "${spec.displayName} can't see images. Switch model or remove the photo.",
            )
            giveBack(trimmed)
            return
        }

        viewModelScope.launch {
            transient.value = transient.value.copy(error = null)
            if (limitReached(spec)) { sayLimitReached(); giveBack(trimmed); return@launch }
            var kept = false
            try {
                val parent = activeLeafId.value?.let { repository.node(it) }
                val metadata = buildMap {
                    if (attachments.isNotEmpty()) {
                        put(
                            Conversations.ATTACHMENTS_KEY,
                            Attachments.encode(attachments.map { Attachments.Attachment(path = it.path, mime = it.mime) }),
                        )
                    }
                    putAll(takeDocumentChange())
                    if (spoken) put(Conversations.SPOKEN_KEY, "true")
                }
                val userNode = Nodes.child(
                    parent = parent,
                    role = Role.USER,
                    content = content,
                    now = System.currentTimeMillis(),
                    metadata = metadata,
                )
                repository.insert(userNode)
                kept = true
                waiting?.let { waiting = null; pickUp?.setDraft(it.chat, it.typed) }
                embeddingLogger.onMessageInserted(userNode)
                moveLeaf(userNode.id)
                clearPendingAttachments()
                runTurn(spec, engine, userNode, webSearchEnabled = webSearchOn, verdict = verdict)
            } catch (t: Throwable) {
                if (!kept) giveBack(trimmed) else choosingService(false)
                transient.value = transient.value.copy(error = Trouble.of(t, NOT_SENT))
            }
        }
    }

    /** A message that would run as a command here and hasn't had a yes yet. */
    private val _commandAsked = MutableStateFlow<String?>(null)
    val commandAsked: StateFlow<String?> = _commandAsked.asStateFlow()
    private val commandsAllowed = HashSet<String>()
    /** The question that [commandAsked] is asked again for. */
    private var commandAgain: MessageNode? = null

    fun runCommand() {
        val text = _commandAsked.value ?: return
        _commandAsked.value = null
        dev.fonebrew.ui.components.shellEscapeCommand(text)?.let { commandsAllowed += it }
        val again = commandAgain; commandAgain = null
        if (again != null) sendShellEscape(text, again) else send(text)
    }
    fun dropCommand() { _commandAsked.value?.let { _commandAsked.value = null; if (commandAgain == null) _givenBack.value = it; commandAgain = null } }

    /**
     * `!`-sigil shell escape (Jupyter/IPython convention): runs the rest of [text] as a single
     * local command on this phone and posts its raw output as a turn — no model involved. Uses
     * [dev.fonebrew.data.remote.LocalExec], a one-shot exec, not the persistent interactive pty
     * the Terminal facet uses — a chat turn wants a finished result, not a live session.
     *
     * The first time a command is sent it waits in [commandAsked] for a yes, since it can do whatever the app
     * can and "!" is easily typed by accident. The yes is for exactly that command, until the app closes.
     */
    private fun sendShellEscape(text: String, again: MessageNode? = null) {
        val command = dev.fonebrew.ui.components.shellEscapeCommand(text) ?: return
        if (command !in commandsAllowed) { commandAgain = again; _commandAsked.value = text; return }
        viewModelScope.launch {
            stopRequested = false
            transient.value = transient.value.copy(error = null, genPhase = GenPhase.GENERATING)
            try {
                val parent = activeLeafId.value?.let { repository.node(it) }
                val userNode = again ?: Nodes.child(parent, Role.USER, text, System.currentTimeMillis()).also { repository.insert(it); embeddingLogger.onMessageInserted(it) }
                moveLeaf(userNode.id)
                var output: String? = null
                collectCancellable { output = shellExec(command, appContext.filesDir) }
                val resultNode = Nodes.child(
                    userNode, Role.ASSISTANT, output?.ifBlank { "(no output)" } ?: "You stopped it.", System.currentTimeMillis(),
                    metadata = if (output == null) mapOf("shell" to "true", "stopped" to "true") else mapOf("shell" to "true"),
                )
                repository.insert(resultNode)
                moveLeaf(resultNode.id)
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, "The command couldn't be run."))
            } finally {
                transient.value = transient.value.copy(genPhase = GenPhase.IDLE)
            }
        }
    }

    /**
     * Regenerate a reply for the user turn the path currently ends on — the
     * state a failed or stopped-before-output turn leaves behind.
     */
    fun regenerate() {
        if (transient.value.genPhase != GenPhase.IDLE) return
        viewModelScope.launch {
            val asked = activeLeafId.value?.let { repository.node(it) }?.takeIf { it.role == Role.USER } ?: return@launch
            // It is being made already, and asking again would pay for a second one.
            if (asked.id in object3dProviders.waiting.value) { carryOn3d(tell = true); return@launch }
            if (askedOtherwise(asked, null)) return@launch
            if (transient.value.councilMode) sendCouncil(asked.content, asked) else answerAlone(asked)
        }
    }

    private fun answerAlone(asked: MessageNode) {
        if (!choosing()) { regenerate(null, null, asked); return }
        letPhoneChoose(asked.content, Attachments.decode(asked.metadata[Conversations.ATTACHMENTS_KEY]).isNotEmpty(), spoken = false, giveBack = null, again = asked) { spec, v -> regenerate(spec, v, asked) }
    }

    /** A video is asked for on a page of its own, which opens again with the words in it. */
    val videoAgain: StateFlow<Boolean> get() = _videoAgain
    private val _videoAgain = MutableStateFlow(false)
    fun videoPageOpened() { _videoAgain.value = false }

    /**
     * Asks again for a picture, a 3D object, a video or a command, which the chat's model has no part in. While the
     * way it was asked is still set up it goes there at once; otherwise the words are back in the box with that way
     * on, so it is seen who makes it and what it costs. False for an ordinary question.
     */
    private fun askedOtherwise(question: MessageNode, answer: MessageNode?): Boolean {
        val asks = question.metadata[Conversations.ASKS_KEY] ?: when {
            answer == null -> null
            Conversations.IMAGE_KEY in answer.metadata -> Conversations.ASKS_IMAGE
            Object3dNodeMeta.isObject3dNode(answer.metadata) -> Conversations.ASKS_OBJECT
            else -> null
        }
        val now = transient.value
        when {
            dev.fonebrew.ui.components.shellEscapeCommand(question.content) != null -> sendShellEscape(question.content, question)
            asks == Conversations.ASKS_IMAGE && now.imageMode && now.pictureMaker != null -> sendImage(question.content, question)
            asks == Conversations.ASKS_OBJECT && now.object3dMode -> sendObject3d(question.content, now.object3dScope, question)
            asks != null -> {
                moveLeaf(question.parentId)
                when (asks) {
                    Conversations.ASKS_IMAGE -> setComposerMode(ComposerMode.IMAGE)
                    Conversations.ASKS_VIDEO -> _videoAgain.value = true
                    Conversations.ASKS_OBJECT -> enterObject3dMode(if (answer?.metadata?.get(Object3dNodeMeta.KEY_SOURCE) == Object3dSource.CLOUD_GENERATED.name) Object3dGenScope.CLOUD else Object3dGenScope.ON_DEVICE)
                }
                _givenBack.value = question.content
                recomputeStatusAsync()
            }
            else -> return false
        }
        return true
    }

    private fun regenerate(chosen: ModelSpec?, verdict: dev.fonebrew.domain.choose.Verdict?, userNode: MessageNode) {
        if (transient.value.genPhase != GenPhase.IDLE) { doneWaiting(); return }
        val spec = chosen ?: activeModelId.value?.let { registry.byId(it) } ?: run { sayNobodyHere(); return }
        val webSearchOn = transient.value.webSearchOn && spec.supportsSearch
        val engine = engines.engineFor(spec, webSearchEnabled = webSearchOn) ?: run { doneWaiting(); return }
        viewModelScope.launch {
            if (!spec.supportsVision && userNode.metadata[Conversations.ATTACHMENTS_KEY] != null) {
                transient.value = transient.value.copy(error = "${readableName(spec)} can't see pictures, and this question has one. Pick a model that can, and ask again.")
                doneWaiting()
                return@launch
            }
            transient.value = transient.value.copy(error = null)
            val was = activeLeafId.value
            if (was != userNode.id) moveLeaf(userNode.id)
            runTurn(spec, engine, userNode, webSearchEnabled = webSearchOn, verdict = verdict)
            backToAnswer(userNode, was)
        }
    }

    /**
     * Load + stream + persist one assistant turn under [userNode]. KV-cache
     * (§8.3): resume from the node being continued (the user turn's parent) and
     * snapshot keyed to the new assistant node — local engine only; cloud/echo
     * ignore the session paths.
     */
    private suspend fun runTurn(
        spec: ModelSpec,
        engine: InferenceEngine,
        userNode: MessageNode,
        webSearchEnabled: Boolean = false,
        /** How this model came to answer, when this phone chose it. */
        verdict: dev.fonebrew.domain.choose.Verdict? = null,
    ) {
        if (limitReached(spec)) { choosingService(false); sayLimitReached(); return }
        // An answer that couldn't be written down is still here. It comes first, and nobody pays for it twice.
        pickUp?.let { store ->
            val waits = store.unfinished?.takeIf { it.text.isNotBlank() } ?: return@let
            if (!bringBack(store, waits) || waits.parentId == userNode.id) { choosingService(false); return }
        }
        val isLocal = spec.runtime == Runtime.LOCAL_GGUF
        val loadPath = userNode.parentId
            ?.takeIf { isLocal && kvCache.exists(it) }
            ?.let { kvCache.pathFor(it) }
        val assistantId = java.util.UUID.randomUUID().toString()
        val savePath = if (isLocal) kvCache.pathToSave(assistantId, loadPath) else null

        // Android may close an app nobody looks at, and an answer from the cloud arrives here just as one from
        // this phone does. So either goes on when the person leaves. GenerationService sees to an answer that is
        // over before Android got round to starting it. The test stand-in has nothing to keep.
        val staysOn = spec.runtime != Runtime.ECHO_DEV
        if (staysOn) startGenerationService()
        choosingService(false)
        stopRequested = false
        _unanswered.value = null
        val tokens = mutableListOf<GeneratedToken>()
        var cut: String? = null // why it ended early, where the model or its provider said so
        var ended = false
        var sent = ""
        var reading = emptyMap<String, String>() // what it was given to read
        var lost = false
        var genStart = System.currentTimeMillis()
        fun keepSoFar(text: String) { pickUp?.unfinished = PickUpStore.Unfinished(assistantId, userNode.id, spec.id, text, System.currentTimeMillis()) }
        keepSoFar("")
        try {
            // Load the active model (idempotent; a local GGUF may take several
            // seconds — shown as the "loading model" phase).
            transient.value = transient.value.copy(genPhase = GenPhase.LOADING, answering = spec.id)
            engine.loadModel(spec.modelPath ?: "(dev)", spec.contextWindow)
            repository.setTokenCount(
                userNode.id, spec.tokenizerId,
                runCatching { engine.countTokens(userNode.content) }.getOrDefault(0),
            )
            if (stopRequested) {
                // Stopped while the model was loading: keep the user turn, no reply.
                transient.value = transient.value.copy(stream = StreamState(), genPhase = GenPhase.IDLE)
                return
            }

            // Stream the assistant turn, keeping per-token data (entropy) for
            // the §5a colouring.
            transient.value = transient.value.copy(
                stream = StreamState(tokens = emptyList(), isGenerating = true),
                prefillPending = false,
                genPhase = GenPhase.GENERATING,
            )
            val fullPath = repository.path(userNode.id)
            // THREAD_TOPOLOGY_PLAN.md WP3: route the prompt through the newest compaction
            // boundary, if one applies to this path — the model sees the compacted
            // representation above the boundary, not the resent verbatim originals.
            val grounded = ground(effectivePromptPath(fullPath), fullPath, spec)
            val path = grounded.path
            reading = grounded.metadata
            genStart = System.currentTimeMillis()
            sent = path.joinToString("\n") { it.content }
            var keptAt = genStart
            collectCancellable {
                engine.generate(path, SamplingParams(), loadPath, savePath).collect { token ->
                    if (token.cut != null) { cut = token.cut; return@collect }
                    tokens += token
                    System.currentTimeMillis().let { now -> if (now - keptAt >= KEEP_EVERY_MS) { keptAt = now; keepSoFar(tokens.joinToString("") { it.text }) } }
                    transient.value = transient.value.copy(
                        stream = StreamState(tokens = tokens.toList(), isGenerating = true),
                    )
                }
            }

            // Persist the assistant turn (tagged with the producing model; a
            // stopped turn keeps its partial text and says it was cut).
            val assistantText = tokens.joinToString("") { it.text }.trim()
            if (assistantText.isEmpty() && stopRequested) {
                // It may have thought, or read a long chat, before it said a word, and that is paid for.
                recordBill(spec, billOf(spec, engine, sent, ""), rootIdFor(userNode.id), assistantId, genStart)
                transient.value = transient.value.copy(stream = StreamState(), genPhase = GenPhase.IDLE)
                return
            }
            ended = true
            // Nothing at all is no answer, and a bubble with nothing in it would look like one.
            if (assistantText.isEmpty()) throw IllegalStateException(cut ?: NO_ANSWER)
            // Cost (G1): price a finished cloud turn from the provider-reported usage the
            // engine captured this turn (UsageAccumulator). On-device turns report no usage,
            // so they carry no cost line — the honest "no money changed hands" state.
            val cloudEngine = engine as? dev.fonebrew.inference.cloud.CloudEngine
            val freeWhy = if (onFree()) freeAllowance?.pick()?.takeIf { it.use?.providerId == spec.providerId }?.why else null
            val bill = billOf(spec, engine, sent, assistantText)
            val cloudUsage = bill?.usage
            val cloudCostMinor = bill?.costMinor
            val costMeta = bill?.metadata.orEmpty() + freeWhy?.let { mapOf(Conversations.FREE_KEY to it) }.orEmpty()
            // W2 (web search): metadata["webSearch"]="true" records that the model was
            // *allowed* to search this turn — the watched-object fact — regardless of whether
            // it actually used the tool or any source came back. Sources/pause are only ever
            // non-empty/true on a CloudEngine that reported them via its SSE hooks.
            val searchSources = cloudEngine?.lastSources.orEmpty()
            val searchMeta = buildMap {
                if (webSearchEnabled) put(Conversations.WEB_SEARCH_KEY, "true")
                if (searchSources.isNotEmpty()) put(Conversations.SOURCES_KEY, Sources.encode(searchSources))
                if (cloudEngine?.wasPaused == true) put(Conversations.SEARCH_PAUSED_KEY, "true")
            }
            // 2026-08-29 audit gap 4 ("influence not edge-wise"): the only point this turn's
            // per-token entropy still exists is this in-memory `tokens` list — captured here, at
            // persist time, or never (see dev.fonebrew.domain.thread.MessageConfidence's own KDoc
            // for why mean-entropy and why "now or never"). Absent (no key at all), not a fake 0,
            // where the model reported nothing (Echo, and cloud models that don't say).
            val confidence = dev.fonebrew.domain.thread.MessageConfidence.fromEntropies(tokens.map { it.entropy })
            val confidenceMeta = confidence?.let {
                mapOf(dev.fonebrew.domain.thread.MessageConfidence.METADATA_KEY to it.toString()) +
                    if (tokens.any { t -> t.estimated }) mapOf(dev.fonebrew.domain.thread.MessageConfidence.ESTIMATED_KEY to "true") else emptyMap()
            } ?: emptyMap()
            val assistantNode = Nodes.child(
                parent = userNode,
                role = Role.ASSISTANT,
                content = assistantText,
                now = System.currentTimeMillis(),
                modelId = spec.id,
                metadata = (if (stopRequested) mapOf("stopped" to "true") else cut?.let(CutShort::brokeOff).orEmpty()) + costMeta + searchMeta + confidenceMeta + grounded.metadata +
                    verdict?.let { mapOf(Conversations.CHOSEN_KEY to it.line) }.orEmpty(),
                idGen = { assistantId }, // so the KV snapshot is keyed to this node
            )
            repository.insert(assistantNode)
            val outCount = runCatching { engine.countTokens(assistantText) }.getOrDefault(0)
            repository.setTokenCount(assistantNode.id, spec.tokenizerId, outCount)
            moveLeaf(assistantNode.id)

            // Usage ledger (Doc 07 "Myself"): one honest entry per turn. A cloud turn carries the
            // provider-reported tokens + cost; an on-device turn is counted with the model's own
            // tokenizer (flagged estimated — the prompt count approximates the templated prompt)
            // and costs nothing — the sovereignty record. On-device only; never leaves the device.
            // Guarded so a ledger write can never fail the turn itself.
            runCatching {
                // The chat's identity is the TRUE root, from the untruncated fullPath — a
                // compaction-boundary DROPPED root (rare, but possible for an F0 root with no
                // must-include directive) must never change which conversation a ledger entry
                // is filed under.
                val chatId = fullPath.firstOrNull()?.id ?: userNode.id
                val inCount = cloudUsage?.inputTokens?.toLong()
                    ?: runCatching { engine.countTokens(path.joinToString("\n") { it.content }).toLong() }.getOrDefault(0L)
                ledgerStore.append(
                    dev.fonebrew.domain.ledger.LedgerCapture.singleTurn(
                        timestampMillis = System.currentTimeMillis(),
                        chatId = chatId,
                        nodeId = assistantNode.id,
                        projectId = session.conversationProjects.value[chatId],
                        model = spec.id,
                        provider = spec.providerId ?: "on-device",
                        // Keyed on the spec, not on LOCAL_GGUF: Gemini Nano and the Echo dev engine also
                        // never leave the device, and the ledger is the record of what did.
                        tier = if (spec.isOnDevice) dev.fonebrew.domain.ledger.Tier.ON_DEVICE else dev.fonebrew.domain.ledger.Tier.CLOUD,
                        inputTokens = inCount,
                        // What it thought first is paid for and isn't in the answer.
                        outputTokens = cloudUsage?.outputTokens?.toLong() ?: outCount.toLong(),
                        estCostMinor = cloudCostMinor ?: 0L,
                        latencyMs = System.currentTimeMillis() - genStart,
                        status = if (stopRequested) dev.fonebrew.domain.ledger.Status.STOPPED else dev.fonebrew.domain.ledger.Status.COMPLETE,
                        estimated = bill?.estimated ?: true,
                    ),
                )
            }
            // THREAD_TOPOLOGY_PLAN.md WP7: snapshot this turn's per-token stream into
            // lastTurnTokens before the reset below empties it — the Instruments panel's
            // TokenHeatmap inspects the turn that just finished, not only a live one.
            transient.value = transient.value.copy(
                stream = StreamState(),
                lastTurnTokens = tokens.toList(),
                genPhase = GenPhase.IDLE,
            )
            recomputeStatus(spec, assistantNode.id)
        } catch (t: Throwable) {
            // It broke off half way. What had come by then stays, and was paid for, so a limit has to know of it.
            val said = tokens.joinToString("") { it.text }.trim()
            val bill = if (sent.isNotEmpty()) billOf(spec, engine, sent, said) else null
            recordBill(spec, bill, rootIdFor(userNode.id), assistantId, genStart, broke = true)
            val why = freeRefusal(spec, t) ?: Trouble.of(t, if (said.isEmpty()) NO_ANSWER else HALF_DONE)
            val kept = if (said.isEmpty() || !viewModelScope.isActive) null else runCatching {
                repository.node(assistantId) ?: Nodes.child(
                    userNode, Role.ASSISTANT, said, System.currentTimeMillis(), modelId = spec.id,
                    metadata = CutShort.brokeOff(why) + bill?.metadata.orEmpty() + reading +
                        (if (webSearchEnabled) mapOf(Conversations.WEB_SEARCH_KEY to "true") else emptyMap()) + verdict?.let { mapOf(Conversations.CHOSEN_KEY to it.line) }.orEmpty(),
                    idGen = { assistantId },
                ).also { repository.insert(it) }
            }.onFailure { lost = true }.getOrNull()
            if (kept != null) moveLeaf(kept.id)
            if (lost) keepSoFar(said)
            transient.value = transient.value.copy(
                stream = StreamState(),
                lastTurnTokens = if (kept != null) tokens.toList() else transient.value.lastTurnTokens,
                // Said beside the answer when there is one, for as long as it is there.
                error = if (lost && pickUp != null) ANSWER_WAITS else why.takeIf { kept == null },
                genPhase = GenPhase.IDLE,
            )
            recomputeStatusAsync() // also with nothing said: it may have been too long, and then there is a way on
        } finally {
            // Not when the whole chat is being taken down with the app, or it couldn't be written down: then it is what gets picked up.
            if (viewModelScope.isActive && !lost) pickUp?.unfinished = null
            transient.value = transient.value.copy(answering = null)
            if (staysOn) stopGenerationService()
        }
    }

    /** A free allowance that ran out: that provider sits out today, and whoever is next is named before anything goes to them. */
    private fun freeRefusal(spec: ModelSpec, t: Throwable): String? {
        val free = freeAllowance?.takeIf { onFree() } ?: return null
        val id = spec.providerId?.takeIf { dev.fonebrew.domain.cost.FreeAllowance.turnedAway(t.message) } ?: return null
        val name = providers.byId(id)?.displayName ?: "That provider"
        free.turnedAway(id)
        val next = free.pick()?.use?.name
        return "$name said its free allowance is used up. " + (next?.let { "$it is next if you ask again." } ?: dev.fonebrew.domain.cost.FreeAllowance.NOBODY)
    }

    fun toggleCouncil() {
        transient.value = transient.value.copy(councilMode = !transient.value.councilMode)
    }

    fun toggleModelDiversity() {
        transient.value = transient.value.copy(modelDiversity = !transient.value.modelDiversity)
    }

    /** The composer's globe-chip toggle (W2 — web search): per-turn opt-in, default off. The
     *  UI only ever calls this when [ChatUiState.activeSupportsSearch] is true (the chip is
     *  disabled otherwise), but [send]/[regenerate] re-AND it against the active spec before
     *  it ever reaches an engine — defense in depth, not a second source of truth. */
    fun toggleWebSearch() {
        transient.value = transient.value.copy(webSearchOn = !transient.value.webSearchOn)
    }

    /** One of several who answer: what it is called, the model it speaks with, and who it is where it is a voice of its own. */
    private class Seat(val label: String, val spec: ModelSpec, val voice: dev.fonebrew.data.Participant? = null)

    /** A single voice in a council fan-out: its label, the model + engine it runs on,
     *  and an optional persona system prompt. */
    private class Voice(
        val label: String,
        val spec: ModelSpec,
        val engine: InferenceEngine,
        val systemPrompt: String?,
        /** Read by this voice alone, on top of the chat's own documents. */
        val documents: List<DocRef> = emptyList(),
        /** It speaks with the chat's own model, and that is on a free allowance. */
        val free: Boolean = false,
    )

    /**
     * Who is asked when several answer. The one place this is decided, so what the chat says before
     * sending and who then gets the message can't differ. [active] is the chat's own model.
     */
    private fun seats(everyModel: Boolean, active: ModelSpec?): List<Seat> {
        if (everyModel) {
            // Each model is a voice (a group chat of models), no personas.
            return SeveralModels.asked(registry.allSpecs().filter { engines.isRunnable(it) }, active, councilStore.cloudModels.value)
                .map { Seat(it.displayName, it) }
        }
        // Persona council = the editable roster (IA §B4): each member runs its own model
        // (or the chat's active model) with its instructions + long-term memory folded in.
        val roster = councilStore.participants.value
        return roster.filter { it.on }.ifEmpty { roster }.ifEmpty {
            Council.defaultAgents.map { dev.fonebrew.data.Participant("d-${it.name}", it.name, it.systemPrompt) }
        }.mapNotNull { p -> (p.modelId?.let { registry.byId(it) } ?: active)?.let { Seat(p.name, it, p) } }
    }

    private fun councilVoices(): List<Voice> {
        val active = activeModelId.value?.let { registry.byId(it) }
        return seats(transient.value.modelDiversity, active).mapNotNull { seat ->
            val engine = engines.engineFor(seat.spec) ?: return@mapNotNull null
            Voice(
                seat.label, seat.spec, engine, seat.voice?.let(dev.fonebrew.data.CouncilStore::systemPromptFor), seat.voice?.documents.orEmpty(),
                free = onFree() && seat.spec.id == active?.id,
            )
        }
    }

    /**
     * Council fan-out (handoff §4a/§4b): send the same context to N named agents
     * (persona-diversity — one model, different system prompts) and hold their
     * answers as sibling responses under the user turn. On-device this is
     * sequential — one phone cannot truly run N models at once (§4b) — streamed
     * into separate panes as each completes.
     */
    private fun sendCouncil(text: String, again: MessageNode? = null, only: String? = null) {
        val kind = if (transient.value.modelDiversity) Voices.MODELS else Voices.PERSONAS
        val allVoices = councilVoices().filter { only == null || it.label == only }
        if (allVoices.isEmpty()) {
            transient.value = transient.value.copy(
                error = if (transient.value.modelDiversity) "There is no model on this phone to ask. Get one, or turn on a cloud model under Who answers." else "The model for this chat can't run on this phone.",
            )
            if (again == null) _givenBack.value = text
            return
        }
        // A leading "@Name" addresses one participant only — same fan-out machinery, just
        // narrowed to a single voice for this turn (handoff §4a follow-up).
        val addressee = dev.fonebrew.domain.council.CouncilRouting.addressee(text, allVoices.map { it.label })
        val voices = addressee?.let { name -> allVoices.filter { it.label.equals(name, ignoreCase = true) } } ?: allVoices

        // W1: same "never silently drop a pending photo" guarantee as the single-model send
        // path, adapted for a fan-out — block the whole turn (not a per-voice partial send)
        // when nothing in this council can see it, rather than sending the images to some
        // voices and silently dropping them for the rest.
        val attachments = if (again == null) _pendingAttachments.value else emptyList()
        if ((attachments.isNotEmpty() || again != null && again.metadata[Conversations.ATTACHMENTS_KEY] != null) && voices.none { it.spec.supportsVision }) {
            transient.value = transient.value.copy(
                error = "None of the voices here can see pictures. Take the photo off, or give one a model that can.",
            )
            if (again == null) _givenBack.value = text
            return
        }

        viewModelScope.launch {
            transient.value = transient.value.copy(error = null)
            voices.firstOrNull { !it.spec.isOnDevice }?.let { if (limitReached(it.spec)) { sayLimitReached(); if (again == null) _givenBack.value = text; return@launch } }
            val parent = activeLeafId.value?.let { repository.node(it) }
            val userNode = again ?: Nodes.child(
                parent, Role.USER, text, System.currentTimeMillis(),
                metadata = buildMap {
                    addressee?.let { put("addressedTo", it) }
                    putAll(takeDocumentChange())
                    // Attach like the single-model path; each voice's own engine gates on its
                    // own model's supportsVision (AnthropicEngine/GeminiEngine/OpenAiCompatEngine
                    // contentOf()), so a mixed vision/blind council sees the image only through
                    // the voices that can actually read it — never a hard requirement that every
                    // voice support vision, matching the "some voices are blind" reality of a
                    // model-diversity council.
                    if (attachments.isNotEmpty()) {
                        put(
                            Conversations.ATTACHMENTS_KEY,
                            Attachments.encode(attachments.map { Attachments.Attachment(path = it.path, mime = it.mime) }),
                        )
                    }
                },
            )
            if (again == null) try {
                repository.insert(userNode)
                embeddingLogger.onMessageInserted(userNode)
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, NOT_SENT))
                _givenBack.value = text
                return@launch
            }
            moveLeaf(userNode.id)
            if (again == null) clearPendingAttachments()

            startGenerationService()
            stopRequested = false
            // Home-screen widget provenance: a Council with any cloud voice is a cloud turn.
            turnRunOnDevice.value = voices.all { it.spec.isOnDevice }
            try {
                transient.value = transient.value.copy(genPhase = GenPhase.LOADING)
                val basePath = repository.path(userNode.id)
                val toRead = effectivePromptPath(basePath) // a chat that was shortened is short for each of them
                val cards = voices.map { CouncilCard(it.label, "", false, null) }.toMutableList()
                transient.value = transient.value.copy(councilStreaming = cards.toList(), genPhase = GenPhase.GENERATING)
                val failed = ArrayList<String>()
                for ((i, voice) in voices.withIndex()) {
                    if (stopRequested) break // stop skips the remaining voices
                    val sb = StringBuilder()
                    var sent = ""
                    val startedAt = System.currentTimeMillis()
                    // Each one is paid for, so each one is held against the limit before it is asked.
                    if (limitReached(voice.spec)) {
                        failed += "${voice.label} wasn't asked, because this chat has used what you allowed it."
                        cards[i] = cards[i].copy(done = true)
                        continue
                    }
                    // One voice that can't answer never silences the ones after it.
                    var given = emptyMap<String, String>()
                    var cut: String? = null
                    transient.value = transient.value.copy(answering = voice.spec.id)
                    try {
                        voice.engine.loadModel(voice.spec.modelPath ?: "(dev)", voice.spec.contextWindow)
                        if (stopRequested) break
                        val grounded = ground(toRead, basePath, voice.spec, voice.documents)
                        given = grounded.metadata
                        val msgs = buildList {
                            voice.systemPrompt?.let { add(MessageNode("council-sys-$i", null, Role.SYSTEM, it, createdAt = System.currentTimeMillis())) }
                            addAll(grounded.path)
                        }
                        sent = msgs.joinToString("\n") { it.content }
                        collectCancellable {
                            voice.engine.generate(msgs, SamplingParams()).collect { tok ->
                                if (tok.cut != null) { cut = tok.cut; return@collect }
                                sb.append(tok.text)
                                cards[i] = cards[i].copy(text = sb.toString())
                                transient.value = transient.value.copy(councilStreaming = cards.toList())
                            }
                        }
                        if (sb.isBlank() && !stopRequested) throw IllegalStateException(cut ?: NO_ANSWER)
                        val bill = billOf(voice.spec, voice.engine, sent, sb.toString(), voice.free)
                        if (sb.isBlank()) { recordBill(voice.spec, bill, basePath.firstOrNull()?.id, java.util.UUID.randomUUID().toString(), startedAt, voice.label); break }
                        val node = Nodes.child(
                            parent = userNode, role = Role.ASSISTANT, content = sb.toString().trim(),
                            now = System.currentTimeMillis(), modelId = voice.spec.id,
                            metadata = buildMap {
                                put(Voices.KEY, userNode.id); put(Voices.KIND, kind)
                                put("agent", voice.label)
                                if (stopRequested) put("stopped", "true") else cut?.let { putAll(CutShort.brokeOff(it)) }
                                putAll(grounded.metadata)
                                putAll(bill?.metadata.orEmpty())
                            },
                        )
                        repository.insert(node)
                        recordBill(voice.spec, bill, basePath.firstOrNull()?.id, node.id, startedAt, voice.label)
                        repository.setTokenCount(node.id, voice.spec.tokenizerId, runCatching { voice.engine.countTokens(sb.toString()) }.getOrDefault(0))
                        cards[i] = cards[i].copy(done = true, nodeId = node.id, cut = CutShort.line(node.metadata))
                    } catch (c: kotlinx.coroutines.CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        val why = Trouble.of(t, if (sb.isBlank()) NO_ANSWER else HALF_DONE)
                        val bill = if (sent.isNotEmpty()) billOf(voice.spec, voice.engine, sent, sb.toString(), voice.free) else null
                        // What it said before it broke off stays, with why beside it, like an answer that was stopped.
                        val kept = if (sb.isBlank()) null else runCatching {
                            Nodes.child(
                                parent = userNode, role = Role.ASSISTANT, content = sb.toString().trim(), now = System.currentTimeMillis(), modelId = voice.spec.id,
                                metadata = mapOf(Voices.KEY to userNode.id, Voices.KIND to kind, "agent" to voice.label) + CutShort.brokeOff(why) + given + bill?.metadata.orEmpty(),
                            ).also { repository.insert(it) }
                        }.getOrNull()
                        recordBill(voice.spec, bill, basePath.firstOrNull()?.id, kept?.id ?: java.util.UUID.randomUUID().toString(), startedAt, voice.label, broke = true)
                        if (kept == null) failed += if (sb.isNotBlank()) "${voice.label} answered, but this phone has no room to keep it." else "${voice.label} didn't answer. $why"
                        cards[i] = cards[i].copy(done = true, nodeId = kept?.id, cut = kept?.let { CutShort.line(it.metadata) })
                    }
                    transient.value = transient.value.copy(councilStreaming = cards.toList())
                }
                if (failed.isNotEmpty()) transient.value = transient.value.copy(error = failed.joinToString("\n"))
                // Leaf stays at the user node: the panel is now held simultaneously.
                transient.value = transient.value.copy(councilStreaming = null, genPhase = GenPhase.IDLE)
            } catch (t: Throwable) {
                transient.value = transient.value.copy(councilStreaming = null, genPhase = GenPhase.IDLE, error = Trouble.of(t, "Asking them didn't work. Try again."))
            } finally {
                turnRunOnDevice.value = null
                transient.value = transient.value.copy(answering = null)
                stopGenerationService()
            }
        }
    }

    /**
     * Image turn (§6): the prompt becomes a user node, the generated image an
     * assistant node tagged [Conversations.IMAGE_KEY] — every turn is a node,
     * including image turns. Made by whoever the line above the box names, and by nobody
     * else: a provider only when it was picked, never because the phone has no model.
     */
    /** With [again], that question is asked once more and gets another picture beside the first. */
    private fun sendImage(prompt: String, again: MessageNode? = null) {
        val makers = makersNow()
        val maker = transient.value.pictureMaker
        val sdModel = if (maker?.cloud == false) sdModels.models.value.firstOrNull { PictureMakers.here(it.name).id == maker.id } else null
        val cloud = if (maker?.cloud == true) imageProviders.providers.value.firstOrNull { PictureMakers.from(it).id == maker.id && imageProviders.hasApiKey(it.id) } else null
        if (sdModel == null && cloud == null) {
            transient.value = transient.value.copy(
                error = when {
                    makers.isEmpty() -> "There is no image model. Download one in Models, or add an image service in Settings."
                    maker == null -> "Choose who makes the image first."
                    else -> "${maker.name} isn't here any more. Choose who makes the image."
                },
            )
            _givenBack.value = prompt
            return
        }
        // W1: image mode is text-to-image only — [ImageParams] has no image-input field at
        // all, so unlike the single-model/council paths there's no engine that could ever read
        // a pending photo here. Refuse the send rather than silently discarding it (same
        // "never silently drops them" guarantee as the vision-blind-model refusal in send()).
        if (_pendingAttachments.value.isNotEmpty()) {
            transient.value = transient.value.copy(
                error = "Making an image doesn't use a photo. Switch mode or remove the photo.",
            )
            _givenBack.value = prompt
            return
        }
        viewModelScope.launch {
            transient.value = transient.value.copy(error = null)
            if (cloud != null && limitReached()) { sayLimitReached(); _givenBack.value = prompt; return@launch }
            val was = activeLeafId.value
            val parent = was?.let { repository.node(it) }
            val userNode = again ?: Nodes.child(parent, Role.USER, prompt, System.currentTimeMillis(), metadata = mapOf(Conversations.ASKS_KEY to Conversations.ASKS_IMAGE))
            if (again == null) try {
                repository.insert(userNode)
                embeddingLogger.onMessageInserted(userNode)
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, NOT_SENT))
                _givenBack.value = prompt
                return@launch
            }
            moveLeaf(userNode.id)

            startGenerationService()
            // Home-screen widget provenance: the image comes from on-device SD or a cloud provider,
            // never from the chat's text model.
            turnRunOnDevice.value = sdModel != null
            var made = false
            try {
                transient.value = transient.value.copy(genPhase = GenPhase.GENERATING)
                val (path, producerId) = if (sdModel != null) {
                    // On-device: unload the LLM first (RAM), then the slow SD run.
                    engines.unloadLocalModel()
                    val engine = dev.fonebrew.inference.image.SdImageEngine(sdModel.path, imageStore)
                    try {
                        engine.generate(prompt, ImageParams.onPhone(sdModel.path)) to "sd:${sdModel.name}"
                    } finally {
                        engine.release()
                    }
                } else {
                    val key = imageProviders.apiKey(cloud!!.id)
                        ?: throw IllegalStateException("There is no key for ${cloud.displayName}. Add it in Settings, Models.")
                    val engine = ImageEngineFactory.create(cloud, key, imageStore)
                    dev.fonebrew.domain.net.paidFor(cloud.displayName) { engine.generate(prompt, ImageParams()) } to "cloud:image:${cloud.kind.name.lowercase()}"
                }
                made = true
                val imageNode = Nodes.child(
                    parent = userNode,
                    role = Role.ASSISTANT,
                    content = "",
                    now = System.currentTimeMillis(),
                    modelId = producerId,
                    metadata = mapOf(Conversations.IMAGE_KEY to path),
                )
                repository.insert(imageNode)
                moveLeaf(imageNode.id)
                transient.value = transient.value.copy(genPhase = GenPhase.IDLE)
            } catch (t: Throwable) {
                transient.value = transient.value.copy(
                    genPhase = GenPhase.IDLE,
                    error = if (made && Trouble.isFull(t)) "The image was made, but this phone has no room to keep it in the chat. Make some room before you ask again." else Trouble.of(t, "The image wasn't made. Try again."),
                )
                if (again != null) backToAnswer(again, was)
            } finally {
                turnRunOnDevice.value = null
                stopGenerationService()
            }
        }
    }

    /** What one 3D generation produced, before it's minted into a node — the shared shape
     *  [generateObject3dOnDevice]/[generateObject3dCloud] return to [sendObject3d]. */
    private data class Object3dGeneration(
        val relativePath: String,
        val format: String,
        val source: Object3dSource,
        val provider: dev.fonebrew.domain.object3d.Object3dCloudProvider?,
        val producerId: String,
        /** The service's own job, which is let go of once the object stands in the chat. */
        val job: dev.fonebrew.data.Object3dProviderStore.Making? = null,
    )

    /**
     * 3D-object turn (docs/design/objects-3d.md §1): the prompt becomes a user node, the
     * generated model an assistant node carrying [Object3dNodeMeta.metadata] — every turn is a
     * node, including 3D turns, exactly like [sendImage]'s image turns.
     */
    private fun sendObject3d(prompt: String, scope: Object3dGenScope, again: MessageNode? = null) {
        if (again == null && _pendingAttachments.value.isNotEmpty()) {
            transient.value = transient.value.copy(error = "Making a 3D object doesn't use a photo. Switch mode or remove the photo.")
            _givenBack.value = prompt
            return
        }
        viewModelScope.launch {
            transient.value = transient.value.copy(error = null)
            if (scope == Object3dGenScope.CLOUD && limitReached()) { sayLimitReached(); _givenBack.value = prompt; return@launch }
            val was = activeLeafId.value
            val parent = was?.let { repository.node(it) }
            val userNode = again ?: Nodes.child(parent, Role.USER, prompt, System.currentTimeMillis(), metadata = mapOf(Conversations.ASKS_KEY to Conversations.ASKS_OBJECT))
            if (again == null) try {
                repository.insert(userNode)
                embeddingLogger.onMessageInserted(userNode)
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, NOT_SENT))
                _givenBack.value = prompt
                return@launch
            }
            moveLeaf(userNode.id)

            startGenerationService()
            // Home-screen widget provenance: on-device 3D prompts the active model (null: describe it);
            // the cloud scope sends the prompt to a cloud 3D provider.
            turnRunOnDevice.value = if (scope == Object3dGenScope.CLOUD) false else null
            try {
                transient.value = transient.value.copy(genPhase = GenPhase.GENERATING)
                val generated = when (scope) {
                    Object3dGenScope.ON_DEVICE -> generateObject3dOnDevice(prompt)
                    Object3dGenScope.CLOUD -> generateObject3dCloud(prompt, userNode.id)
                }
                val objectNode = objectNode(userNode, generated, prompt)
                repository.insert(objectNode)
                generated.job?.let(object3dProviders::doneMaking)
                moveLeaf(objectNode.id)
                transient.value = transient.value.let { t -> t.copy(genPhase = GenPhase.IDLE, object3dMode = false).answeredBy(t.whoAnswers()) }
            } catch (t: Throwable) {
                transient.value = transient.value.copy(
                    genPhase = GenPhase.IDLE,
                    error = Trouble.of(t, "The 3D object wasn't made. Try again."),
                )
                if (again != null) backToAnswer(again, was)
            } finally {
                turnRunOnDevice.value = null
                stopGenerationService()
            }
        }
    }

    /** §4: prompts the ACTIVE chat engine (on-device by default, binding rule 2) via the same
     *  [EngineGenerator] seam `GitConnect`/`CodeLens` use for a one-shot model call. Never falls
     *  back to cloud on its own — that is only ever the user's separate, explicit mini-chooser
     *  pick (rule 2's "cloud is opt-in per use, never a hidden fallback"). */
    private suspend fun generateObject3dOnDevice(prompt: String): Object3dGeneration {
        val spec = activeModelId.value?.let { registry.byId(it) }
            ?: throw IllegalStateException("There is no model to make it with. Pick one first.")
        if (!spec.isOnDevice) throw IllegalStateException("This way of making it stays on this phone, and ${readableName(spec)} is in the cloud. Pick a model on this phone first.")
        val engine = engines.engineFor(spec)
            ?: throw IllegalStateException("The model for this chat can't run on this phone. Pick another one.")
        val generator = EngineGenerator(engine, spec.modelPath)
        return when (val outcome = ProceduralObjectEngine(generator).generate(prompt)) {
            is ProceduralOutcome.Dsl -> {
                val bytes = ProceduralSceneCodec.toJsonString(outcome.scene).toByteArray(Charsets.UTF_8)
                val relativePath = object3dStore.save(bytes, Object3dNodeMeta.DSL_JSON_EXTENSION)
                Object3dGeneration(relativePath, Object3dNodeMeta.DSL_JSON_FORMAT, Object3dSource.ON_DEVICE_GENERATED, null, "object3d:on-device")
            }
            is ProceduralOutcome.RawObj -> {
                val bytes = outcome.objText.toByteArray(Charsets.UTF_8)
                val relativePath = object3dStore.save(bytes, "obj")
                Object3dGeneration(relativePath, Object3dFormat.OBJ.name, Object3dSource.ON_DEVICE_GENERATED, null, "object3d:on-device")
            }
            is ProceduralOutcome.Failure ->
                throw IllegalStateException("The model's answer wasn't a shape that can be drawn. Describe it more simply, or try again.")
        }
    }

    /** §5: a configured, keyed cloud 3D provider — always the user's explicit per-use opt-in
     *  (the mini-chooser), never a silent fallback from the on-device path above. */
    private suspend fun generateObject3dCloud(prompt: String, askedIn: String): Object3dGeneration {
        val config = object3dMaker(transient.value)
            ?: throw IllegalStateException("No 3D service is set up. Add one in Settings, Models.")
        val apiKey = object3dProviders.apiKey(config.id)
            ?: throw IllegalStateException("There is no key for ${config.displayName}. Add it in Settings, Models.")
        val engine = CloudObject3dEngineFactory.create(config.kind, apiKey, config.baseUrl)
        var job: dev.fonebrew.data.Object3dProviderStore.Making? = null
        val bytes = try {
            engine.textTo3d(prompt) { id -> job = dev.fonebrew.data.Object3dProviderStore.Making(config.id, id, askedIn, System.currentTimeMillis()).also(object3dProviders::keepMaking) }
        } catch (t: Throwable) {
            if (t !is dev.fonebrew.inference.object3d.StillBeingMade && t !is CancellationException) job?.let(object3dProviders::doneMaking)
            throw t
        }
        return kept3d(bytes, config.kind).copy(job = job)
    }

    private suspend fun kept3d(bytes: ByteArray, kind: dev.fonebrew.domain.object3d.Object3dCloudProvider): Object3dGeneration {
        val format = Object3dFormatSniffer.sniff(bytes) ?: Object3dFormat.GLB
        val relativePath = try { object3dStore.save(bytes, format.extensions.first()) } catch (e: java.io.IOException) {
            throw dev.fonebrew.inference.object3d.StillBeingMade("Your object is made, but this phone has no room to keep it. Make room, then come back to this chat. Fetching it again costs nothing.")
        }
        return Object3dGeneration(relativePath, format.name, Object3dSource.CLOUD_GENERATED, kind, "object3d:${kind.name.lowercase()}")
    }

    private fun objectNode(parent: MessageNode, made: Object3dGeneration, prompt: String) = Nodes.child(
        parent = parent, role = Role.ASSISTANT, content = "", now = System.currentTimeMillis(), modelId = made.producerId,
        metadata = Object3dNodeMeta.metadata(relativePath = made.relativePath, format = made.format, source = made.source, provider = made.provider, prompt = prompt),
    )

    private var looking3d: Job? = null

    /** Looks how the 3D objects are doing that a service was still making when the connection or the app went. Asking again costs nothing. */
    fun carryOn3d(tell: Boolean = false) {
        if (tell && looking3d?.isActive == true) transient.value = transient.value.copy(error = "Fonebrew is looking now. The object shows up here when it is done.")
        if (looking3d?.isActive == true || transient.value.genPhase != GenPhase.IDLE || object3dProviders.making().isEmpty()) return
        looking3d = viewModelScope.launch {
            for (m in object3dProviders.making()) {
                val config = object3dProviders.providers.value.firstOrNull { it.id == m.providerId }
                val key = config?.let { object3dProviders.apiKey(it.id) }
                val asked = repository.node(m.nodeId)
                if (config == null || key == null || asked == null) { object3dProviders.doneMaking(m); continue }
                try {
                    val made = kept3d(CloudObject3dEngineFactory.create(config.kind, key, config.baseUrl).carryOn(m.jobId), config.kind)
                    val node = objectNode(asked, made, asked.content)
                    repository.insert(node)
                    object3dProviders.doneMaking(m)
                    if (activeLeafId.value == asked.id) moveLeaf(node.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: dev.fonebrew.inference.object3d.StillBeingMade) {
                    if (tell) transient.value = transient.value.copy(error = e.message)
                    if (System.currentTimeMillis() - m.startedAt > DAY_MS) {
                        object3dProviders.doneMaking(m)
                        transient.value = transient.value.copy(error = "${config.displayName} still hadn't finished your 3D object after a day. Look at your account there.")
                    }
                } catch (t: Throwable) {
                    // With no room to keep it, it waits there to be fetched again, which costs nothing.
                    if (!Trouble.isFull(t)) object3dProviders.doneMaking(m)
                    transient.value = transient.value.copy(error = Trouble.of(t, "The 3D object wasn't made."))
                }
            }
        }
    }

    /**
     * §1's "3D file…" import: any supported file, copied into app storage and minted as a node
     * — "the preview anything's output path" (ChatGPT, Meshy, a slicer, a scanner…). [uri] is a
     * SAF `OpenDocument` result; the caller (ChatScreen) owns the picker itself.
     */
    fun importObject3d(uri: android.net.Uri, displayName: String?) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        viewModelScope.launch {
            transient.value = transient.value.copy(error = null)
            try {
                val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } ?: throw IllegalStateException("That file couldn't be opened.")
                val format = Object3dFormatSniffer.sniff(bytes, displayName)
                    ?: throw IllegalStateException("This isn't a 3D file Fonebrew can open.")
                val relativePath = object3dStore.save(bytes, format.extensions.first())

                val parent = activeLeafId.value?.let { repository.node(it) }
                val userNode = Nodes.child(
                    parent, Role.USER,
                    "3D file: ${displayName ?: format.label}",
                    System.currentTimeMillis(),
                )
                repository.insert(userNode)
                embeddingLogger.onMessageInserted(userNode)
                moveLeaf(userNode.id)

                val objectNode = Nodes.child(
                    parent = userNode,
                    role = Role.ASSISTANT,
                    content = "",
                    now = System.currentTimeMillis(),
                    metadata = Object3dNodeMeta.metadata(relativePath, format.name, Object3dSource.IMPORTED, null, null),
                )
                repository.insert(objectNode)
                moveLeaf(objectNode.id)
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, "The 3D file couldn't be opened."))
            }
        }
    }

    /** Every image turn across all conversations — the §6 "browse images" filter. */
    val imageNodes: StateFlow<List<MessageNode>> =
        repository.observeTree()
            .map { Conversations.imageNodes(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Model-as-aggregator convergence (§4b, a mode). The on-thesis default is
     * human-as-aggregator — the user simply picks a voice (branchFrom) — so this
     * is an explicit, optional action.
     */
    fun autoMergeCouncil() {
        if (transient.value.genPhase != GenPhase.IDLE) return
        val spec = activeModelId.value?.let { registry.byId(it) } ?: return
        val engine = engines.engineFor(spec) ?: return
        viewModelScope.launch {
            val tree = repository.tree()
            val leaf = activeLeafId.value ?: return@launch
            val userNode = tree.node(leaf) ?: return@launch
            if (userNode.role != Role.USER) return@launch
            val kids = tree.childrenOf(userNode.id).filter { it.metadata.containsKey("agent") }
            if (kids.isEmpty()) return@launch
            if (limitReached(spec)) { sayLimitReached(); return@launch }
            startGenerationService()
            stopRequested = false
            val sb = StringBuilder()
            var asked = ""
            var cut: String? = null
            val startedAt = System.currentTimeMillis()
            try {
                transient.value = transient.value.copy(genPhase = GenPhase.LOADING)
                engine.loadModel(spec.modelPath ?: "(dev)", spec.contextWindow)
                val answers = kids.map { (it.metadata["agent"] ?: "voice") to it.content }
                val now = System.currentTimeMillis()
                val msgs = listOf(
                    MessageNode("agg-sys", null, Role.SYSTEM, Council.aggregatorSystemPrompt(), createdAt = now),
                    MessageNode("agg-usr", "agg-sys", Role.USER, Council.aggregatorUserPrompt(userNode.content, answers), createdAt = now + 1),
                )
                asked = msgs.joinToString("\n") { it.content }
                transient.value = transient.value.copy(genPhase = GenPhase.GENERATING)
                collectCancellable {
                    engine.generate(msgs, SamplingParams()).collect { sb.append(it.text); it.cut?.let { why -> cut = why } }
                }
                if (sb.isBlank() && !stopRequested) throw IllegalStateException(cut ?: NO_ANSWER)
                val bill = billOf(spec, engine, asked, sb.toString())
                if (sb.isBlank()) {
                    recordBill(spec, bill, rootIdFor(userNode.id), java.util.UUID.randomUUID().toString(), now)
                    transient.value = transient.value.copy(genPhase = GenPhase.IDLE)
                    return@launch
                }
                val node = Nodes.child(
                    parent = userNode, role = Role.ASSISTANT, content = sb.toString().trim(),
                    now = System.currentTimeMillis(), modelId = spec.id,
                    metadata = buildMap {
                        put("aggregator", "model")
                        if (stopRequested) put("stopped", "true") else cut?.let { putAll(CutShort.brokeOff(it)) }
                        putAll(bill?.metadata.orEmpty())
                    },
                )
                repository.insert(node)
                recordBill(spec, bill, rootIdFor(node.id), node.id, now)
                moveLeaf(node.id) // continue from the convergence
                // THREAD_TOPOLOGY_PLAN.md WP8: council auto-merge acceptance is one of the four
                // unified "choose for me" surfaces (owner decision 2) — record it the same way
                // chooseForMe records MODEL_PICK_BRANCH, with the individual voices as alternatives.
                delegationRecorder.record(
                    kind = dev.fonebrew.domain.thread.DelegationKind.COUNCIL_AUTOMERGE,
                    rootId = rootIdFor(userNode.id),
                    anchorMsgId = userNode.id,
                    chosenRef = node.id,
                    alternatives = kids.map { it.id },
                )
                transient.value = transient.value.copy(genPhase = GenPhase.IDLE)
            } catch (t: Throwable) {
                val why = freeRefusal(spec, t) ?: Trouble.of(t, "The answers couldn't be merged. Try again.")
                val bill = if (asked.isNotEmpty()) billOf(spec, engine, asked, sb.toString()) else null
                val kept = if (sb.isBlank() || !viewModelScope.isActive) null else runCatching {
                    Nodes.child(
                        parent = userNode, role = Role.ASSISTANT, content = sb.toString().trim(), now = System.currentTimeMillis(), modelId = spec.id,
                        metadata = mapOf("aggregator" to "model") + CutShort.brokeOff(why) + bill?.metadata.orEmpty(),
                    ).also { repository.insert(it) }
                }.getOrNull()
                recordBill(spec, bill, rootIdFor(userNode.id), kept?.id ?: java.util.UUID.randomUUID().toString(), startedAt, broke = true)
                if (kept != null) moveLeaf(kept.id)
                transient.value = transient.value.copy(genPhase = GenPhase.IDLE, error = why.takeIf { kept == null })
            } finally {
                stopGenerationService()
            }
        }
    }

    override fun onCleared() {
        // App task removed: don't leave a dangling foreground service.
        stopGenerationService()
        // Whatever this chat was generating died with its scope; the widgets must not say otherwise.
        generationStatus?.chatGone()
    }

    /**
     * On-demand prompt rewrite (handoff §6b): ask the active model to improve the
     * draft prompt. Runs over ephemeral (non-persisted) messages; the result is a
     * suggestion the user can accept or dismiss — never auto-applied.
     */
    fun refinePrompt(text: String) {
        val draft = text.trim()
        if (draft.isEmpty() || transient.value.rewriting || transient.value.genPhase != GenPhase.IDLE) return
        val spec = activeModelId.value?.let { registry.byId(it) } ?: return
        val engine = engines.engineFor(spec) ?: return
        viewModelScope.launch {
            if (limitReached(spec)) { sayLimitReached(); return@launch }
            transient.value = transient.value.copy(rewriting = true, promptSuggestion = null, error = null)
            val now = System.currentTimeMillis()
            val sb = StringBuilder()
            var asked = ""
            try {
                engine.loadModel(spec.modelPath ?: "(dev)", spec.contextWindow)
                val msgs = listOf(
                    MessageNode("rw-sys", null, Role.SYSTEM, REWRITE_SYSTEM, createdAt = now),
                    MessageNode("rw-usr", "rw-sys", Role.USER, "Rewrite this prompt:\n\n$draft", createdAt = now + 1),
                )
                asked = msgs.joinToString("\n") { it.content }
                engine.generate(msgs, SamplingParams()).collect { sb.append(it.text) }
                val said = Thinking.answer(sb.toString()).trim().ifEmpty { throw IllegalStateException(NO_ANSWER) }
                transient.value = transient.value.copy(rewriting = false, promptSuggestion = said)
            } catch (e: Throwable) {
                transient.value = transient.value.copy(rewriting = false, error = Trouble.of(e, "The message couldn't be reworded. Try again."))
            } finally {
                // However it ended, a cloud model is paid for what it had said.
                if (asked.isNotEmpty()) withContext(kotlinx.coroutines.NonCancellable) {
                    recordBill(spec, billOf(spec, engine, asked, sb.toString()), activeLeafId.value?.let { rootIdFor(it) } ?: REWORDING, java.util.UUID.randomUUID().toString(), now)
                }
            }
        }
    }

    fun clearSuggestion() {
        transient.value = transient.value.copy(promptSuggestion = null)
    }

    /**
     * A second try that came to nothing leaves the chat at its question. Then it goes back to [was], where the first
     * answer is, and the reason stands under it. An object that is still being made is waited for at the question.
     */
    private fun backToAnswer(question: MessageNode, was: String?) {
        if (was == null || was == question.id || activeLeafId.value != question.id || question.id in object3dProviders.waiting.value) return
        moveLeaf(was)
        recomputeStatusAsync()
    }

    /** From a question that was answered already to its newest answer. */
    fun showAnswer() { activeLeafId.value?.let { id -> viewModelScope.launch { repository.tree().descendToLeaf(id)?.let { moveLeaf(it) }; recomputeStatusAsync() } } }

    /** Ask again for the reply [assistantId] gave. The first answer stays, as an alternative beside it. */
    fun tryAgain(assistantId: String) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        viewModelScope.launch {
            val answer = repository.node(assistantId) ?: return@launch
            val question = answer.parentId?.let { repository.node(it) }?.takeIf { it.role == Role.USER } ?: return@launch
            if (askedOtherwise(question, answer)) return@launch
            // One voice of several is asked again itself, as long as it is still among them.
            val voice = answer.metadata["agent"]?.takeIf { answer.metadata.containsKey(Voices.KEY) }
            if (voice != null && transient.value.councilMode && councilVoices().any { it.label == voice }) { sendCouncil(question.content, question, only = voice); return@launch }
            answerAlone(question)
        }
    }

    /** Restore to a touchpoint (handoff §2): make [nodeId] the active leaf. */
    fun branchFrom(nodeId: String) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        moveLeaf(nodeId)
        recomputeStatusAsync()
    }

    /** Move between the alternative continuations at a branch point. */
    fun switchAlternative(branchNodeId: String, direction: Int) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        viewModelScope.launch {
            val tree = repository.tree()
            val children = tree.childrenOf(branchNodeId)
            if (children.size < 2) return@launch
            val leaf = activeLeafId.value ?: return@launch
            val path = tree.pathToRoot(leaf).map { it.id }
            val branchIndex = path.indexOf(branchNodeId)
            val currentChildId = path.getOrNull(branchIndex + 1)
            val currentIndex = children.indexOfFirst { it.id == currentChildId }.coerceAtLeast(0)
            val nextIndex = (currentIndex + direction).mod(children.size)
            moveLeaf(tree.descendToLeaf(children[nextIndex].id))
            recomputeStatusAsync()
        }
    }

    /**
     * THREAD_TOPOLOGY_PLAN.md WP8: "Choose for me" beside the pager row — owner decision 2's one
     * genuinely *new* "choose for me" surface (model-picks-at-branch-point; the other three reuse
     * existing council/gateway/default machinery). Asks the active model to pick one of
     * [branchNodeId]'s alternatives via [dev.fonebrew.domain.thread.DelegationPrompts], commits to
     * that alternative's tip the same way [branchFrom] does, and records a
     * [dev.fonebrew.domain.thread.DelegationKind.MODEL_PICK_BRANCH] delegation. An unparseable model
     * reply moves nothing and records nothing — see [dev.fonebrew.domain.thread.DelegationPrompts.parseChoice]'s
     * KDoc on why a failed parse is never silently treated as "picked the first one."
     */
    fun chooseForMe(branchNodeId: String) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        val spec = activeModelId.value?.let { registry.byId(it) } ?: return
        val engine = engines.engineFor(spec) ?: return
        viewModelScope.launch {
            val tree = repository.tree()
            val leaf = activeLeafId.value
            val activeChildId = leaf?.let { l ->
                val path = tree.pathToRoot(l)
                val idx = path.indexOfFirst { it.id == branchNodeId }
                if (idx < 0) null else path.getOrNull(idx + 1)?.id
            }
            val compare = dev.fonebrew.domain.tree.SiblingCompares.build(tree, branchNodeId, activeChildId)
            if (compare.alternatives.size < 2) return@launch
            if (limitReached(spec)) { sayLimitReached(); return@launch }
            startGenerationService()
            stopRequested = false
            val now = System.currentTimeMillis()
            val sb = StringBuilder()
            var asked = ""
            try {
                transient.value = transient.value.copy(genPhase = GenPhase.LOADING)
                engine.loadModel(spec.modelPath ?: "(dev)", spec.contextWindow)
                val objective = tree.node(branchNodeId)?.content.orEmpty()
                val msgs = listOf(
                    MessageNode(
                        "cfm-sys", null, Role.SYSTEM,
                        dev.fonebrew.domain.thread.DelegationPrompts.chooseSystemPrompt(), createdAt = now,
                    ),
                    MessageNode(
                        "cfm-usr", "cfm-sys", Role.USER,
                        dev.fonebrew.domain.thread.DelegationPrompts.chooseUserPrompt(objective, compare.alternatives.map { it.preview }),
                        createdAt = now + 1,
                    ),
                )
                transient.value = transient.value.copy(genPhase = GenPhase.GENERATING)
                asked = msgs.joinToString("\n") { it.content }
                collectCancellable {
                    engine.generate(msgs, SamplingParams()).collect { sb.append(it.text) }
                }
                val idx = dev.fonebrew.domain.thread.DelegationPrompts.parseChoice(Thinking.answer(sb.toString()), compare.alternatives.size)
                if (idx == null) {
                    transient.value = transient.value.copy(genPhase = GenPhase.IDLE, error = "The model didn't say clearly which one it picks. Choose one yourself, or try again.")
                    return@launch
                }
                val chosen = compare.alternatives[idx]
                val rootId = rootIdFor(branchNodeId)
                val alternatives = compare.alternatives.filterIndexed { i, _ -> i != idx }.map { it.childId }
                moveLeaf(chosen.leafId)
                delegationRecorder.record(
                    kind = dev.fonebrew.domain.thread.DelegationKind.MODEL_PICK_BRANCH,
                    rootId = rootId,
                    anchorMsgId = branchNodeId,
                    chosenRef = chosen.childId,
                    alternatives = alternatives,
                    now = System.currentTimeMillis(),
                )
                transient.value = transient.value.copy(genPhase = GenPhase.IDLE)
                recomputeStatusAsync()
            } catch (t: Throwable) {
                transient.value = transient.value.copy(genPhase = GenPhase.IDLE, error = Trouble.of(t, "The model couldn't choose. Choose one yourself, or try again."))
            } finally {
                if (asked.isNotEmpty()) withContext(kotlinx.coroutines.NonCancellable) {
                    recordBill(spec, billOf(spec, engine, asked, sb.toString()), rootIdFor(branchNodeId), java.util.UUID.randomUUID().toString(), now)
                }
                stopGenerationService()
            }
        }
    }

    // ---- The Conversation Instrument (STUDIO_UX_SPEC.md §4-5) --------------------------------

    val verdicts: StateFlow<Map<String, dev.fonebrew.domain.curation.Verdict>> = curationStore.verdicts
        .map { list -> list.associateBy { it.msgId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val messageBookmarks: StateFlow<Map<String, List<dev.fonebrew.domain.curation.MessageBookmark>>> = curationStore.bookmarks
        .map { list -> list.groupBy { it.ref.msgId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val versionsByTip: StateFlow<Map<String, dev.fonebrew.domain.curation.Version>> = curationStore.versions
        .map { list -> list.associateBy { it.branchTipMsgId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The versions a person named anywhere in the open chat, newest first. */
    suspend fun namedVersions(): List<dev.fonebrew.ui.chat.NamedVersion> {
        val root = uiState.value.steps.firstOrNull()?.node?.id ?: return emptyList()
        val tree = repository.tree()
        val onPath = uiState.value.steps.map { it.node.id }.toSet()
        return curationStore.versions.first().sortedByDescending { it.at }.mapNotNull { v ->
            val path = tree.pathToRoot(v.branchTipMsgId)
            val tip = path.lastOrNull()?.takeIf { path.first().id == root } ?: return@mapNotNull null
            dev.fonebrew.ui.chat.NamedVersion(tip.id, v.name, v.at, tip.content, tip.id in onPath)
        }
    }

    val compactionDirectives: StateFlow<Map<String, dev.fonebrew.domain.curation.CompactionDirective>> = curationStore.directives
        .map { list -> list.associateBy { it.msgId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Verdict-drag / chevron action: sets or replaces the verdict on [msgId] (annotation only — never moves, files, or archives the message; see the curation data-model KDoc for the patent-design-around this is deliberately shaped around). */
    /** A mark on a message, and the like: when it can't be kept that is said, and nothing else ends. */
    private fun small(work: suspend CoroutineScope.() -> Unit) = viewModelScope.launch {
        try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { transient.value = transient.value.copy(error = Trouble.of(e, "That couldn't be kept. Try again.")) }
    }

    fun setVerdict(msgId: String, grade: Int) {
        small {
            curationStore.setVerdict(msgId, grade)
            aarsoEventLog.record(
                dev.fonebrew.domain.mirror.AarsoEventKind.VERDICT,
                """{"msgId":"$msgId","grade":$grade}""",
                now = System.currentTimeMillis(),
            )
        }
    }

    fun clearVerdict(msgId: String) {
        small { curationStore.clearVerdict(msgId) }
    }

    /** Double-tap: pin the whole message, or un-pin if it's already pinned. */
    fun toggleMessageBookmark(msgId: String, kind: dev.fonebrew.domain.curation.BookmarkKind = dev.fonebrew.domain.curation.BookmarkKind.REFERENCE) {
        small {
            val result = curationStore.toggleMessageBookmark(msgId, kind)
            if (result != null) {
                aarsoEventLog.record(
                    dev.fonebrew.domain.mirror.AarsoEventKind.BOOKMARK,
                    """{"msgId":"$msgId","kind":"${kind.name}"}""",
                    now = System.currentTimeMillis(),
                )
            }
        }
    }

    /** Double-tap on a code block: pin that block specifically. */
    fun toggleBlockBookmark(msgId: String, blockIndex: Int) {
        small { curationStore.toggleBlockBookmark(msgId, blockIndex) }
    }

    /** Curation sheet: "Mark branch as Version." */
    fun markVersion(branchTipMsgId: String, name: String, note: String? = null) {
        small {
            curationStore.markVersion(branchTipMsgId, name, note)
            aarsoEventLog.record(
                dev.fonebrew.domain.mirror.AarsoEventKind.VERSION,
                """{"branchTipMsgId":"$branchTipMsgId","name":${org.json.JSONObject.quote(name)}}""",
                now = System.currentTimeMillis(),
            )
        }
    }

    /** Curation sheet's fidelity dial: an explicit user choice, so it always wins outright — mustInclude preserves whatever was already set. */
    fun setCompactionDirective(msgId: String, mustInclude: Boolean, fidelity: dev.fonebrew.domain.curation.Fidelity) {
        small { curationStore.setDirective(msgId, mustInclude, fidelity) }
    }

    fun clearCompactionDirective(msgId: String) {
        small { curationStore.clearDirective(msgId) }
    }

    /**
     * Curation sheet's Must-include toggle, kept deliberately independent of the fidelity dial
     * (per [dev.fonebrew.domain.curation.CompactionDirective]'s own contract). Bug fixed here: a
     * naive implementation that hardcodes a fallback fidelity (e.g. F1) when no directive exists
     * yet would *silently downgrade* a message that currently auto-resolves higher — e.g. a
     * +2-verdict message auto-floors to F3 with no directive at all; flipping Must-include must
     * not be the thing that knocks it down to F1. Instead, when no directive exists, this first
     * resolves what the fidelity *would already be* under the deterministic contract (same
     * inputs [dev.fonebrew.domain.curation.CompactionEngine] would use) and preserves exactly that.
     */
    fun toggleMustInclude(msgId: String) {
        small {
            val current = curationStore.directiveFor(msgId)
            val fidelity = current?.fidelity ?: resolveCurrentFidelity(msgId)
            curationStore.setDirective(msgId, mustInclude = current?.mustInclude != true, fidelity = fidelity)
        }
    }

    /** What [dev.fonebrew.domain.curation.CompactionContract] would resolve [msgId] to right now, absent any directive — i.e. its default fidelity under its current verdict/bookmark/version-spine signals. */
    private suspend fun resolveCurrentFidelity(msgId: String): dev.fonebrew.domain.curation.Fidelity {
        val verdict = curationStore.verdictFor(msgId)
        val bookmarked = curationStore.bookmarksFor(msgId).isNotEmpty()
        val versions = curationStore.versions.first()
        val spineIds = runCatching { dev.fonebrew.domain.curation.VersionSpines.computeIds(repository.tree(), versions) }
            .getOrDefault(emptySet())
        return dev.fonebrew.domain.curation.CompactionContract.resolve(
            msgId = msgId,
            directive = null,
            verdict = verdict,
            isBookmarked = bookmarked,
            isOnVersionSpine = msgId in spineIds,
        ).fidelity
    }

    // ---- Thread topology (THREAD_TOPOLOGY_PLAN.md WP1) --------------------------------------

    val threadMarkers: StateFlow<Map<String, List<dev.fonebrew.domain.thread.ThreadMarker>>> = threadMarkerStore.markers
        .map { list -> list.filter { it.anchorMsgId != null }.groupBy { it.anchorMsgId!! } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val delegations: StateFlow<Map<String, List<dev.fonebrew.domain.thread.DelegationEvent>>> = delegationStore.delegations
        .map { list -> list.filter { it.anchorMsgId != null }.groupBy { it.anchorMsgId!! } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * THREAD_TOPOLOGY_PLAN.md WP6's "mega-thread": every conversation grouped by
     * [dev.fonebrew.domain.thread.ThreadChains] into Fork/Spawn-connected chains, newest activity
     * first — TreeRoom's "Chain" chip view and ChatsRoom's "spawned from …" chip both read this
     * one flow rather than re-deriving lineage groupings independently. Cross-conversation like
     * [conversations] above it (not scoped to the active root), and combined from the same two
     * already-live flows [conversations] and [threadMarkerStore]'s full marker list — no new
     * store or query.
     */
    val threadChains: StateFlow<List<dev.fonebrew.domain.thread.ThreadChains.Chain>> =
        combine(conversations, threadMarkerStore.markers) { summaries, markers ->
            dev.fonebrew.domain.thread.ThreadChains.build(summaries, markers)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The conversation root [msgId] currently belongs to, or null if [msgId] isn't in the tree (shouldn't happen for a live turn action, but the tree is the source of truth, not a cached assumption). */
    private suspend fun rootIdFor(msgId: String): String? =
        dev.fonebrew.domain.tree.Conversations.rootOf(repository.tree(), msgId)

    /** TurnActionsSheet: "Mark chapter here…" — same shape as [markVersion]: caller supplies the anchor + a name, the root is resolved from the tree, not passed in. */
    fun markChapter(anchorMsgId: String, label: String, note: String? = null) {
        small {
            val rootId = rootIdFor(anchorMsgId) ?: return@small
            val marker = threadMarkerStore.markChapter(rootId, anchorMsgId, label, note)
            aarsoEventLog.record(
                dev.fonebrew.domain.mirror.AarsoEventKind.CHAPTER_MARK,
                """{"markerId":"${marker.id}","anchorMsgId":"$anchorMsgId","label":${org.json.JSONObject.quote(label)}}""",
                now = System.currentTimeMillis(),
            )
        }
    }

    fun renameChapter(marker: dev.fonebrew.domain.thread.ThreadMarker, label: String, note: String? = marker.note) {
        small { threadMarkerStore.renameChapter(marker, label, note) }
    }

    fun removeChapter(marker: dev.fonebrew.domain.thread.ThreadMarker) {
        small { threadMarkerStore.removeChapter(marker) }
    }

    /** TurnActionsSheet: "Start fresh session here" — [anchorMsgId] defaults to the currently active leaf when invoked without one. */
    fun markSessionStart(anchorMsgId: String? = activeLeafId.value) {
        small {
            val anchor = anchorMsgId ?: return@small
            val rootId = rootIdFor(anchor) ?: return@small
            val marker = threadMarkerStore.markSessionStart(rootId, anchor)
            aarsoEventLog.record(
                dev.fonebrew.domain.mirror.AarsoEventKind.SESSION_START,
                """{"markerId":"${marker.id}"}""",
                now = System.currentTimeMillis(),
            )
        }
    }

    // ---- Compaction runs (THREAD_TOPOLOGY_PLAN.md WP3) -------------------------------------

    /** InstrumentsStrip / TurnActionsSheet "Compact conversation…": the preview rows for a run
     *  anchored at [anchorMsgId] (defaults to the active leaf) — nothing is generated or sent to
     *  a model yet, see [dev.fonebrew.domain.curation.CompactionPreviewPresenter]'s own KDoc. */
    private val _compactionPreview = MutableStateFlow<List<dev.fonebrew.domain.curation.CompactionPreviewPresenter.Row>?>(null)
    val compactionPreview: StateFlow<List<dev.fonebrew.domain.curation.CompactionPreviewPresenter.Row>?> = _compactionPreview.asStateFlow()

    /** The anchor a confirmed [runCompaction] call will run against — set alongside
     *  [_compactionPreview] so the sheet's confirm action doesn't need the anchor threaded back
     *  through the UI layer. */
    private var compactionAnchorId: String? = null

    private val _compactionRunning = MutableStateFlow(false)
    val compactionRunning: StateFlow<Boolean> = _compactionRunning.asStateFlow()

    /** A run whose F3 (must-reproduce-exactly) contract was violated — CompactionSheet's
     *  **loud** failure dialog (binding constraint: "a violation fails the run loudly — never
     *  silently"). Nothing was persisted when this is non-null. */
    private val _compactionFailure = MutableStateFlow<List<dev.fonebrew.domain.curation.F3Violation>?>(null)
    val compactionFailure: StateFlow<List<dev.fonebrew.domain.curation.F3Violation>?> = _compactionFailure.asStateFlow()

    /** How many of the messages to shorten are done, and of how many. Null when nothing is being shortened. */
    private val _compactionDone = MutableStateFlow<Pair<Int, Int>?>(null)
    val compactionDone: StateFlow<Pair<Int, Int>?> = _compactionDone.asStateFlow()
    private var compactionJob: Job? = null

    /** Ends a shortening that is under way. Nothing is kept of it, and the chat is as it was. */
    fun stopCompaction() { compactionJob?.cancel() }

    /** The last messages of the chat as it is open now stay word for word, wherever the shortening starts. */
    private suspend fun newestIds(): Set<String> =
        activeLeafId.value?.let { dev.fonebrew.domain.curation.CompactionContract.newestOf(withVoices(repository.path(it))) }.orEmpty()

    fun openCompactionPreview(anchorMsgId: String? = activeLeafId.value) {
        val anchor = anchorMsgId ?: return
        compactionAnchorId = anchor
        viewModelScope.launch {
            val messages = withVoices(repository.path(anchor))
            _compactionPreview.value = dev.fonebrew.domain.curation.CompactionPreviewPresenter.build(
                messages = messages,
                directives = curationStore.directives.first().associateBy { it.msgId },
                verdicts = curationStore.verdicts.first().associateBy { it.msgId },
                bookmarkedIds = curationStore.bookmarks.first().mapTo(mutableSetOf()) { it.ref.msgId },
                versionSpineIds = versionSpineIds(),
                newestIds = newestIds(),
            )
        }
    }

    fun closeCompactionPreview() {
        _compactionPreview.value = null
        compactionAnchorId = null
    }

    fun dismissCompactionFailure() {
        _compactionFailure.value = null
    }

    /** [dev.fonebrew.domain.curation.VersionSpines.computeIds] over the current tree + version set —
     *  shared by the preview and the real run so both resolve fidelity identically. */
    private suspend fun versionSpineIds(): Set<String> {
        val versions = curationStore.versions.first()
        return runCatching { dev.fonebrew.domain.curation.VersionSpines.computeIds(repository.tree(), versions) }
            .getOrDefault(emptySet())
    }

    /**
     * CompactionSheet's confirm action: actually calls the model ([dev.fonebrew.inference.EngineCompactionAgent])
     * for every message the preview resolved to a non-verbatim, non-dropped fate, mechanically
     * verifies F3 survived byte-for-byte, and — only on success — persists the
     * [dev.fonebrew.domain.curation.Receipt] via [receiptStore] and records a
     * [dev.fonebrew.domain.thread.ThreadMarkerKind.COMPACTION_RUN] marker anchored at [anchorMsgId]
     * so [effectivePromptPath] picks it up on the next turn. A [dev.fonebrew.domain.curation.CompactionRunResult.Failure]
     * saves nothing — the loud dialog is the only effect.
     */
    fun runCompaction(anchorMsgId: String? = compactionAnchorId) {
        if (_compactionRunning.value) return
        val anchor = anchorMsgId ?: return
        val spec = activeModelId.value?.let { registry.byId(it) }
        val engine = spec?.let { engines.engineFor(it) }
        if (spec == null || engine == null) { transient.value = transient.value.copy(error = "Shortening needs a model to write the short versions. Get one, or pick one, and try again."); return }
        val toDo = _compactionPreview.value.orEmpty().count { it.fate != dev.fonebrew.domain.curation.MessageFate.KEPT_VERBATIM && it.fate != dev.fonebrew.domain.curation.MessageFate.DROPPED }
        _compactionRunning.value = true
        compactionJob = viewModelScope.launch {
            if (limitReached(spec)) { sayLimitReached(); return@launch }
            _compactionDone.value = if (toDo > 0) 0 to toDo else null
            startGenerationService()
            try {
                val rootId = rootIdFor(anchor) ?: return@launch
                val messages = withVoices(repository.path(anchor))
                val now = System.currentTimeMillis()
                engine.loadModel(spec.modelPath ?: "(dev)", spec.contextWindow)
                val result = dev.fonebrew.domain.curation.CompactionEngine.run(
                    messages = messages,
                    directives = curationStore.directives.first().associateBy { it.msgId },
                    verdicts = curationStore.verdicts.first().associateBy { it.msgId },
                    bookmarkedIds = curationStore.bookmarks.first().mapTo(mutableSetOf()) { it.ref.msgId },
                    versionSpineIds = versionSpineIds(),
                    agent = dev.fonebrew.inference.EngineCompactionAgent(engine, spec.contextWindow) { asked, said ->
                        recordBill(spec, billOf(spec, engine, asked, said), rootId, java.util.UUID.randomUUID().toString(), now)
                        if (limitReached(spec)) error("This chat has used what you allowed it, so shortening stopped and nothing was changed.")
                        _compactionDone.value = _compactionDone.value?.let { (n, of) -> n + 1 to of }
                    },
                    now = now,
                    newestIds = newestIds(),
                )
                when (result) {
                    is dev.fonebrew.domain.curation.CompactionRunResult.Failure -> {
                        _compactionFailure.value = result.violations
                    }
                    is dev.fonebrew.domain.curation.CompactionRunResult.Success -> {
                        val envelope = dev.fonebrew.contracts.common.ContractEnvelope(
                            schemaVersion = "1.0.0",
                            objectId = java.util.UUID.randomUUID().toString(),
                            createdAtUtc = java.time.Instant.ofEpochMilli(now),
                            producer = dev.fonebrew.contracts.common.ProducerRef(name = "core-engine", version = "1.0.0"),
                            payload = result.receipt,
                        )
                        val objectId = receiptStore.append(
                            "compaction-run",
                            envelope,
                            dev.fonebrew.domain.curation.CompactionReceiptCodec::encodeReceipt,
                        )
                        threadMarkerStore.markCompactionRun(rootId, anchor, objectId, now)
                        aarsoEventLog.record(
                            dev.fonebrew.domain.mirror.AarsoEventKind.COMPACTION_RUN,
                            """{"anchorMsgId":"$anchor","receiptObjectId":"$objectId","entries":${result.receipt.entries.size}}""",
                            now = now,
                        )
                        _compactionPreview.value = null
                        compactionAnchorId = null
                        recomputeStatusAsync(spec)
                    }
                }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, "The chat couldn't be shortened, and nothing was changed. Try again."))
            } finally {
                stopGenerationService()
            }
        }.also { it.invokeOnCompletion { _compactionRunning.value = false; _compactionDone.value = null } }
    }

    /**
     * THREAD_TOPOLOGY_PLAN.md WP3's "prompt truncation above newest boundary node": if a
     * [dev.fonebrew.domain.thread.ThreadMarkerKind.COMPACTION_RUN] marker applies to [fullPath],
     * returns the [dev.fonebrew.domain.curation.CompactionBoundary.effectivePath] built from that
     * run's persisted [dev.fonebrew.domain.curation.Receipt]; otherwise returns [fullPath] unchanged.
     * Fails open (returns [fullPath]) on any lookup/decode problem — a stale or unreadable
     * boundary must never block sending a turn, it just means this turn resends more context than
     * strictly necessary.
     */
    private suspend fun effectivePromptPath(onPath: List<MessageNode>): List<MessageNode> {
        val fullPath = withVoices(onPath)
        val rootId = fullPath.firstOrNull()?.id ?: return fullPath
        val markers = runCatching { threadMarkerStore.forRoot(rootId) }.getOrDefault(emptyList())
        val pathIds = fullPath.map { it.id }
        val boundaryAnchorId = dev.fonebrew.domain.curation.CompactionBoundary.newestBoundaryAnchorId(markers, pathIds)
            ?: return fullPath
        val marker = markers
            .filter { it.kind == dev.fonebrew.domain.thread.ThreadMarkerKind.COMPACTION_RUN && it.anchorMsgId == boundaryAnchorId }
            .maxByOrNull { it.at }
            ?: return fullPath
        val objectId = marker.payloadJson
            ?.let { runCatching { org.json.JSONObject(it).optString("receiptObjectId") }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
            ?: return fullPath
        val receipt = loadReceipt(objectId) ?: return fullPath
        val copied = dev.fonebrew.domain.curation.CopiedRun.idsIn(marker.payloadJson)
        return dev.fonebrew.domain.curation.CompactionBoundary.effectivePath(fullPath, boundaryAnchorId, if (copied.isEmpty()) receipt.entries else receipt.entries.map { e -> e.copy(msgId = copied[e.msgId] ?: e.msgId) })
    }

    /** [path] with what several voices said along the way, which lies beside it and not on it. */
    private suspend fun withVoices(path: List<MessageNode>): List<MessageNode> =
        if (!Voices.mayBeIn(path)) path else repository.tree().let { t -> Voices.into(path, t::childrenOf) }

    /** A changed set of documents travels on the message that first uses it, so a branch, an export
     *  and a reopened chat all know which documents a turn had. */
    private fun takeDocumentChange(): Map<String, String> {
        val changed = transient.value.documents ?: return emptyMap()
        transient.value = transient.value.copy(documents = null)
        return mapOf(DocMetadata.DOCS_KEY to DocMetadata.encodeRefs(changed))
    }

    private class Grounded(val path: List<MessageNode>, val metadata: Map<String, String> = emptyMap())

    private fun hasPhoto(m: MessageNode) = Attachments.decode(m.metadata[Conversations.ATTACHMENTS_KEY]).isNotEmpty()

    /**
     * Puts the passages that bear on the last message in front of the model, above the message
     * itself. The message in the tree stays as it was written; the reply records what it was given
     * to read. A document that has since been deleted is named in the reply's metadata, never
     * silently skipped.
     */
    private suspend fun ground(written: List<MessageNode>, fullPath: List<MessageNode>, spec: ModelSpec, own: List<DocRef> = emptyList()): Grounded {
        // Every spoken message carries its note each time, so the start of the prompt stays the same
        // from turn to turn and a model on this phone can pick up where it left off.
        val path = written.map { if (it.metadata[Conversations.SPOKEN_KEY] == "true") it.copy(content = it.content + SPOKEN_NOTE) else it }
        val refs = (DocMetadata.current(fullPath.map { it.metadata }) + own).distinctBy { it.id }
        val asked = path.lastOrNull { it.role == Role.USER } ?: return Grounded(path)
        fun List<MessageNode>.told() = if (spec.supportsVision) this else map { if (hasPhoto(it)) it.copy(content = it.forModel() + UNSEEN) else it }
        if (refs.isEmpty()) return Grounded(path.told())
        val found = refs.mapNotNull { ref -> documents?.search(ref.id) }
        val missing = refs.filter { ref -> found.none { it.docId == ref.id } }
        // "And the second one?" means nothing by itself, so a short message is read with the one before.
        val before = path.filter { it.role == Role.USER && it.id != asked.id }.lastOrNull()
        val question = asked.content.removeSuffix(SPOKEN_NOTE)
        val query = if (question.length < 40 && before != null) "$question ${before.content.removeSuffix(SPOKEN_NOTE)}" else question
        val used = path.sumOf { roughTokens(it.content) }
        val passages = DocSearch.select(found, query, Grounding.budget(spec.contextWindow, used))
        val meta = buildMap {
            if (passages.isNotEmpty()) put(DocMetadata.PLACES_KEY, DocMetadata.encodePlaces(Grounding.places(passages)))
            if (missing.isNotEmpty()) put(DocMetadata.MISSING_KEY, DocMetadata.encodeRefs(missing))
        }
        return Grounded(path.map { if (it.id == asked.id) it.copy(content = Grounding.prompt(it.content, passages)) else it }.told(), meta)
    }

    private suspend fun loadReceipt(objectId: String): dev.fonebrew.domain.curation.Receipt? {
        val row = receiptStore.forObjectId(objectId).first().lastOrNull() ?: return null
        return runCatching {
            dev.fonebrew.domain.contracts.EnvelopeCodec.decode(row.second, dev.fonebrew.domain.curation.CompactionReceiptCodec::decodeReceipt).payload
        }.getOrNull()
    }

    // ---- Fork / Spawn / lineage + compare (THREAD_TOPOLOGY_PLAN.md WP2) --------------------

    /**
     * Radial-menu / TurnActionsSheet "Fork from here": a full-fidelity, independent copy of the
     * conversation up to [nodeId] (see [dev.fonebrew.domain.tree.TreeFork]'s own KDoc for exactly
     * which nodes get copied and why) — lands the active leaf on the new conversation's tip.
     * Records the lineage receipt twice, the same "write-only log + queryable store" split every
     * other thread-topology writer here uses: an inert [dev.fonebrew.domain.mirror.AarsoEventKind.FORK_CREATED]
     * log line (Issue #2 — write-only, never read back) and a queryable
     * [dev.fonebrew.domain.thread.ThreadMarkerKind.LINEAGE_SRC] marker the Conversations/Tree rooms
     * can read to show "forked from …" (a later WP's surface; this WP only writes the marker).
     */
    fun forkFrom(nodeId: String) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        viewModelScope.launch {
            val srcRootId = rootIdFor(nodeId) ?: return@launch
            val now = System.currentTimeMillis()
            val result = runCatching {
                dev.fonebrew.domain.tree.TreeFork.copySubtree(repository.tree(), nodeId, srcRootId, now).also { r ->
                    repository.insertAll(r.nodes)
                    // Where the chat was shortened, its copy is as well.
                    threadMarkerStore.copyCompactions(srcRootId, r.newRootId, r.idMap)
                }
            }.getOrElse {
                transient.value = transient.value.copy(error = Trouble.of(it, "The copy of this chat couldn't be made. Try again."))
                return@launch
            }
            moveLeaf(result.idMap.getValue(nodeId))
            // The copy is there. Where it came from is only noted.
            runCatching {
                threadMarkerStore.markLineageSource(
                    newRootId = result.newRootId,
                    srcRootId = srcRootId,
                    srcNodeId = nodeId,
                    lineageKind = dev.fonebrew.domain.tree.TreeFork.LineageKind.FORK,
                    now = now,
                )
                recordLineageEvent(dev.fonebrew.domain.thread.ThreadEventKind.FORK_CREATED, srcRootId, nodeId, result.newRootId, now)
            }
            recomputeStatusAsync()
        }
    }

    /**
     * Radial-menu / TurnActionsSheet "Spawn from here": a lightweight independent conversation
     * anchored by a single [dev.fonebrew.domain.bridge.SpawnBridge] bridge node — condensed carry-
     * forward rather than [forkFrom]'s full copy. The bridge's prose (the node's actual, model-fed
     * content) reuses [summarizeActivePath]'s pattern generalized to [nodeId]; its structural
     * display payload ([dev.fonebrew.domain.bridge.BridgeCodec]) is what
     * [dev.fonebrew.ui.components.SummaryNodeCard] mounts.
     */
    fun spawnFrom(nodeId: String) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        viewModelScope.launch {
            val srcRootId = rootIdFor(nodeId) ?: return@launch
            val ancestors = repository.tree().pathToRoot(nodeId)
            if (ancestors.isEmpty()) return@launch
            val now = System.currentTimeMillis()
            try {
                val prose = summarizeInView(nodeId) ?: return@launch
                val spec = activeModelId.value?.let { registry.byId(it) }
                val srcExcerpt = ancestors.lastOrNull { it.content.isNotBlank() }?.content.orEmpty()
                val spawnBridge = dev.fonebrew.domain.bridge.SpawnBridges.build(
                    srcRootId = srcRootId,
                    srcNodeId = nodeId,
                    srcExcerpt = srcExcerpt,
                    priorTurns = priorTurnsOf(ancestors),
                    authorModel = spec?.id,
                    authorProvenance = provenanceFor(spec),
                )
                val rootNode = Nodes.child(
                    parent = null,
                    role = Role.SYSTEM,
                    content = prose,
                    now = now,
                    metadata = mapOf(
                        dev.fonebrew.domain.tree.TreeFork.LINEAGE_KIND_KEY to dev.fonebrew.domain.tree.TreeFork.LineageKind.SPAWN.name,
                        Voices.SWITCH to currentInteractionMode().name,
                        dev.fonebrew.domain.tree.TreeFork.LINEAGE_SRC_ROOT_KEY to srcRootId,
                        dev.fonebrew.domain.tree.TreeFork.LINEAGE_SRC_NODE_KEY to nodeId,
                        dev.fonebrew.domain.tree.TreeFork.LINEAGE_AT_KEY to now.toString(),
                        dev.fonebrew.domain.bridge.BridgeCodec.BRIDGE_KEY to "spawn",
                        dev.fonebrew.domain.bridge.BridgeCodec.BRIDGE_PAYLOAD_KEY to dev.fonebrew.domain.bridge.BridgeCodec.encode(spawnBridge.summary),
                    ),
                )
                repository.insert(rootNode)
                moveLeaf(rootNode.id)
                threadMarkerStore.markLineageSource(
                    newRootId = rootNode.id,
                    srcRootId = srcRootId,
                    srcNodeId = nodeId,
                    lineageKind = dev.fonebrew.domain.tree.TreeFork.LineageKind.SPAWN,
                    now = now,
                )
                recordLineageEvent(dev.fonebrew.domain.thread.ThreadEventKind.SPAWN_CREATED, srcRootId, nodeId, rootNode.id, now)
                recomputeStatusAsync()
            } catch (t: Throwable) {
                transient.value = transient.value.copy(error = Trouble.of(t, "The new chat couldn't be started. Try again."))
            }
        }
    }

    /** Shared FORK_CREATED/SPAWN_CREATED writer for [forkFrom]/[spawnFrom] — the append-only,
     *  write-only event log (Issue #2: nothing here reads it back), encoded via
     *  [dev.fonebrew.domain.thread.ThreadCodec] so the payload matches `schemas/thread/thread-event.schema.json`
     *  field-for-field rather than a hand-rolled JSON string. */
    private suspend fun recordLineageEvent(
        kind: dev.fonebrew.domain.thread.ThreadEventKind,
        srcRootId: String,
        srcNodeId: String,
        newRootId: String,
        now: Long,
    ) {
        val event = dev.fonebrew.domain.thread.ThreadEvent(
            eventId = java.util.UUID.randomUUID().toString(),
            kind = kind,
            occurredAtUtc = java.time.Instant.ofEpochMilli(now),
            rootId = newRootId,
            anchorMsgId = srcNodeId,
            srcRootId = srcRootId,
            srcNodeId = srcNodeId,
            newRootId = newRootId,
        )
        val eventKind = if (kind == dev.fonebrew.domain.thread.ThreadEventKind.FORK_CREATED) {
            dev.fonebrew.domain.mirror.AarsoEventKind.FORK_CREATED
        } else {
            dev.fonebrew.domain.mirror.AarsoEventKind.SPAWN_CREATED
        }
        aarsoEventLog.record(eventKind, dev.fonebrew.domain.thread.ThreadCodec.encodeThreadEvent(event).toString(), now = now)
    }

    /** "Compare alternatives" on the pager row: the sheet's data for the branch point [branchNodeId]. */
    private val _compareSheet = MutableStateFlow<dev.fonebrew.domain.tree.SiblingCompares.Compare?>(null)
    val compareSheet: StateFlow<dev.fonebrew.domain.tree.SiblingCompares.Compare?> = _compareSheet.asStateFlow()

    fun openCompare(branchNodeId: String) {
        viewModelScope.launch {
            val tree = repository.tree()
            val leaf = activeLeafId.value
            val activeChildId = leaf?.let { l ->
                val path = tree.pathToRoot(l)
                val idx = path.indexOfFirst { it.id == branchNodeId }
                if (idx < 0) null else path.getOrNull(idx + 1)?.id
            }
            _compareSheet.value = dev.fonebrew.domain.tree.SiblingCompares.build(tree, branchNodeId, activeChildId)
        }
    }

    val branchNotes: StateFlow<Map<String, dev.fonebrew.domain.tree.BranchNote>> = branchNoteStore?.notes ?: MutableStateFlow(emptyMap())
    private val _summingUp = MutableStateFlow<Set<String>>(emptySet())
    val summingUp: StateFlow<Set<String>> = _summingUp.asStateFlow()

    /** A line or two on what a branch came to, by a model on this phone, or its own last words when there is none. */
    fun sumUpBranch(alt: dev.fonebrew.domain.tree.SiblingCompares.Alternative) {
        val store = branchNoteStore ?: return
        if (alt.childId in _summingUp.value) return
        _summingUp.value += alt.childId
        viewModelScope.launch {
            try {
                val tree = repository.tree()
                val branch = dev.fonebrew.domain.tree.BranchNotes.segment(tree, alt.childId, alt.leafId)
                val asked = tree.node(alt.childId)?.parentId?.let { tree.node(it) }?.content
                val note = writer?.write(dev.fonebrew.domain.tree.BranchNotes.question(asked, branch), maxTokens = 90)
                    ?.let { dev.fonebrew.domain.tree.BranchNote(it.text, alt.leafId, it.by) }
                    ?: dev.fonebrew.domain.tree.BranchNotes.lastWords(branch, alt.leafId)
                note?.let { store.set(alt.childId, it) }
            } finally { _summingUp.value -= alt.childId }
        }
    }

    fun closeCompare() {
        _compareSheet.value = null
    }

    /**
     * Curation sheet: "Rewind from here." Ghosts the branch that was active (if any existed
     * below [nodeId]) and moves the active leaf to [nodeId] — the same primitive [branchFrom]
     * uses, plus the ghost annotation (STUDIO_UX_SPEC.md §4.5). Nothing is deleted: the ghosted
     * branch stays fully reachable via the existing alternative-branch (‹ ›) navigation.
     */
    fun rewindFrom(nodeId: String) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        small {
            val tree = repository.tree()
            val currentLeaf = activeLeafId.value
            if (currentLeaf != null) {
                val isDescendant = runCatching { tree.pathToRoot(currentLeaf) }.getOrNull()
                    ?.any { it.id == nodeId } == true
                val now = System.currentTimeMillis()
                val ghost = dev.fonebrew.domain.curation.Rewind.planGhost(
                    currentLeafId = currentLeaf,
                    rewindToId = nodeId,
                    isDescendant = isDescendant,
                    now = now,
                )
                if (ghost != null) {
                    curationStore.recordGhost(ghost)
                    aarsoEventLog.record(
                        dev.fonebrew.domain.mirror.AarsoEventKind.REWIND,
                        """{"ghostedLeaf":"${ghost.branchTipMsgId}","rewindTo":"$nodeId"}""",
                        now = now,
                    )
                }
            }
            moveLeaf(nodeId)
            recomputeStatusAsync()
        }
    }

    /**
     * Switch the model the conversation continues with (handoff §3). Re-renders
     * the path under the new template / tokenizer to re-measure context, and
     * raises the prefill reminder: the KV cache cannot cross models.
     */
    fun switchModel(modelId: String) {
        if (transient.value.genPhase != GenPhase.IDLE) return
        val spec = registry.byId(modelId) ?: return
        setActiveModel(modelId)
        transient.value = transient.value.copy(prefillPending = true)
        recomputeStatusAsync(spec)
    }

    private fun recomputeStatusAsync(spec: ModelSpec? = null) {
        viewModelScope.launch {
            val active = spec ?: activeModelId.value?.let { registry.byId(it) } ?: return@launch
            recomputeStatus(active, activeLeafId.value)
        }
    }

    /** Recompute the per-path instrumentation: token I/O ratio and context fit. */
    private suspend fun recomputeStatus(spec: ModelSpec, leafId: String?) {
        if (leafId == null) {
            transient.value = transient.value.copy(
                context = null, tokenStats = null, instrumentsAssembly = null,
                delegationCounts = dev.fonebrew.domain.thread.DelegationCounts.EMPTY,
            )
            return
        }
        // THREAD_TOPOLOGY_PLAN.md WP3: the instrument reflects what would actually be SENT —
        // route through the newest compaction boundary the same way runTurn does, so "ctx
        // used/window" and the token ratio don't overstate a conversation a compaction run has
        // already shrunk.
        val path = effectivePromptPath(repository.path(leafId))

        // Token I/O ratio from stored counts — independent of the active model. Stored counts
        // are per ORIGINAL msgId, so a message compacted to a shorter GIST/FAITHFUL/TOMBSTONE
        // text still reports its pre-compaction count here (a DROPPED message correctly
        // contributes nothing, since it's absent from `path` entirely) — an honest known gap,
        // not silently wrong: the ratio undercounts how much a compacted-but-kept message
        // actually shrank, never overcounts.
        val counts = path.map { it.role to repository.totalTokens(it.id) }
        val stats = TokenStats.of(counts)

        // Context fit needs an engine to tokenize the templated prompt.
        val engine = engines.engineFor(spec)
        suspend fun fits(of: List<MessageNode>) = engine?.let { checkContext(it.countTokens(ChatTemplates.forId(spec.templateId).render(of.map { m -> m.copy(content = m.forModel()) })), spec.contextWindow) }
        var context = fits(path)
        val newest = path.takeLast(dev.fonebrew.domain.curation.CompactionContract.NEWEST_KEPT)
        // The last answer ended because this model's window was full, so there is no room for another, though the count may say it just fits.
        val full = path.lastOrNull()?.takeIf { it.modelId == spec.id }?.metadata?.get(CutShort.WHY_KEY) == CutShort.FULL
        if (full && context != null && context.fits && context.usedTokens > context.window * 9 / 10) context = context.copy(usedTokens = context.window + 1)
        val newestTooLong = context?.fits == false && (newest.size == path.size || fits(newest)?.fits == false)

        // THREAD_TOPOLOGY_PLAN.md WP7: "what does the model see" — wire Doc 03's
        // ContextAssembly floor over the same effective path, for the Instruments panel.
        // One CorpusPiece per turn already on `path` (so it inherits the compaction-boundary
        // routing above); filed under the conversation's assigned project (SessionStore.
        // conversationProjects) or, when unassigned, the conversation's own root id — chat has
        // no cross-project corpus concept yet, so Scope stays pinned to a single bucket (see
        // InstrumentsAssembly's own KDoc). Reuses `counts` above instead of re-querying
        // totalTokens per node.
        val chatId = path.firstOrNull()?.id ?: leafId
        val projectId = session.conversationProjects.value[chatId] ?: chatId
        val turns = path.mapIndexed { index, node ->
            dev.fonebrew.domain.instrument.InstrumentsAssembly.PathTurn(
                nodeId = node.id,
                tokenCount = counts[index].second,
                label = "${node.role.name.lowercase()}: ${node.content.take(60).replace('\n', ' ')}",
            )
        }
        val assembled = dev.fonebrew.domain.instrument.InstrumentsAssembly.assembleConversation(
            turns = turns,
            convId = chatId,
            projectId = projectId,
            budget = dev.fonebrew.domain.scope.ContextAssembly.ContextBudget(total = spec.contextWindow, reserved = 0),
        )

        // THREAD_TOPOLOGY_PLAN.md WP8: correlate this conversation's PENDING delegations against
        // the effective path just computed above, then reflect the up-to-date rollup — same
        // cadence as the rest of the per-path instrumentation (recomputed on every branch/switch/
        // rewind/send, not on a separate poll).
        val delegationCounts = recomputeDelegationOutcomes(chatId, path)

        transient.value = transient.value.copy(
            context = context, newestTooLong = newestTooLong, tokenStats = stats, instrumentsAssembly = assembled,
            delegationCounts = delegationCounts,
        )
    }

    /**
     * THREAD_TOPOLOGY_PLAN.md WP8: resolves [rootId]'s still-PENDING delegations against the
     * current effective [path] via [dev.fonebrew.domain.thread.DelegationOutcomes.correlate], then
     * returns the fresh [dev.fonebrew.domain.thread.DelegationCounts.Counts] for the Instruments
     * panel's descriptive card. Only [dev.fonebrew.domain.thread.DelegationKind.MODEL_PICK_BRANCH]
     * and [dev.fonebrew.domain.thread.DelegationKind.COUNCIL_AUTOMERGE] delegations carry an
     * [dev.fonebrew.domain.thread.DelegationEvent.anchorMsgId] that's a real node in *this*
     * conversation's tree — `GATEWAY_AUTO` (recorded mid-loop-run, not tied to a conversation node
     * — see [dev.fonebrew.domain.loop.RecordingGatewayPolicy]'s KDoc) and any not-yet-produced
     * `AUTO_DEFAULT` stay PENDING here; they're still counted in the totals, just never resolved
     * by this path-based signal. A documented gap, not a silent one.
     */
    private suspend fun recomputeDelegationOutcomes(rootId: String, path: List<MessageNode>): dev.fonebrew.domain.thread.DelegationCounts.Counts {
        val pending = delegationStore.forRoot(rootId).filter { it.outcome == dev.fonebrew.domain.thread.DelegationOutcome.PENDING }
        if (pending.isNotEmpty()) {
            val pathIds = path.map { it.id }
            for (delegation in pending) {
                val chosen = delegation.chosenRef ?: continue
                val branchIdx = delegation.anchorMsgId?.let { pathIds.indexOf(it) } ?: -1
                if (branchIdx < 0) continue // branch point isn't on the active path (or unknown) — can't correlate yet.
                val activeChildId = pathIds.getOrNull(branchIdx + 1)
                val status = if (activeChildId == chosen) {
                    dev.fonebrew.domain.thread.DelegationOutcomes.ChoiceStatus.STILL_ACTIVE
                } else {
                    dev.fonebrew.domain.thread.DelegationOutcomes.ChoiceStatus.SWITCHED_OFF
                }
                // See DelegationOutcomes' KDoc: a PENDING delegation found SWITCHED_OFF has, by
                // construction, not yet crossed the KEPT window while active (an earlier call
                // here would already have resolved it otherwise) — 0 is always within the window.
                val turnsSinceChoice = if (status == dev.fonebrew.domain.thread.DelegationOutcomes.ChoiceStatus.STILL_ACTIVE) {
                    (pathIds.size - 1) - (branchIdx + 1)
                } else {
                    0
                }
                val outcome = dev.fonebrew.domain.thread.DelegationOutcomes.correlate(status, turnsSinceChoice)
                if (outcome != dev.fonebrew.domain.thread.DelegationOutcome.PENDING) {
                    delegationRecorder.resolveOutcome(delegation, outcome)
                }
            }
        }
        return dev.fonebrew.domain.thread.DelegationCounts.summarize(delegationStore.forRoot(rootId))
    }

    // ---- Thread topology (THREAD_TOPOLOGY_PLAN.md WP10 — GraphRoom) -------------------------

    /**
     * A fresh, whole-app [dev.fonebrew.domain.thread.ThreadGraph] snapshot for `ui/graph/GraphRoom.kt`
     * — every conversation, not just the active one, same "cross-conversation like [threadChains]"
     * shape. Calls [dev.fonebrew.domain.thread.ThreadGraphProjector.project] directly rather than
     * going through [threadObserver]: the graph substrate is plain structural re-shape of facts
     * that already exist (its own KDoc — "computes no drift/idiolect number"), not the interpretive
     * "observer" surface owner decision 5 gates behind a toggle; only [observerRemarks] below goes
     * through that gate. [dev.fonebrew.domain.thread.ThreadGraphProjector]'s own KDoc names this
     * exact call as its second caller, alongside [dev.fonebrew.data.ThreadObserver].
     */
    suspend fun loadThreadGraph(): dev.fonebrew.domain.thread.ThreadGraph =
        dev.fonebrew.domain.thread.ThreadGraphProjector.project(
            tree = repository.tree(),
            markers = threadMarkerStore.markers.first(),
            delegations = delegationStore.delegations.first(),
            generatedAtUtc = java.time.Instant.now(),
            // 2026-08-29 audit gap 1 ("decisions invisible"): the projector's own KDoc names this
            // exact call as the one that needs the real list — curationStore.bookmarks is already
            // a constructor dependency of this ViewModel (toggleMessageBookmark/bookmarksFor above).
            bookmarks = curationStore.bookmarks.first(),
        )

    /** Live mirror of [dev.fonebrew.data.SessionStore.observerEnabled] (owner decision 5) — GraphRoom's
     *  observer remark card reads this to decide whether to offer "Show observations" at all. */
    val observerEnabled: StateFlow<Boolean> get() = session.observerEnabled

    /** Live mirror of [dev.fonebrew.data.SessionStore.disclosureTier] — **WP11**: `GraphRoom`'s "Deep
     *  view" entry point reads this (via [dev.fonebrew.domain.disclosure.Disclosure.isRevealed] against
     *  [dev.fonebrew.domain.disclosure.Surface.GRAPH_DEEP]) to decide whether to offer the G6 WebView
     *  room at all, the same "surface + tier" split every other disclosure-gated entry point uses. */
    val disclosureTier: StateFlow<String> get() = session.disclosureTier

    /** Descriptive remarks about the current whole-app graph, or empty while the observer toggle is
     *  off ([threadObserver]'s own "inert by default" contract — see its KDoc). Presented on
     *  request only (a tap in GraphRoom), never pushed, per THREAD_TOPOLOGY_PLAN.md's ObserverScript note. */
    suspend fun observerRemarks(): List<String> = threadObserver.remarks()

    /**
     * TurnActionsSheet's "Convert → Task" row (lane A3's honest missing-list update): promotes
     * one turn into a free-floor task. Title/notes/source-reference are all derived by the pure,
     * tested [dev.fonebrew.domain.tasks.TaskFromTurn] — this method only wires that derivation
     * to [taskStore], the same "presenter decides, store just writes" split every other action on
     * this ViewModel already follows. Incident conversion is **not** offered here — see
     * TurnActionsSheet's own KDoc: it stays a named Studio-side follow-up, never faked as a Task.
     *
     * @return the created [dev.fonebrew.data.entity.TaskEntity] so the caller's confirmation
     * snackbar can offer a "jump straight to *this* task" affordance (the same
     * `highlightTaskId` mechanism `SearchOverlay`'s "open" action already uses on
     * [dev.fonebrew.ui.rooms.ProductRoomFree]) rather than a bare "opened Projects."
     */
    suspend fun convertToTask(nodeId: String, content: String): dev.fonebrew.data.entity.TaskEntity =
        taskStore.createFrom(
            title = dev.fonebrew.domain.tasks.TaskFromTurn.title(content),
            source = dev.fonebrew.domain.tasks.TaskSource.CHAT,
            sourceRef = dev.fonebrew.domain.tasks.TaskFromTurn.sourceRef(nodeId),
            notes = dev.fonebrew.domain.tasks.TaskFromTurn.notes(content, nodeId),
        )

    companion object {
        /** Longest-edge cap for a pending photo attachment before it's stored (W1) — bounds
         *  token cost across providers; Anthropic's high-res tier takes more but at ~3x image
         *  tokens (plan note), so this stays conservative for now. */
        private const val ATTACHMENT_MAX_EDGE = 2048

        /** How often an answer being written is put aside, in case Android closes the app. */
        private const val KEEP_EVERY_MS = 2_000L

        private const val REWRITE_SYSTEM =
            "You improve user prompts. Output ONLY the rewritten prompt — clearer, " +
                "specific, with role/format/constraints where useful. No preamble, no commentary."

        /** Words put better before there is a chat are entered under this in what was used. */
        private const val REWORDING = "rewording"
        private const val ANSWER_WAITS = "The answer came, but this phone has no room to keep it. Make some room and ask again: it comes back then, and isn't asked for a second time."
        private const val NO_ANSWER = "The model couldn't answer. Try again, or pick another one."
        private const val HALF_DONE = "The model stopped before it was done. Try again."
        private const val DAY_MS = 24 * 60 * 60_000L
        private const val NOT_SENT = "Your message wasn't sent. Try again."

        private const val SUMMARY_SYSTEM =
            "Summarize the conversation below into a concise brief that preserves the goals, " +
                "key decisions, facts established, and open threads — enough for a fresh start to " +
                "continue seamlessly. Output ONLY the summary."

        /** Added to a message with a photo on its way to a model that can't see one, so that it doesn't answer as if there were none. */
        internal const val UNSEEN = "\n\n(A picture was attached that you can't see.)"

        /** Added to a spoken message on its way to the model, never to the message itself. */
        internal const val SPOKEN_NOTE = "\n\n(Said out loud, and the reply will be read out loud. Answer in one to three plain sentences, with no lists, headings or code unless asked.)"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as FonebrewApp
                val c = app.container
                ChatViewModel(
                    c.repository,
                    c.modelRegistry,
                    ProviderChatEngines(c.engineProvider),
                    c.providerStore,
                    c.localModelStore,
                    c.embeddingLogger,
                    c.kvCacheStore,
                    c.sharedIntake,
                    c.sessionStore,
                    c.downloadCenter,
                    c.modelDownloader,
                    c.imageStore,
                    c.attachmentStore,
                    c.imageProviderStore,
                    c.object3dStore,
                    c.object3dProviderStore,
                    c.sdModelStore,
                    c.pricingStore,
                    c.freeTierUsageStore,
                    c.councilStore,
                    c.ledgerStore,
                    c.modelCatalogStore,
                    c.curationStore,
                    c.threadMarkerStore,
                    c.delegationStore,
                    c.delegationRecorder,
                    c.receiptStore,
                    c.aarsoEventLog,
                    c.threadObserver,
                    c.taskStore,
                    app.applicationContext,
                    generationStatus = c.generationStatus,
                    documents = c.documentStore,
                    videos = c.videoJobs,
                    chatLimits = c.chatLimitStore,
                    freeAllowance = c.freeAllowanceStore,
                    pickUp = c.pickUpStore,
                    chooser = c.chooser,
                    writer = c.onPhoneWriter,
                    branchNoteStore = c.branchNoteStore,
                )
            }
        }
    }
}
