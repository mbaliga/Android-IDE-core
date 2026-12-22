// SPDX-License-Identifier: GPL-3.0-or-later
// The chat, who answers it, and getting a model.
package dev.fonebrew.ubuntu

import android.net.Uri
import dev.fonebrew.data.Chooser
import dev.fonebrew.data.FreeAllowanceStore
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.cost.ChatLimit
import dev.fonebrew.domain.cost.ChatLimits
import dev.fonebrew.domain.cost.CloudUse
import dev.fonebrew.domain.council.AnswerCost
import dev.fonebrew.domain.council.Asked
import dev.fonebrew.domain.device.FitVerdict
import dev.fonebrew.domain.device.ModelFit
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocPlace
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.roughTokens
import dev.fonebrew.domain.tree.Attachments
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.PathView
import dev.fonebrew.ui.ChatUiState
import dev.fonebrew.ui.ComposerMode
import dev.fonebrew.ui.GenPhase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.LinkedHashMap

/** An answer's blocks are worked out once: its words don't change after it is written. */
private val blocksOf = object : LinkedHashMap<String, JSONArray>(64, 0.75f, true) {
    override fun removeEldestEntry(e: MutableMap.MutableEntry<String, JSONArray>) = size > 400
}
private fun blocks(id: String, text: String): JSONArray = synchronized(blocksOf) { blocksOf.getOrPut("$id ${text.hashCode()}") { Words.blocks(text) } }

internal fun Rooms.chatRoom(wire: Wire) {
    val c = container
    val vm = chat
    val s = c.sessionStore

    fun nameOf(modelId: String?): String = modelId?.let { id -> vm.uiState.value.models.firstOrNull { it.id == id }?.displayName ?: c.modelRegistry.byId(id)?.displayName }?.let(::modelName) ?: ""

    fun read(places: List<DocPlace>, missing: List<DocRef>): List<String> =
        places.groupBy { it.docId }.values.map { of ->
            val where = Grounding.placesText(of.map { it.label })
            val said = if (NUMBERED.matches(where)) where.replaceFirstChar { it.lowercase() } else "\u201C$where\u201D"
            "Read $said of ${of.first().docTitle}"
        } + missing.map { "${it.title} is no longer on this phone, so this was answered without it" }

    fun step(at: PathView.Step, before: PathView.Step?): JSONObject {
        val n = at.node
        val m = n.metadata
        val mine = n.role == Role.USER
        return obj(
            "id" to n.id, "who" to if (mine) "you" else "model", "text" to n.content,
            "by" to if (mine) null else if (n.role == Role.SYSTEM) "What came before" else m["agent"] ?: nameOf(n.modelId).ifEmpty { null },
            "blocks" to if (mine) null else blocks(n.id, n.content),
            "read" to if (mine) null else read(DocMetadata.decodePlaces(m[DocMetadata.PLACES_KEY]), DocMetadata.decodeRefs(m[DocMetadata.MISSING_KEY])) +
                listOfNotNull("Stopped before it was done".takeIf { m["stopped"] == "true" }),
            "files" to Attachments.decode(m[Conversations.ATTACHMENTS_KEY]).map { it.path }.ifEmpty { null },
            "kept" to !vm.messageBookmarks.value[n.id].isNullOrEmpty(),
            "verdict" to (vm.verdicts.value[n.id]?.grade ?: 0),
            "must" to (vm.compactionDirectives.value[n.id]?.mustInclude == true),
            "canSpeak" to false,
            "fork" to before?.takeIf { it.alternativeCount > 1 }?.let { obj("id" to it.node.id, "at" to it.activeAlternative, "of" to it.alternativeCount) },
        )
    }

    fun state(u: ChatUiState): JSONObject {
        val root = u.steps.firstOrNull()?.node?.id
        val key = vm.draftKey.value
        val spend = vm.chatSpend.value
        val suggestion = vm.cloudSuggestion.value
        val spec = c.modelRegistry.byId(u.activeModelId)
        val cloud = if (u.genPhase != GenPhase.IDLE) u.answeringInCloud else u.activeIsCloud
        val name = when { u.choosing -> "This phone chooses"; u.onFree -> "Free allowances"; else -> nameOf(u.activeModelId) }
        return obj(
            "chat" to key, "title" to (root?.let { vm.chatNames.value[it] ?: firstWords(u.steps.first().node.content) } ?: ""),
            "modelLine" to when { u.sendWaitsForModel -> ""; u.choosing || u.onFree -> name; spec == null -> ""; spec.isOnDevice -> "$name, on this phone"; else -> "$name, in the cloud" },
            "place" to when { u.sendWaitsForModel -> ""; cloud -> "cloud"; else -> "here" },
            "steps" to u.steps.mapIndexed { i, at -> step(at, u.steps.getOrNull(i - 1)) },
            "writing" to (u.genPhase != GenPhase.IDLE || u.isGenerating || u.deciding),
            "phase" to when { u.deciding -> "deciding"; u.genPhase == GenPhase.LOADING -> "loading"; else -> "reading" },
            "docs" to u.documents.map { obj("id" to it.id, "title" to it.title) },
            "attachments" to vm.pendingAttachments.value.map { obj("id" to it.id, "path" to it.path) },
            "voices" to u.councilCards.map { obj("name" to it.agent, "text" to it.text, "done" to it.done) },
            "mode" to when (u.composerMode) { ComposerMode.PERSONAS -> "council"; ComposerMode.MODELS -> "models"; else -> "single" },
            "branchFor" to vm.pendingInteractionChange.value?.name,
            "seesPictures" to u.activeSupportsVision, "canSearch" to u.activeSupportsSearch, "searching" to u.webSearchOn, "canTalk" to false,
            "needsModel" to u.offersModel, "waits" to u.sendWaitsForModel,
            "note" to if (u.sendWaitsForModel) "No model yet" else if (!u.engineAvailable) u.unavailableReason else null,
            "error" to u.error, "canRetry" to (u.canRegenerate || vm.unanswered.value != null),
            "kept" to (root != null && root in s.bookmarkedRoots.value),
            "room" to u.context?.let { "${number(it.usedTokens.toLong())} of ${number(it.window.toLong())} tokens" },
            "spend" to if (spend.use.tokens == 0L) "Nothing sent to the cloud" else ChatLimits.used(spend.use, spend.limit) { m -> "${c.pricingStore.currencyCode.value} ${"%.2f".format(m / 100.0)}" },
            "limit" to (spend.limit?.tokens ?: 0L),
            "suggestion" to suggestion?.let { obj("to" to modelName(it.to), "line" to it.line, "here" to it.here) },
            "givenBack" to vm.givenBack.value, "draft" to vm.draft(),
            "pickUp" to if (u.steps.isEmpty()) vm.conversations.value.filter { it.rootId !in s.archivedRoots.value }.take(3).map { obj("id" to it.rootId, "title" to (vm.chatNames.value[it.rootId] ?: it.title), "line" to ago(it.lastUpdatedAt)) } else null,
        )
    }

    wire.topic("chat") {
        channelFlow {
            launch {
                whenAny(
                    // Each written word changes the state; those go out as pieces, not as the whole chat again.
                    vm.uiState.map { it.copy(streamingTokens = emptyList(), tokenStats = null, lastTurnTokens = emptyList()) }.distinctUntilChanged(),
                    vm.draftKey, vm.chatNames, vm.chatSpend, vm.cloudSuggestion, vm.givenBack, vm.pendingAttachments, vm.pendingInteractionChange,
                    vm.messageBookmarks, vm.verdicts, vm.compactionDirectives, vm.unanswered, vm.conversations, s.bookmarkedRoots,
                ) { state(vm.uiState.value) }.collect { send(it) }
            }
            launch {
                var sent = ""
                vm.uiState.map { it.streamingText.orEmpty() }.distinctUntilChanged().collect { now ->
                    if (now.isEmpty()) { sent = ""; return@collect }
                    if (sent.isNotEmpty() && now.startsWith(sent)) send(Piece(obj("text" to now.substring(sent.length)))) else send(Piece(obj("start" to true, "text" to now)))
                    sent = now
                }
            }
        }
    }

    wire.topic("sizes") {
        whenAny(vm.modelDownloads) {
            val list = vm.modelSizes
            val live = list.firstOrNull { it.model.id in vm.modelDownloads.value }
            obj(
                "short" to (vm.preselectedSize == null),
                "shortNote" to "None of the listed models fits its ${gb(vm.device.totalRamBytes)}. You can add a smaller model file, or use a cloud model with your own key.",
                "pick" to vm.preselectedSize?.size?.label,
                "choices" to list.map { ch ->
                    val size = gb(ch.model.sizeBytes)
                    obj(
                        "size" to ch.size.label, "id" to ch.model.id, "name" to ch.model.name, "ok" to ch.downloadable,
                        "says" to "${ch.size.spoken}, ${ch.model.name}, $size" + if (ch.downloadable) "" else ", too big for this phone",
                        "facts" to when (ch.fit) {
                            FitVerdict.FITS -> "$size to download. Fits this phone."
                            FitVerdict.TIGHT -> "$size to download. A tight fit, so replies may be slow."
                            FitVerdict.WONT_FIT -> "$size to download. It needs about ${gb(ModelFit.estimateRequired(ch.model.sizeBytes))} of memory, and this phone has ${gb(vm.device.totalRamBytes)} in all."
                        },
                    )
                },
                "download" to live?.let { ch ->
                    val d = vm.modelDownloads.value.getValue(ch.model.id)
                    val total = d.progress.totalBytes.takeIf { it > 0 } ?: ch.model.sizeBytes
                    obj(
                        "id" to ch.model.id, "size" to ch.size.label, "part" to (d.progress.downloadedBytes.toDouble() / total).coerceIn(0.0, 1.0),
                        "state" to when { d.failed -> "failed"; d.paused -> "paused"; else -> "running" },
                        "line" to when {
                            d.failed -> "The download stopped: ${d.progress.error}. What arrived is kept."
                            d.paused -> "Paused at ${gb(d.progress.downloadedBytes)} of ${gb(total)}"
                            // Said plainly, because Ubuntu Touch stops an app that is left.
                            else -> "${gb(d.progress.downloadedBytes)} of ${gb(total)}. Keep Fonebrew open; if you leave, it carries on when you come back."
                        },
                    )
                },
            )
        }
    }

    wire.topic("models") {
        whenAny(vm.uiState.map { Triple(it.models, it.activeModelId, listOf(it.choosing, it.canChoose, it.onFree)) }.distinctUntilChanged(), c.providerStore.providers, c.freeAllowanceStore.choices) {
            val u = vm.uiState.value
            val free = c.freeAllowanceStore.pick()
            obj(
                "rows" to u.models.filter { !it.standIn }.mapNotNull { o ->
                    val spec = c.modelRegistry.byId(o.id) ?: return@mapNotNull null
                    if (o.id == Chooser.MODEL_ID || o.id == FreeAllowanceStore.MODEL_ID) return@mapNotNull null
                    val by = spec.providerId?.let(c.providerStore::byId)?.let { dev.fonebrew.domain.cloud.KnownProvider.of(it) }
                    obj(
                        "id" to o.id, "name" to modelName(o.displayName), "cloud" to !spec.isOnDevice, "runs" to o.runnable,
                        "on" to (o.id == u.activeModelId && !u.choosing && !u.onFree),
                        "note" to when {
                            !o.runnable -> c.engineProvider.unavailableReason(spec) ?: "It can't run right now"
                            spec.isOnDevice -> "On this phone" + (o.sizeBytes?.let { ", ${gb(it)}" } ?: "")
                            else -> (by?.takeIf { it != dev.fonebrew.domain.cloud.KnownProvider.OTHER }?.label ?: "Your own address") + ", with your key"
                        },
                    )
                },
                "canChoose" to u.canChoose, "choosing" to u.choosing,
                "free" to free?.let { obj("line" to (it.line ?: "Nobody has room left today"), "on" to u.onFree) },
            )
        }
    }

    wire.op("chat.send") { a -> vm.send(a.text("text")) }
    wire.op("chat.stop") { vm.stopGeneration() }
    wire.op("chat.new") { a -> vm.newChat(); a.text("text").takeIf { it.isNotBlank() }?.let(vm::send) }
    wire.op("chat.open") { a -> val id = a.must("id"); vm.openConversation(tree(id), id) }
    wire.op("chat.keepDraft") { a -> vm.keepDraft(a.text("chat").ifEmpty { vm.draftKey.value }, a.text("text")) }
    wire.op("chat.tookBack") { vm.tookBack() }
    wire.op("chat.toCloud") { vm.acceptCloud() }
    wire.op("chat.stayHere") { vm.stayHere() }
    wire.op("chat.dropSuggestion") { vm.dropSuggestion() }
    wire.op("chat.addDocument") { a ->
        val d = c.documentStore.documents.value.firstOrNull { it.id == a.must("id") } ?: say("That document is no longer on this phone.")
        vm.addDocument(DocRef(d.id, d.title))
    }
    wire.op("chat.removeDocument") { a -> vm.removeDocument(a.must("id")) }
    wire.op("chat.addPicture") { a -> vm.addPendingAttachmentFromUri(Uri.fromFile(File(a.must("path")))) }
    wire.op("chat.removePicture") { a -> vm.removePendingAttachment(a.must("id")) }
    wire.op("chat.toggleSearch") { vm.toggleWebSearch() }
    wire.op("chat.refine") { a ->
        vm.refinePrompt(a.must("text"))
        val begun = withTimeoutOrNull(1_000) { vm.uiState.first { it.rewriting } } != null
        if (!begun && vm.uiState.value.promptSuggestion == null) say(vm.uiState.value.error ?: "A model has to be chosen, and free, to rewrite it.")
        val u = withTimeoutOrNull(180_000) { vm.uiState.first { !it.rewriting && (it.promptSuggestion != null || it.error != null) } } ?: say("It took too long to rewrite that.")
        val said = u.promptSuggestion ?: say(u.error ?: "That couldn't be rewritten.")
        vm.clearSuggestion()
        obj("text" to said)
    }
    wire.op("chat.mode") { a ->
        vm.cancelInteractionChange()
        delay(60) // so that asking for the same change twice asks twice
        vm.requestComposerMode(when (a.text("mode")) { "council" -> ComposerMode.PERSONAS; "models" -> ComposerMode.MODELS; else -> ComposerMode.SINGLE })
    }
    wire.op("chat.confirmMode") { vm.confirmInteractionChange() }
    wire.op("chat.limit") { a -> vm.setChatLimit(ChatLimit(tokens = a.optLong("tokens").takeIf { it > 0 }), a.on("every")) }
    wire.op("chat.record") {
        val root = openRootNow() ?: say("There is nothing to write down yet.")
        val id = c.chatRecords.write(root, vm.chatNames.value[root] ?: titleOf(root)) ?: say("There is nothing to write down yet.")
        obj("path" to recordFile(id, true).path)
    }
    // What several answers would cost, for the sheet where that is chosen. Nothing is said when all of it is on this phone.
    wire.op("chat.costs") {
        val path = c.sessionStore.activeLeafId.value?.let { c.repository.path(it) }.orEmpty()
        val chat = path.sumOf { roughTokens(it.content) }
        val documents = DocMetadata.current(path.map { it.metadata })
        val specs = c.modelRegistry.allSpecs().filter { it.runtime != dev.fonebrew.domain.model.Runtime.ECHO_DEV && c.engineProvider.isRunnable(it) }
        val active = c.sessionStore.activeModelId.value?.let(c.modelRegistry::byId)
        fun asked(s: dev.fonebrew.domain.model.ModelSpec, told: Int, reads: Boolean) =
            Asked(modelName(s.displayName), s.isOnDevice, c.engineProvider.engineFor(s)?.tokenizerId, told + if (reads) Grounding.budget(s.contextWindow, chat) else 0)
        fun said(all: List<Asked>) = all.takeIf { l -> l.any { !it.onDevice } }
            ?.let { AnswerCost.of(it, chat, c.pricingStore.book.value).short { m -> "${c.pricingStore.currencyCode.value} ${java.math.BigDecimal(m).movePointLeft(2)}" } }?.replaceFirstChar { it.uppercase() }.orEmpty()
        val voices = c.councilStore.participants.value.filter { it.on }
        obj(
            "voices" to said(voices.mapNotNull { v -> (specs.firstOrNull { it.id == v.modelId } ?: active)?.let { asked(it, roughTokens(dev.fonebrew.data.CouncilStore.systemPromptFor(v)), documents.isNotEmpty() || !v.documents.isNullOrEmpty()) } }),
            "models" to said(specs.map { asked(it, 0, documents.isNotEmpty()) }),
        )
    }
    wire.op("chat.again") { a -> vm.tryAgain(a.must("id")) }
    wire.op("chat.branch") { a -> vm.branchFrom(a.must("id")) }
    wire.op("chat.rewind") { a -> vm.rewindFrom(a.must("id")) }
    wire.op("chat.verdict") { a -> a.optInt("grade").let { g -> if (g == 0) vm.clearVerdict(a.must("id")) else vm.setVerdict(a.must("id"), g) } }
    wire.op("chat.must") { a -> vm.toggleMustInclude(a.must("id")) }
    wire.op("chat.toTask") { a -> val id = a.must("id"); vm.convertToTask(id, c.repository.node(id)?.content ?: say("That message is gone.")); null }
    wire.op("chat.version") { a -> vm.switchAlternative(a.must("id"), a.optInt("step", 1)) }
    wire.op("chat.keep") { a -> vm.toggleMessageBookmark(a.must("id")) }
    wire.op("chat.answer") { vm.answerNow() }
    wire.op("chat.clearError") { vm.clearError() }
    wire.op("council.merge") { vm.autoMergeCouncil() }
    wire.op("session.leave") { null }

    wire.op("models.download") { a -> vm.downloadModel(vm.modelSizes.firstOrNull { it.model.id == a.must("id") }?.model ?: say("That model isn't listed any more.")) }
    wire.op("models.pause") { a -> vm.pauseDownload(a.must("id")) }
    wire.op("models.resume") { a -> vm.resumeDownload(a.must("id")) }
    wire.op("models.cancel") { a -> vm.cancelDownload(a.must("id")) }
    wire.op("models.use") { a -> vm.switchModel(when (val id = a.must("id")) { "choose" -> Chooser.MODEL_ID; "free" -> FreeAllowanceStore.MODEL_ID; else -> id }) }
}

private val NUMBERED = Regex("(Pages?|Slides?|Chapters?|Parts?|Messages?|Lines|Picture)\\b.*")

/** The first message of the chat a message is in. */
internal suspend fun Rooms.tree(id: String): String = Conversations.rootOf(container.repository.tree(), id) ?: say("That chat is no longer on this phone.")
internal suspend fun Rooms.openRootNow(): String? = container.sessionStore.activeLeafId.value?.let { Conversations.rootOf(container.repository.tree(), it) }
internal suspend fun Rooms.titleOf(root: String): String = firstWords(container.repository.node(root)?.content.orEmpty())
/** A chat without a name goes by how it starts, as in the shared core. */
internal fun firstWords(text: String): String = text.trim().split(Regex("\\s+")).let { w -> w.take(8).joinToString(" ") + if (w.size > 8) "…" else "" }.ifEmpty { "Untitled" }
internal suspend fun Rooms.recordFile(id: String, words: Boolean): File =
    File(File(app.applicationContext.cacheDir, "out").apply { mkdirs() }, "fonebrew-run-${id.take(8)}${dev.fonebrew.domain.record.RunFormat.EXTENSION}").also { container.runRecords.save(id, words, it.outputStream()) }
