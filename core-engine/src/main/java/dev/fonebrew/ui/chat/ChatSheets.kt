@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.fonebrew.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleChoicePill
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.component.HyleOnOffToggle
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.curation.CompactionDirective
import dev.fonebrew.domain.curation.Fidelity
import dev.fonebrew.domain.Role as TurnRole
import dev.fonebrew.domain.tree.PathView
import dev.fonebrew.flavor.InvocationFeatures
import dev.fonebrew.ui.ChatUiState
import dev.fonebrew.ui.ModelOption
import dev.fonebrew.ui.curation.RoundtableSlot
import dev.fonebrew.ui.curation.VersionSuggestSlot
import dev.fonebrew.ui.rooms.severalAnswersCost
import dev.fonebrew.ui.theme.ModelMark

/** A sheet from the bottom, always scrollable, always the same margins. */
@Composable
fun ChatSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalHyleColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.raised,
        contentColor = c.textHigh,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp),
            content = content,
        )
    }
}

/** What a sheet is about, when a row's own words don't say it. */
@Composable
fun SheetTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = LocalHyleColors.current.textHigh, maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
    )
}

/** Something that happened and needs no choice: what it was, and why. */
@Composable
fun SaySheet(title: String, text: String, onDismiss: () -> Unit) = ChatSheet(onDismiss) {
    SheetTitle(title)
    Text(text, style = MaterialTheme.typography.bodyLarge, color = LocalHyleColors.current.textMid, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
    HylePill("OK", onDismiss, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp), secondary = true)
}

/** A place in a chat somebody gave a name: [ends] is the text it ends on, [here] says the chat is on it now. */
data class NamedVersion(val tip: String, val name: String, val at: Long, val ends: String, val here: Boolean)

/** A sheet's group name. */
@Composable
fun SheetHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = LocalHyleColors.current.textMid,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** One action in a sheet: a glyph, what it does, and at most one line on what to expect. */
@Composable
fun SheetRow(
    text: String,
    glyph: HyleGlyph? = null,
    detail: String? = null,
    enabled: Boolean = true,
    lead: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)?,
) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (lead != null) Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { lead() }
        else if (glyph != null) HyleGlyphIcon(glyph, if (enabled) c.textHigh else c.textDisabled)
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = if (enabled) c.textHigh else c.textDisabled)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textMid)
        }
        trailing?.invoke()
    }
}

/** The ＋ sheet: only what works, and why a row is off when it is. */
@Composable
fun AddSheet(
    state: ChatUiState,
    draft: String,
    rewriteHint: String?,
    onDocument: () -> Unit,
    onPhoto: () -> Unit,
    onCamera: () -> Unit,
    onVideo: () -> Unit,
    onMakeImage: () -> Unit,
    onMakeVideo: () -> Unit,
    onMake3d: () -> Unit,
    onOpen3dFile: () -> Unit,
    onWebSearch: (Boolean) -> Unit,
    onRewrite: () -> Unit,
    onDismiss: () -> Unit,
) = ChatSheet(onDismiss) {
    val single = !state.imageMode && !state.object3dMode && !state.councilEnabled
    val sees = state.activeSupportsVision
    val noSight = if (sees) null else "This model can't see pictures"
    SheetRow(
        "A document", HyleGlyph.DOCUMENT, "PDF, Word, slides, sheets, books. The chat answers from it",
        enabled = !state.imageMode && !state.object3dMode, onClick = onDocument,
    )
    SheetRow("Photo", HyleGlyph.IMAGE, noSight, enabled = sees, onClick = onPhoto)
    SheetRow("Camera", HyleGlyph.CAMERA, noSight, enabled = sees, onClick = onCamera)
    SheetRow("Video", HyleGlyph.PLAY, noSight ?: "Pictures from it, and what is said, taken on this phone", enabled = sees, onClick = onVideo)
    SheetRow(
        "Search the web", HyleGlyph.GLOBE,
        when {
            !state.activeSupportsSearch -> "Only some cloud models can do this"
            !single -> "Works when one model answers"
            else -> "For the next replies, in the cloud"
        },
        enabled = state.activeSupportsSearch && single,
        trailing = if (state.activeSupportsSearch && single) {
            { HyleOnOffToggle(state.webSearchOn, onWebSearch, description = "Search the web") }
        } else null,
        onClick = { onWebSearch(!state.webSearchOn) },
    )
    if (draft.isNotBlank() && single) {
        SheetRow(
            "Rewrite my message", HyleGlyph.EDIT, rewriteHint ?: "Suggests clearer wording for you to accept or not",
            enabled = state.engineAvailable && !state.sendWaitsForModel && !state.rewriting, onClick = onRewrite,
        )
    }
    SheetHeading("Make")
    SheetRow("An image", HyleGlyph.IMAGE, onClick = onMakeImage)
    SheetRow("A video", HyleGlyph.PLAY, onClick = onMakeVideo)
    SheetRow("A 3D object", HyleGlyph.SOLID, onClick = onMake3d)
    SheetRow("Open a 3D file", HyleGlyph.FORWARD, onClick = onOpen3dFile)
}

/** Which model answers. This phone first, the cloud after it and marked, and how to get another. */
@Composable
fun ModelSheet(
    state: ChatUiState,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
    download: @Composable () -> Unit,
) = ChatSheet(onDismiss) {
    val real = state.models.filterNot { it.standIn }
    val here = real.filter { !it.watched }
    val cloud = real.filter { it.watched }
    if (here.isEmpty()) {
        Box(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) { download() }
    } else {
        SheetHeading("On this phone")
        if (state.canChoose) SheetRow(
            "Let this phone choose", HyleGlyph.LOOP, "A model here reads each message and picks who answers", trailing = if (state.choosing) { { InUse() } } else null,
            onClick = { onSelect(dev.fonebrew.data.Chooser.MODEL_ID) },
        )
        here.forEach { ModelRow(it, !state.choosing && it.id == state.activeModelId, onSelect) }
    }
    if (cloud.isNotEmpty()) {
        SheetHeading("In the cloud. What you send leaves this phone")
        state.free?.let { free ->
            SheetRow(
                "Whoever has a free allowance left", detail = free.line?.let { "Next: $it" } ?: dev.fonebrew.domain.cost.FreeAllowance.NOBODY, enabled = free.use != null,
                lead = { ModelMark(cloud = true, size = 11.dp) }, trailing = if (state.onFree) { { InUse() } } else null,
                onClick = { onSelect(dev.fonebrew.data.FreeAllowanceStore.MODEL_ID) },
            )
        }
        cloud.forEach { ModelRow(it, !state.onFree && it.id == state.activeModelId, onSelect) }
    }
    val standIns = state.models.filter { it.standIn }
    if (standIns.isNotEmpty()) {
        SheetHeading("Test build only")
        standIns.forEach { ModelRow(it, it.id == state.activeModelId, onSelect) }
    }
    Spacer(Modifier.height(8.dp))
    SheetRow("All models and keys", HyleGlyph.FORWARD, onClick = onManage)
}

@Composable
private fun ModelRow(m: ModelOption, active: Boolean, onSelect: (String) -> Unit) {
    val facts = listOfNotNull(
        if (m.standIn) "Repeats your message back" else null,
        m.sizeBytes?.let { "%.1f GB".format(it / 1_000_000_000.0) },
        if (m.standIn) null else "Reads about ${m.contextWindow * 3 / 4 / 1000 * 1000} words at once".takeIf { m.contextWindow >= 4096 },
        if (m.runnable) null else "Can't run yet",
    ).joinToString(". ")
    SheetRow(
        modelName(m.displayName), detail = facts.ifBlank { null }, enabled = m.runnable,
        lead = { if (!m.standIn) ModelMark(cloud = m.watched, size = 11.dp) },
        trailing = if (active) {
            { InUse() }
        } else null,
        onClick = { onSelect(m.id) },
    )
}

@Composable
private fun InUse() = Text("In use", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = LocalHyleColors.current.textHigh)

/** Everything about the conversation as a whole. */
@Composable
fun ConversationSheet(
    state: ChatUiState,
    colourWords: Boolean,
    onNewChat: () -> Unit,
    onIncognito: () -> Unit,
    onFind: () -> Unit,
    onTree: () -> Unit,
    /** Null where there is no Loops room to take it to. */
    onLoop: (() -> Unit)?,
    onVoices: () -> Unit,
    /** How many versions were named in this chat. */
    versions: Int,
    onVersions: () -> Unit,
    onCompact: () -> Unit,
    onInstruments: () -> Unit,
    /** What this chat has taken from the cloud and may take, in a line; null where that isn't kept. */
    spend: String?,
    onSpend: () -> Unit,
    onColourWords: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) = ChatSheet(onDismiss) {
    SheetRow("New chat", HyleGlyph.ADD, onClick = onNewChat)
    SheetRow("Incognito chat", detail = "Nothing in it is kept", onClick = onIncognito)
    if (state.steps.isNotEmpty()) {
        SheetRow("Find in this chat", HyleGlyph.SEARCH, onClick = onFind)
        SheetRow("See its branches", HyleGlyph.TREE, onClick = onTree)
        if (versions > 0) SheetRow("Versions you named", HyleGlyph.BOOKMARK, versions.toString(), onClick = onVersions)
        if (onLoop != null) SheetRow("Make a loop from this chat", HyleGlyph.LOOP, "Your model turns what you worked out here into steps", onClick = onLoop)
    }
    SheetRow(
        "Who answers", HyleGlyph.CELL,
        if (!state.councilEnabled) "One model"
        else listOfNotNull(if (state.modelDiversity) "Several models" else "Several voices", severalAnswersCost(state.modelDiversity)).joinToString("  ·  "),
        onClick = onVoices,
    )
    if (state.steps.isNotEmpty()) {
        SheetRow("What the model reads", HyleGlyph.INFO, contextFact(state), onClick = onInstruments)
        if (spend != null) SheetRow("What this chat may spend", HyleGlyph.GLOBE, spend, onClick = onSpend)
        SheetRow("Shorten this chat", HyleGlyph.FILTER, "Sums up the older part so more fits. You see it first", onClick = onCompact)
    }
    SheetRow(
        "Colour words by certainty", detail = "Where the model says how sure it was",
        trailing = { HyleOnOffToggle(colourWords, onColourWords, description = "Colour words by certainty") },
        onClick = { onColourWords(!colourWords) },
    )
}

/** "1,240 of 8,192 tokens", or null before anything has been counted. */
fun contextFact(state: ChatUiState): String? = state.context?.let {
    "%,d of %,d tokens used".format(it.usedTokens, it.window)
}

/** Everything one turn can do, grouped by what you want: use it, judge it, go another way, keep it. */
@Composable
fun TurnActionsSheet(
    step: PathView.Step,
    bookmarked: Boolean,
    grade: Int?,
    directive: CompactionDirective?,
    readingAloud: Boolean,
    readAloudAvailable: Boolean,
    onReadAloud: () -> Unit,
    onStopReadAloud: () -> Unit,
    onQuote: () -> Unit,
    onReply: () -> Unit,
    onConvertToTask: () -> Unit,
    onRate: (Int?) -> Unit,
    onToggleBookmark: () -> Unit,
    onAskDifferently: () -> Unit,
    onBranch: () -> Unit,
    onFork: () -> Unit,
    onSpawn: () -> Unit,
    onRewind: () -> Unit,
    onReRunWithModels: () -> Unit,
    /** Null when this turn was only ever written once. */
    onVersions: (() -> Unit)?,
    onMarkVersion: () -> Unit,
    onMarkChapter: () -> Unit,
    onStartSessionHere: () -> Unit,
    onCompactFromHere: () -> Unit,
    onSetFidelity: (Fidelity) -> Unit,
    onToggleMustInclude: () -> Unit,
    onFlag: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val c = LocalHyleColors.current
    var showRaw by remember { mutableStateOf(false) }
    // However this sheet closes, speech it started stops with it.
    DisposableEffect(Unit) { onDispose { onStopReadAloud() } }
    val assistant = step.node.role == TurnRole.ASSISTANT
    ChatSheet(onDismiss) {
        Text(
            step.node.content.trim(), style = MaterialTheme.typography.bodyMedium, color = c.textMid,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
        SheetRow("Copy text", HyleGlyph.COPY) {
            clipboard.setText(AnnotatedString(step.node.content))
            onDismiss()
        }
        SheetRow(
            if (readingAloud) "Stop reading" else "Read aloud", if (readingAloud) HyleGlyph.STOP else HyleGlyph.SPEAK,
            if (readAloudAvailable) null else "This phone has no offline voice installed",
            enabled = readAloudAvailable, onClick = if (readingAloud) onStopReadAloud else onReadAloud,
        )
        SheetRow("Reply to this", onClick = onReply)
        SheetRow("Quote in my message", onClick = onQuote)
        SheetRow("Make it a to-do", HyleGlyph.CHECK, onClick = onConvertToTask)
        SheetRow(if (bookmarked) "Remove bookmark" else "Bookmark", HyleGlyph.BOOKMARK, onClick = onToggleBookmark)
        if (assistant) {
            SheetHeading("How was this answer?")
            FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf(2 to "Keep as reference", 1 to "Useful", -1 to "Off", -2 to "Wrong").forEach { (g, label) ->
                    HyleChoicePill(grade == g, { onRate(if (grade == g) null else g) }, label)
                }
            }
        }
        SheetHeading("Go another way from here")
        if (onVersions != null) SheetRow("See its versions", HyleGlyph.COPY, "Every one, with any two side by side", onClick = onVersions)
        if (step.node.role == dev.fonebrew.domain.Role.USER) SheetRow("Change the question", detail = if (step.node.parentId == null) "Its words go back to the box, for a new chat. This one stays as it is" else "Its words go back to the box. This one stays on its own branch", onClick = onAskDifferently)
        SheetRow("Branch", HyleGlyph.TREE, "Same chat, different route", onClick = onBranch)
        SheetRow("Copy to a new chat", detail = "With everything before it", onClick = onFork)
        SheetRow("Start a new chat from a summary", onClick = onSpawn)
        SheetRow("Go back to here", detail = "Later turns stay on their own branch", onClick = onRewind)
        if (RoundtableSlot.isInstalled) SheetRow("Ask other models the same", onClick = onReRunWithModels)
        SheetHeading("Mark this place")
        SheetRow("Name this branch as a version", onClick = onMarkVersion)
        VersionSuggestSlot.content?.let { installed -> Box(Modifier.padding(horizontal = 24.dp)) { installed(step.node.id) } }
        SheetRow("Start a chapter here", onClick = onMarkChapter)
        SheetRow("Start a fresh session here", onClick = onStartSessionHere)
        SheetHeading("When this chat is shortened, keep this turn")
        FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            FIDELITY_WORDS.forEach { (f, label) -> HyleChoicePill(directive?.fidelity == f, { onSetFidelity(f) }, label) }
        }
        SheetRow(
            "Never drop it",
            trailing = { HyleOnOffToggle(directive?.mustInclude == true, { onToggleMustInclude() }, description = "Never drop it") },
            onClick = onToggleMustInclude,
        )
        SheetRow("Shorten the chat up to here", HyleGlyph.FILTER, onClick = onCompactFromHere)
        SheetHeading("More")
        SheetRow("Show the stored text", onClick = { showRaw = true })
        if (InvocationFeatures.FLAG_OUTPUT_ENABLED && assistant) SheetRow("Report this answer", onClick = onFlag)
    }
    if (showRaw) {
        ChatSheet({ showRaw = false }) {
            SheetTitle("Stored text")
            Text(step.node.content, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        }
    }
}

/** The four levels in words, best kept first. */
internal val FIDELITY_WORDS: List<Pair<Fidelity, String>> = listOf(
    Fidelity.F3 to "Word for word",
    Fidelity.F2 to "In detail",
    Fidelity.F1 to "One line",
    Fidelity.F0 to "Not at all",
)
