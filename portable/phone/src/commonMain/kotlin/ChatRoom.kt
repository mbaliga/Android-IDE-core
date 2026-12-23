// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.portable.Here
import android.net.Uri
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.cost.ChatLimit
import dev.fonebrew.domain.cost.ChatLimits
import dev.fonebrew.domain.curation.BookmarkKind
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.markdown.SpeechText
import dev.fonebrew.domain.markdown.StreamingMarkdown
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.PathView
import dev.fonebrew.ui.ChatUiState
import dev.fonebrew.ui.ChatViewModel
import dev.fonebrew.ui.ComposerMode
import dev.fonebrew.ui.GenPhase
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/** One message on screen. [places] says where in a document an answer came from; [note] is a line under it, such as "Stopped". */
class UiTurn(
    val id: String, val mine: Boolean, val text: String, val blocks: List<UiBlock>, val model: String?, val cloud: Boolean,
    /** How many ways the chat went from the message before this one, and which of them this is, from 1. */
    val ways: Int, val way: Int,
    val pictures: List<String>, val places: List<UiPlace>, val note: String?, val cost: String?, val starred: Boolean, val liked: Int, val live: Boolean,
)
class UiPlace(val id: String, val document: String, val label: String, val documentId: String, val section: Int)
class UiSource(val title: String, val address: String)

/** One of several voices answering the same message. */
class UiVoiceAnswer(val id: String, val name: String, val blocks: List<UiBlock>, val done: Boolean, val canContinue: Boolean)

class UiSize(val id: String, val letter: String, val spoken: String, val name: String, val facts: String, val fits: Boolean, val chosen: Boolean)
class UiDownload(val id: String, val name: String, val fraction: Double, val line: String, val running: Boolean, val failed: Boolean)

/** Asked before a message goes to a cloud model this phone suggests. */
class UiCloudQuestion(val to: String, val line: String, val here: String?)
class UiMention(val name: String)

class ChatState(
    val chatId: String?, val title: String, val turns: List<UiTurn>, val answers: List<UiVoiceAnswer>,
    val model: String, val cloud: Boolean, val place: String,
    /** No model yet: the chat shows the sizes and a first message waits in the box. */
    val needsModel: Boolean, val canSend: Boolean, val busy: Boolean, val status: String?, val error: String?,
    val attached: List<UiRow>, val documents: List<UiRow>, val video: String?,
    val mode: String, val webSearch: Boolean, val canSearchWeb: Boolean, val canRetry: Boolean,
    val question: UiCloudQuestion?, val givenBack: String?, val suggestion: String?, val unanswered: Boolean,
    val limitLine: String?, val limitReached: Boolean, val mentions: List<UiMention>, val chapters: List<UiRow>,
)

class ChatRoom internal constructor(private val f: Fonebrew) {
    private val vm: ChatViewModel = f.chatModel
    private val c = f.container
    private val blocks = LinkedHashMap<String, Pair<String, List<UiBlock>>>()

    private class Around(val question: UiCloudQuestion?, val given: String?, val unanswered: String?, val attached: List<UiRow>, val video: String?)
    private class Marks(val names: Map<String, String>, val liked: Map<String, Int>, val starred: Set<String>, val chapters: List<UiRow>)
    private val around = combine(vm.cloudSuggestion, vm.givenBack, vm.unanswered, vm.pendingAttachments, vm.pendingVideo) { q, g, u, a, v ->
        Around(q?.let { UiCloudQuestion(it.to, it.line, it.here) }, g, u, a.map { UiRow(it.id, it.path, it.mime) }, v?.line)
    }
    private val marks = combine(vm.chatNames, vm.verdicts, vm.messageBookmarks, vm.threadMarkers) { names, verdicts, stars, markers ->
        Marks(names, verdicts.mapValues { it.value.grade }, stars.filterValues { it.isNotEmpty() }.keys, markers.values.flatten().filter { !it.label.isNullOrBlank() }.map { UiRow(it.anchorMsgId ?: it.id, it.label.orEmpty(), it.rootId) })
    }
    val state: Feed<ChatState> = combine(vm.uiState, around, marks, vm.chatSpend, c.sessionStore.perTurnCostInChat) { s, a, m, spend, costs -> shown(s, a, m, spend, costs) }
        .feed(f.scope, shown(vm.uiState.value, Around(null, null, null, emptyList(), null), Marks(emptyMap(), emptyMap(), emptySet(), emptyList()), ChatViewModel.ChatSpend(), false))

    private fun blocksOf(id: String, text: String): List<UiBlock> = blocks[id]?.takeIf { it.first == text }?.second ?: Blocks.of(text).also { blocks[id] = text to it; if (blocks.size > 400) blocks.remove(blocks.keys.first()) }

    private fun nameOf(modelId: String?): String? = modelId?.let { id -> vm.uiState.value.models.firstOrNull { it.id == id }?.displayName ?: c.modelRegistry.byId(id)?.displayName ?: id.substringAfter(':') }?.removePrefix("☁")?.trim()

    private fun shown(s: ChatUiState, a: Around, m: Marks, spend: ChatViewModel.ChatSpend, costs: Boolean): ChatState {
        val root = s.steps.firstOrNull()?.node?.id
        var before: PathView.Step? = null
        val turns = ArrayList<UiTurn>()
        for (step in s.steps) {
            val n = step.node; val meta = n.metadata
            val cloud = meta["costMinor"] != null || c.modelRegistry.byId(n.modelId.orEmpty())?.isOnDevice == false
            val note = listOfNotNull(
                "Stopped".takeIf { meta["stopped"] == "true" }, "Broken off when Fonebrew closed".takeIf { meta[Conversations.INTERRUPTED_KEY] == "true" },
                meta[Conversations.CHOSEN_KEY], meta[Conversations.FREE_KEY], "Looked on the web".takeIf { meta[Conversations.WEB_SEARCH_KEY] == "true" && n.role == Role.ASSISTANT },
                DocMetadata.decodeRefs(meta[DocMetadata.MISSING_KEY]).takeIf { it.isNotEmpty() }?.let { d -> "Couldn't open ${d.joinToString(", ") { it.title }}" },
            ).joinToString("  ·  ").ifEmpty { null }
            val pictures = listOfNotNull(meta[Conversations.IMAGE_KEY]) + dev.fonebrew.domain.tree.Attachments.decode(meta[Conversations.ATTACHMENTS_KEY]).map { it.path }
            turns += UiTurn(
                n.id, n.role == Role.USER, n.content, if (n.role == Role.USER) emptyList() else blocksOf(n.id, n.content), if (n.role == Role.ASSISTANT) nameOf(n.modelId) else null, cloud,
                before?.alternativeCount ?: 1, before?.activeAlternative ?: 1, pictures,
                DocMetadata.decodePlaces(meta[DocMetadata.PLACES_KEY]).mapIndexed { i, p -> UiPlace("${n.id}-$i", p.docTitle, p.label, p.docId, p.section) },
                note, if (costs) dev.fonebrew.ui.state.CostLinePresenter.let { p ->
                    dev.fonebrew.ui.state.TurnCostMetadata.from(meta["costMinor"], meta["tokensIn"], meta["tokensOut"])?.let { t -> "${f.money(t.costMinor)}, ${t.tokensIn + t.tokensOut} tokens" }
                } else null,
                n.id in m.starred, m.liked[n.id] ?: 0, false,
            )
            before = step
        }
        if (s.genPhase != GenPhase.IDLE && s.councilCards.isEmpty()) {
            val text = StreamingMarkdown.reconcile(s.streamingText.orEmpty()).text
            turns += UiTurn("live", false, text, Blocks.of(text), nameOf(s.activeModelId), s.answeringInCloud, 1, 1, emptyList(), emptyList(), null, null, false, 0, true)
        }
        val notice = if (s.activeIsCloud) ChatLimits.notice(spend.use, spend.limit, f::money) else null
        val name = when { s.choosing -> "This ${Here.kind} chooses"; s.noModelActive -> "No model yet"; else -> s.activeModelLabel.removePrefix("☁").trim() }
        return ChatState(
            root, root?.let { m.names[it] } ?: s.steps.firstOrNull()?.node?.content?.trim()?.lineSequence()?.first()?.take(60)?.ifEmpty { null } ?: "New chat",
            turns, s.councilCards.map { k -> UiVoiceAnswer(k.nodeId ?: k.agent, k.agent, Blocks.of(StreamingMarkdown.reconcile(k.text).text), k.done, k.nodeId != null && s.genPhase == GenPhase.IDLE) },
            name, s.activeIsCloud, if (s.noModelActive) "Pick a size to start" else if (s.activeIsCloud) "in the cloud" else "on this ${Here.kind}",
            s.offersModel && s.steps.isEmpty(), !s.sendWaitsForModel && s.engineAvailable && s.genPhase == GenPhase.IDLE, s.genPhase != GenPhase.IDLE,
            when { s.deciding -> "Choosing who answers"; s.genPhase == GenPhase.LOADING -> "Getting the model ready"; s.genPhase == GenPhase.GENERATING -> if (s.answeringInCloud) "Answering in the cloud" else "Answering on this ${Here.kind}"; else -> null },
            s.error ?: s.unavailableReason?.takeIf { !s.engineAvailable && !s.noModelActive },
            a.attached, s.documents.map { UiRow(it.id, it.title, null) }, a.video,
            when (s.composerMode) { ComposerMode.SINGLE -> "one"; ComposerMode.PERSONAS -> "voices"; ComposerMode.MODELS -> "models"; ComposerMode.IMAGE -> "picture"; ComposerMode.OBJECT3D -> "object" },
            s.webSearchOn, s.activeSupportsSearch, s.canRegenerate,
            a.question, a.given, s.promptSuggestion, a.unanswered != null,
            notice, notice != null && spend.state == ChatLimits.State.REACHED,
            if (s.composerMode == ComposerMode.PERSONAS) c.councilStore.participants.value.filter { it.on }.map { UiMention(it.name) } else emptyList(),
            m.chapters.filter { it.detail == root },
        )
    }

    // The box
    val draftKey: String get() = vm.draftKey.value
    fun draft(): String = vm.draft()
    fun keepDraft(chat: String, text: String) = vm.keepDraft(chat, text)
    fun send(text: String) { if (text.isNotBlank() || vm.pendingAttachments.value.isNotEmpty()) vm.send(text.trim()) }
    fun stop() = vm.stopGeneration()
    fun answerNow() = vm.answerNow()
    fun retry() = vm.regenerate()
    fun tookBack() = vm.tookBack()
    fun clearError() = vm.clearError()
    fun rewriteDraft(text: String) = vm.refinePrompt(text)
    fun dropRewrite() = vm.clearSuggestion()
    fun acceptCloud() = vm.acceptCloud()
    fun stayHere() = vm.stayHere()
    fun dropQuestion() = vm.dropSuggestion()
    fun setWebSearch(on: Boolean) { if (vm.uiState.value.webSearchOn != on) vm.toggleWebSearch() }
    /** "one", "voices", "models" or "picture". */
    fun setMode(mode: String) = vm.setComposerMode(when (mode) { "voices" -> ComposerMode.PERSONAS; "models" -> ComposerMode.MODELS; "picture" -> ComposerMode.IMAGE; else -> ComposerMode.SINGLE })

    // What goes along
    fun attachPicture(path: String) = vm.addPendingAttachmentFromUri(Uri.fromFile(File(path)))
    fun dropPicture(id: String) = vm.removePendingAttachment(id)
    fun attachVideo(path: String) = vm.attachVideo(Uri.fromFile(File(path)))
    fun addDocument(id: String) { c.documentStore.documents.value.firstOrNull { it.id == id }?.let { vm.addDocument(DocRef(it.id, it.title)) } }
    fun dropDocument(id: String) = vm.removeDocument(id)
    fun askAbout(documentId: String) { c.documentStore.documents.value.firstOrNull { it.id == documentId }?.let { vm.askAbout(DocRef(it.id, it.title)) } }

    // One message
    fun tryAgain(id: String) = vm.tryAgain(id)
    fun branchFrom(id: String) = vm.branchFrom(id)
    /** The other way the chat went at the message before [id]. */
    fun otherWay(id: String, forward: Boolean) { before(id)?.let { vm.switchAlternative(it, if (forward) 1 else -1) } }
    private fun before(id: String): String? = vm.uiState.value.steps.map { it.node }.firstOrNull { it.id == id }?.parentId
    fun forkFrom(id: String) = vm.forkFrom(id)
    fun startFrom(id: String) = vm.spawnFrom(id)
    fun rewindTo(id: String) = vm.rewindFrom(id)
    fun star(id: String) = vm.toggleMessageBookmark(id, BookmarkKind.REFERENCE)
    fun like(id: String, grade: Int) { if (vm.verdicts.value[id]?.grade == grade) vm.clearVerdict(id) else vm.setVerdict(id, grade) }
    fun markChapter(id: String, name: String) = vm.markChapter(id, name.trim())
    fun nameVersion(id: String, name: String) = vm.markVersion(id, name.trim())
    fun makeTask(id: String) {
        val text = vm.uiState.value.steps.firstOrNull { it.node.id == id }?.node?.content ?: return
        f.go { vm.convertToTask(id, text); f.say("Added to your to-do") }
    }
    /** The words of a message as they should be said: no marks, no code read out letter by letter. */
    fun spoken(id: String): String = vm.uiState.value.steps.firstOrNull { it.node.id == id }?.node?.content?.let { SpeechText.plain(it) }.orEmpty()
    fun plain(id: String): String = vm.uiState.value.steps.firstOrNull { it.node.id == id }?.node?.content.orEmpty()

    /** The part of a document an answer leans on. */
    fun openPlace(place: UiPlace, then: (String) -> Unit) { f.go { then(c.documentStore.search(place.documentId)?.document?.sections?.getOrNull(place.section)?.text ?: "That document is no longer on this ${Here.kind}.") } }
    fun sources(id: String): List<UiSource> = vm.uiState.value.steps.firstOrNull { it.node.id == id }?.node?.metadata?.get(Conversations.SOURCES_KEY)?.let { dev.fonebrew.domain.tree.Sources.decode(it) }.orEmpty().map { UiSource(it.title.orEmpty().ifBlank { it.url }, it.url) }
    fun placesLine(turn: UiTurn): String? = turn.places.takeIf { it.isNotEmpty() }?.let { "From " + it.first().document + ", " + Grounding.placesText(it.map { p -> p.label }) }

    // Several voices
    fun continueWith(answerId: String) = vm.branchFrom(answerId)
    fun mergeAnswers() = vm.autoMergeCouncil()

    // What a chat may cost
    fun limitMoney(): String = MoneyText.of(vm.chatSpend.value.limit?.costMinor)
    fun limitTokens(): String = vm.chatSpend.value.limit?.tokens?.toString().orEmpty()
    fun usedLine(): String = ChatLimits.used(vm.chatSpend.value.use, vm.chatSpend.value.limit, f::money)
    /** False when [money] can't be read as an amount. */
    fun setLimit(money: String, tokens: String, everyChat: Boolean): Boolean {
        if (money.isNotBlank() && MoneyText.toMinor(money) == null) return false
        vm.setChatLimit(ChatLimit(MoneyText.toMinor(money), tokens.toLongOrNull()?.takeIf { it > 0 }), everyChat); return true
    }

    // Making a long chat shorter for the model
    fun compact() = vm.runCompaction()
    /** A line at the bottom of the screen, for what the screen itself found out. */
    fun say(line: String) = f.say(line)
    fun startNewChat() = vm.newChat()
    fun open(rootId: String) = vm.openConversation(rootId)
    fun openAt(rootId: String, messageId: String) = vm.openConversation(rootId, messageId)
}
