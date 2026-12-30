package dev.fonebrew.ui.rooms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.FileImage
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.component.HyleOnOffToggle
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.Participant
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.council.SeveralModels
import dev.fonebrew.domain.council.WhoAnswers
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocRef
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.domain.tree.MessageTree
import dev.fonebrew.ui.ComposerMode
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetHeading
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.docs.AddingLine
import dev.fonebrew.ui.docs.ref
import dev.fonebrew.ui.docs.rememberDocumentAdder
import dev.fonebrew.ui.theme.ModelMark
import java.util.UUID

/**
 * Who answers in this chat, read like a group's info page: the voices you have, which of them are
 * in, and what has been shared here. There is no separate mode to pick (owner ask, 2026-07-27): two
 * voices turned on make it a council, one or none leaves the chat's own model answering alone.
 * [onModeChange] is told on the way out, and a chat that has already started then carries on in a
 * new branch ([dev.fonebrew.ui.ChatViewModel.requestComposerMode]).
 */
@Composable
fun ParticipantsScreen(
    onClose: () -> Unit,
    conversationId: String? = null,
    currentMode: ComposerMode = ComposerMode.SINGLE,
    onModeChange: (ComposerMode) -> Unit = {},
) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val store = container.councilStore
    val voices by store.participants.collectAsState()
    val specs = remember { container.modelRegistry.allSpecs().filter { it.runtime != Runtime.ECHO_DEV && container.engineProvider.isRunnable(it) } }
    val activeId by container.sessionStore.activeModelId.collectAsState()
    val active = remember(activeId) { activeId?.let { container.modelRegistry.byId(it) } }

    // Kept across redraws: a tree is never equal to the last one, so watching a new flow each time
    // would redraw this page without end.
    val tree by remember { container.repository.observeTree() }.collectAsState(MessageTree(emptyList()))

    // The voices are shared by every chat; which are in is this chat's, so one that has a single
    // model shows them all as out, whoever was asked elsewhere.
    var inHere by remember { mutableStateOf(if (currentMode == ComposerMode.PERSONAS) voices.filter { it.on }.map { it.id }.toSet() else emptySet()) }
    var everyModel by remember { mutableStateOf(currentMode == ComposerMode.MODELS) }
    var added by remember { mutableStateOf(store.cloudModels.value) }
    var editing by remember { mutableStateOf<Participant?>(null) }

    val on = voices.filter { it.id in inHere }
    val asked = remember(specs, active, added) { SeveralModels.asked(specs, active, added) }
    val way = WhoAnswers.from(on.size, everyModel, asked.size)
    val before = remember { way }
    fun leave() {
        if (way == WhoAnswers.VOICES) store.turnOn(on.map { it.id }.toSet())
        if (added != store.cloudModels.value) store.askCloudModels(added)
        if (way != before) {
            onModeChange(
                when (way) {
                    WhoAnswers.ONE -> ComposerMode.SINGLE
                    WhoAnswers.VOICES -> ComposerMode.PERSONAS
                    WhoAnswers.MODELS -> ComposerMode.MODELS
                },
            )
        }
        onClose()
    }

    editing?.let { voice ->
        VoicePage(
            voice = voice, isNew = voices.none { it.id == voice.id }, specs = specs, active = active,
            onDone = { edited ->
                if (edited.name.isNotBlank()) {
                    // A voice made here is meant for here.
                    if (voices.none { it.id == edited.id }) inHere = inHere + edited.id
                    store.put(edited)
                }
                editing = null
            },
            onRemove = { store.remove(voice.id); inHere = inHere - voice.id; editing = null },
        )
        return
    }

    OverRoomPage("Who answers", ::leave) {
        val cloud = SeveralModels.cloudNames(
            when (way) {
                WhoAnswers.ONE -> emptyList()
                WhoAnswers.VOICES -> on.mapNotNull { v -> v.modelId?.let { container.modelRegistry.byId(it) } ?: active }.filter { container.engineProvider.isRunnable(it) }
                WhoAnswers.MODELS -> asked
            },
        )
        Text(
            listOfNotNull(WhoAnswers.line(on.map { it.name }, everyModel, asked.size, active?.let(SeveralModels::name)), SeveralModels.whereItGoes(cloud)).joinToString(" "),
            style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textMid,
            modifier = Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
        AnswerCostSection(way, on, specs, asked, active)
        SettingsSection(
            "Voices",
            info = "Each voice answers every message in its own way, with its own model if you give it one. Start a message with @ and a name to ask just that one.",
        ) {
            voices.forEach { v ->
                VoiceRow(
                    v, spec = specs.firstOrNull { it.id == v.modelId } ?: active.takeIf { v.modelId == null }, on = v.id in inHere, enabled = !everyModel || asked.size < 2,
                    onOpen = { editing = v }, onTurn = { inHere = if (it) inHere + v.id else inHere - v.id },
                )
            }
            HylePill("Add a voice", { editing = Participant(UUID.randomUUID().toString(), "", "") }, secondary = true, glyph = HyleGlyph.ADD, modifier = Modifier.padding(top = 8.dp))
        }
        ModelsThatAnswer(specs, asked, active, everyModel, { everyModel = it }) { id, yes -> added = if (yes) added + id else added - id }
        if (conversationId != null) SharedHere(tree, conversationId)
    }
}

/** Every model on this phone answers the same message, and a cloud model only when it is turned on here. */
@Composable
private fun ModelsThatAnswer(
    specs: List<ModelSpec>, asked: List<ModelSpec>, active: ModelSpec?, everyModel: Boolean,
    onEveryModel: (Boolean) -> Unit, onCloud: (id: String, on: Boolean) -> Unit,
) {
    val (here, cloud) = specs.partition { it.isOnDevice }
    SettingsSection("Models") {
        if (specs.size < 2) SettingsNote("With two models or more, they can all answer the same message.")
        else SettingsSwitch(
            "Several models answer", everyModel, onEveryModel,
            info = "The same message goes to each of them, with no voice of its own, so you can compare the answers. " +
                "A cloud model joins only when you turn it on here, or when it is the chat's own model.",
        )
        if (specs.size >= 2 && everyModel) {
            if (here.isNotEmpty()) SettingsNote("On this phone: " + here.joinToString(", ") { it.displayName } + ".")
            cloud.forEach { m ->
                val own = m.id == active?.id
                CloudModelRow(SeveralModels.name(m), own, on = m in asked) { onCloud(m.id, it) }
            }
            if (asked.size < 2) SettingsNote("It takes one more model for several to answer.")
        }
    }
}

@Composable
private fun CloudModelRow(name: String, own: Boolean, on: Boolean, onTurn: (Boolean) -> Unit) {
    val c = LocalHyleColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ModelMark(cloud = true)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (own) "In the cloud, and the chat's own model" else "In the cloud", style = MaterialTheme.typography.bodySmall, color = c.textMid)
        }
        HyleOnOffToggle(checked = on, onCheckedChange = onTurn, enabled = !own, description = "$name answers")
    }
}

@Composable
private fun VoiceRow(voice: Participant, spec: ModelSpec?, on: Boolean, enabled: Boolean, onOpen: () -> Unit, onTurn: (Boolean) -> Unit) {
    val c = LocalHyleColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Change", onClick = onOpen).padding(vertical = 8.dp)) {
            Text(voice.name, style = MaterialTheme.typography.bodyLarge, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (spec != null) ModelMark(cloud = !spec.isOnDevice)
                Text(
                    listOfNotNull(
                        when {
                            voice.modelId == null -> "The chat's model"
                            spec == null -> "Its model is gone"
                            else -> spec.displayName
                        },
                        when (voice.documents.size) { 0 -> null; 1 -> "1 file"; else -> "${voice.documents.size} files" },
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall, color = c.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HyleOnOffToggle(checked = on, onCheckedChange = onTurn, enabled = enabled, description = "${voice.name} answers")
    }
}

/** One voice: what it is called, how it answers, which model speaks for it, and what it knows. */
@Composable
private fun VoicePage(
    voice: Participant,
    isNew: Boolean,
    specs: List<ModelSpec>,
    active: ModelSpec?,
    onDone: (Participant) -> Unit,
    onRemove: () -> Unit,
) {
    val c = LocalHyleColors.current
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    var draft by remember(voice.id) { mutableStateOf(voice) }
    var choosingModel by remember { mutableStateOf(false) }
    var choosingFile by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val adder = rememberDocumentAdder(container.documentStore) { d -> draft = draft.copy(documents = draft.documents.filterNot { it.id == d.id } + d.ref()) }
    val spec = specs.firstOrNull { it.id == draft.modelId } ?: active.takeIf { draft.modelId == null }

    OverRoomPage(if (isNew) "New voice" else voice.name, { onDone(draft) }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
            HyleField(draft.name, { draft = draft.copy(name = it) }, label = "Name", singleLine = true, modifier = Modifier.fillMaxWidth())
            HyleField(draft.instructions, { draft = draft.copy(instructions = it) }, label = "How it answers", singleLine = false, modifier = Modifier.fillMaxWidth())
            HyleField(draft.memory, { draft = draft.copy(memory = it) }, label = "What it always remembers", singleLine = false, modifier = Modifier.fillMaxWidth())
        }
        SettingsLink("Model", { choosingModel = true }, if (draft.modelId == null) "The chat's model" else spec?.displayName ?: "Choose one")
        SettingsSection("Files", info = "Only this voice reads these, on top of the documents the chat has. It is given the parts that bear on each message.") {
            draft.documents.forEach { doc ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HyleGlyphIcon(HyleGlyph.DOCUMENT, c.textMid, size = 18.dp)
                    Text(doc.title, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    HyleGlyphButton(HyleGlyph.CLOSE, "Take ${doc.title} away", { draft = draft.copy(documents = draft.documents - doc) }, size = 40.dp, glyphSize = 16.dp, tint = c.textMid)
                }
            }
            if (draft.documents.isNotEmpty() && spec?.isOnDevice == false) SettingsNote("The parts it needs go to ${spec.displayName}, in the cloud.")
            AddingLine(adder)
            HylePill("Add a file", { choosingFile = true }, enabled = !adder.reading, secondary = true, glyph = HyleGlyph.ADD, modifier = Modifier.padding(top = 4.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HylePill(if (isNew) "Add it" else "Done", { onDone(draft) }, enabled = draft.name.isNotBlank())
            if (!isNew) HylePill("Remove", { removing = true }, tone = HylePillTone.TEXT)
        }
    }

    if (choosingModel) ChatSheet({ choosingModel = false }) {
        SheetRow("The chat's model", detail = active?.displayName, lead = active?.let { { ModelMark(cloud = !it.isOnDevice) } }, onClick = { draft = draft.copy(modelId = null); choosingModel = false })
        if (specs.isNotEmpty()) SheetHeading("Always the same one")
        specs.forEach { s ->
            SheetRow(s.displayName, detail = if (s.isOnDevice) "On this phone" else "Cloud", lead = { ModelMark(cloud = !s.isOnDevice) }, onClick = { draft = draft.copy(modelId = s.id); choosingModel = false })
        }
    }
    if (choosingFile) ChatSheet({ choosingFile = false }) {
        val kept by container.documentStore.documents.collectAsState()
        SheetRow("Choose a file", HyleGlyph.ADD, "PDF, Word, slides, sheets, books, web pages, text", onClick = { choosingFile = false; adder.pick() })
        val rest = kept.filter { k -> draft.documents.none { it.id == k.id } }
        if (rest.isNotEmpty()) SheetHeading("On this phone")
        rest.forEach { d -> SheetRow(d.title, HyleGlyph.DOCUMENT, d.size, onClick = { draft = draft.copy(documents = draft.documents + d.ref()); choosingFile = false }) }
    }
    if (removing) ChatSheet({ removing = false }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Remove ${voice.name}?", style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center)
            Text("What it has already said stays in your chats.", style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center)
            HylePill("Remove", { removing = false; onRemove() }, tone = HylePillTone.DANGER, height = 56.dp)
            HylePill("Take me back", { removing = false }, tone = HylePillTone.TEXT)
        }
    }
}

/** Pictures, links and documents that have come up in this chat, on any of its branches. */
@Composable
private fun SharedHere(tree: MessageTree, conversationId: String) {
    val opener = LocalUriHandler.current
    val shared = remember(tree, conversationId) { sharedIn(tree, conversationId) }
    if (shared.pictures.isEmpty() && shared.links.isEmpty() && shared.documents.isEmpty()) return
    SettingsSection("In this chat") {
        if (shared.pictures.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                shared.pictures.take(24).forEach { FileImage(it, Modifier.size(72.dp)) }
            }
        }
        shared.documents.forEach { SharedLine(HyleGlyph.DOCUMENT, it.title, null) }
        shared.links.take(40).forEach { url -> SharedLine(HyleGlyph.GLOBE, url.removePrefix("https://").removePrefix("http://"), { runCatching { opener.openUri(url) } }) }
    }
}

@Composable
private fun SharedLine(glyph: HyleGlyph, text: String, onOpen: (() -> Unit)?) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen) else Modifier).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HyleGlyphIcon(glyph, c.textMid, size = 18.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textHigh, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

internal data class Shared(val pictures: List<String>, val links: List<String>, val documents: List<DocRef>)

internal fun sharedIn(tree: MessageTree, conversationId: String): Shared {
    val nodes = ArrayList<MessageNode>()
    val next = ArrayDeque(listOfNotNull(tree.node(conversationId)))
    while (next.isNotEmpty()) next.removeFirst().let { nodes += it; next.addAll(tree.childrenOf(it.id)) }
    return Shared(
        pictures = nodes.mapNotNull { it.metadata[Conversations.IMAGE_KEY] }.distinct(),
        links = nodes.flatMap { LINK.findAll(it.content).map { m -> m.value.trimEnd('.', ',', ')', ']', '>', '"', '\'', ';', ':', '*') } }.distinct(),
        documents = nodes.flatMap { DocMetadata.decodeRefs(it.metadata[DocMetadata.DOCS_KEY]) }.distinctBy { it.id },
    )
}

private val LINK = Regex("https?://[^\\s<>\"]+")
