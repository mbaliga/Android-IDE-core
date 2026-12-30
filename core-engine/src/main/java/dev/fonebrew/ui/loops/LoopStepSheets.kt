// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleDropdownField
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.ConditionSyntax
import dev.fonebrew.domain.loop.LoopCondition
import dev.fonebrew.domain.loop.LoopParams
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.SearchWorkspaceTool
import dev.fonebrew.domain.loop.ToolNodes
import dev.fonebrew.domain.loop.ToolWords
import dev.fonebrew.domain.loop.authoring.ConditionDraft
import dev.fonebrew.domain.loop.authoring.ConditionKind
import dev.fonebrew.domain.loop.authoring.GatewayConditionPresenter
import dev.fonebrew.domain.loop.authoring.TouchConnectionGrammar
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.chat.SheetRow
import dev.fonebrew.ui.rooms.SettingsChoice
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import dev.fonebrew.ui.rooms.SettingsSwitch

/* The sheets a step opens on. Closing one keeps what was typed, whichever way it is closed: the editor's undo takes it back. */

@Composable
private fun SheetBody(title: String, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(title, style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh, modifier = Modifier.semantics { heading() })
    content()
}

/** One question in the middle of the page, the button that does it, and the way back. */
@Composable
internal fun LoopConfirmSheet(question: String, yes: String, onYes: () -> Unit, onBack: () -> Unit, notes: List<String> = emptyList()) {
    val c = LocalHyleColors.current
    ChatSheet(onBack) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(question, style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center)
            notes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center) }
            HylePill(yes, onYes, height = 56.dp)
            HylePill("Take me back", onBack, tone = HylePillTone.TEXT)
        }
    }
}

@Composable
internal fun SaveLoopSheet(initialName: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    ChatSheet(onDismiss) {
        SheetBody("Save this loop") {
            HyleField(name, { name = it }, label = "Name", modifier = Modifier.fillMaxWidth())
            HylePill("Save", { onSave(name.ifBlank { "Untitled loop" }) }, height = 56.dp, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Android may close the app any time after it leaves the screen, without another word. */
@Composable
internal fun WhenAppGoes(keep: () -> Unit) {
    val now by rememberUpdatedState(keep)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) now() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
}

/** What else can be done to a step, under its own page. */
@Composable
private fun StepActions(name: String, onConnect: () -> Unit, onDelete: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    loopNodeMenuItems().forEach { item ->
        when (item.id) {
            "connect" -> SheetRow(item.label, HyleGlyph.FORWARD, onClick = onConnect)
            "delete" -> SheetRow(item.label, HyleGlyph.DELETE, onClick = { asking = true })
        }
    }
    if (asking) LoopConfirmSheet("Delete $name?", "Delete", { asking = false; onDelete() }, { asking = false }, listOf("Its connections go with it. Undo brings it all back."))
}

/** The ways into and out of a step. Undo brings back one that was removed. */
@Composable
private fun StepWays(ways: List<StepWay>, onRemove: (LoopEdge) -> Unit, onChange: (LoopEdge) -> Unit) = Column(Modifier.fillMaxWidth()) {
    ways.forEach { way ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SettingsNote(way.words, Modifier.weight(1f))
            if (way.canChange) HylePill("Change", { onChange(way.edge) }, Modifier.semantics { contentDescription = "Change when: ${way.words}" }, tone = HylePillTone.TEXT)
            HylePill("Remove", { onRemove(way.edge) }, Modifier.semantics { contentDescription = "Remove: ${way.words}" }, tone = HylePillTone.TEXT)
        }
    }
}

/** A step a model does, or a choice: what it is called, what it is told, and which model does it. */
@Composable
internal fun StepSheet(
    node: LoopNode,
    runnable: List<ModelSpec>,
    ways: List<StepWay>,
    onRemoveWay: (LoopEdge) -> Unit,
    onChangeWay: (LoopEdge) -> Unit,
    /** Told on every way out of the sheet. */
    onChange: (name: String, instructions: String, modelId: String?, notes: Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
    onWriteLarge: () -> Unit,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(node.label) }
    var told by remember { mutableStateOf(node.systemPrompt) }
    var model by remember { mutableStateOf(node.modelId) }
    var notes by remember { mutableStateOf(node.provenanceExt.filterKeys { it in STEP_NOTE_KEYS }) }
    val choice = node.kind.name.contains("GATEWAY")
    fun keep() = onChange(name, told, model, notes.filterValues { it.isNotBlank() })
    WhenAppGoes(::keep)

    ChatSheet({ keep(); onDismiss() }) {
        SheetBody(node.label.ifBlank { if (node.kind == BpmnNodeKind.PARALLEL_GATEWAY) LoopWords.ALL_OF_THESE else if (choice) "Choice" else "Step" }) {
            HyleField(name, { name = it }, label = "Name", modifier = Modifier.fillMaxWidth())
            if (!choice) {
                HyleField(told, { told = it }, label = "What it should do", singleLine = false, modifier = Modifier.fillMaxWidth())
                if (told.length > LONG_TEXT) HylePill("Write it on a full page", { keep(); onWriteLarge() }, tone = HylePillTone.TEXT, glyph = HyleGlyph.EDIT)
                val names = listOf(ANY_MODEL) + runnable.map { (if (it.isOnDevice) "⌂ " else "☁ ") + it.displayName }
                HyleDropdownField(
                    value = names[runnable.indexOfFirst { it.id == model } + 1], options = names,
                    onSelect = { i -> model = if (i <= 0) null else runnable[i - 1].id }, label = "Model", modifier = Modifier.fillMaxWidth(),
                )
                StepNotes(notes) { notes = it }
            }
            StepWays(ways, onRemoveWay) { keep(); onChangeWay(it) }
            HylePill("Done", { keep(); onDismiss() }, height = 56.dp, modifier = Modifier.fillMaxWidth())
        }
        StepActions(node.label.ifBlank { "this step" }, { keep(); onConnect() }, onDelete)
    }
}

/** What the loop's file can say about a step that a run here doesn't act on, folded away until it is wanted. */
@Composable
private fun StepNotes(notes: Map<String, String>, onChange: (Map<String, String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val may = notes[NOTE_CHANGES]
    if (!open) {
        SettingsLink("Notes for whoever reads it", { open = true }, if (may == null) null else LoopWords.mayChange(may))
        return
    }
    SettingsSection("Notes for whoever reads it", info = "They stay with the loop and go along when you share it. A run here doesn't act on them: its own limits are set when you press Run.") {
        SettingsChoice("What it may change", LoopWords.MAY_CHANGE, may) { onChange(if (it == null) notes - NOTE_CHANGES else notes + (NOTE_CHANGES to it)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val digits = KeyboardOptions(keyboardType = KeyboardType.Number)
            HyleField(notes[NOTE_SECONDS].orEmpty(), { v -> onChange(notes + (NOTE_SECONDS to v.filter(Char::isDigit).take(5))) }, label = "Most seconds", modifier = Modifier.weight(1f), keyboardOptions = digits)
            HyleField(notes[NOTE_TRIES].orEmpty(), { v -> onChange(notes + (NOTE_TRIES to v.filter(Char::isDigit).take(2))) }, label = "Tries again", modifier = Modifier.weight(1f), keyboardOptions = digits)
        }
    }
}

/** For a step that names no model: a run gives it the first there is, or the one this phone chooses. */
internal const val ANY_MODEL = "Any model"
private const val NOTE_CHANGES = "sideEffectClass"
private const val NOTE_SECONDS = "timeoutSeconds"
private const val NOTE_TRIES = "maxRetries"
internal val STEP_NOTE_KEYS = setOf(NOTE_CHANGES, NOTE_SECONDS, NOTE_TRIES)

/** From here on a text is easier to write on a page of its own. */
internal const val LONG_TEXT = 200

/** A step that does something without a model: which thing, and what it needs to know. */
@Composable
internal fun ToolStepSheet(
    node: LoopNode,
    ways: List<StepWay>,
    onRemoveWay: (LoopEdge) -> Unit,
    onChangeWay: (LoopEdge) -> Unit,
    onChange: (name: String, toolExt: Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
) {
    val tools = remember { LoopTools.describeOnly.all }
    var toolId by remember { mutableStateOf(node.provenanceExt[ToolNodes.EXT_TOOL] ?: SearchWorkspaceTool.ID) }
    var name by remember { mutableStateOf(node.label) }
    var args by remember { mutableStateOf(ToolNodes.rawArgs(BpmnNode("x", BpmnNodeKind.SERVICE_TASK, ext = node.provenanceExt))) }
    val tool = tools.firstOrNull { it.id == toolId }
    fun keep() = onChange(name, ToolNodes.toExt(toolId, args))
    WhenAppGoes(::keep)

    ChatSheet({ keep(); onDismiss() }) {
        SheetBody(node.label.ifBlank { "Step" }) {
            HyleField(name, { name = it }, label = "Name", modifier = Modifier.fillMaxWidth())
            HyleDropdownField(
                value = tool?.label ?: "Something this version can't do", options = tools.map { it.label },
                onSelect = { i -> if (i >= 0 && tools[i].id != toolId) { toolId = tools[i].id; args = emptyMap() } }, label = "What it does", modifier = Modifier.fillMaxWidth(),
            )
            if (tool != null) {
                val (reaches, more) = LoopWords.reach(tool.sideEffect)
                tool.args.forEach { a -> ToolBlank(a.name, a.required, args) { args = it } }
                SettingsSection(reaches, info = more) {
                    // What a blank is filled with is only known when a run starts, so it is checked there.
                    if (args.values.any { LoopParams.placeholdersIn(it).isNotEmpty() }) SettingsNote("Run asks for the words in braces, and checks them then.")
                    else tool.validate(args)?.let { SettingsNote(ToolWords.problem(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                }
            }
            StepWays(ways, onRemoveWay) { keep(); onChangeWay(it) }
            HylePill("Done", { keep(); onDismiss() }, height = 56.dp, modifier = Modifier.fillMaxWidth())
        }
        StepActions(node.label.ifBlank { "this step" }, { keep(); onConnect() }, onDelete)
    }
}

@Composable
private fun ToolBlank(name: String, required: Boolean, args: Map<String, String>, onArgs: (Map<String, String>) -> Unit) {
    val sends = args["method"].equals("POST", ignoreCase = true)
    when (name) {
        "method" -> SettingsChoice(null, listOf(false to "Only ask", true to "Send something"), sends) { on -> onArgs(if (on) args + ("method" to "POST") else args - "method" - "body" - "contentType") }
        "contentType" -> if (sends) SettingsChoice("It is", listOf("text/plain" to "Plain text", "application/json" to "JSON"), args["contentType"] ?: "text/plain") { onArgs(args + ("contentType" to it)) }
        "target" -> SettingsChoice("Where", listOf("phone" to "This phone", "termux" to "Termux"), args["target"]?.lowercase() ?: "phone") { onArgs(args + ("target" to it)) }
        else -> if (name != "body" || sends) {
            val (label, hint) = LoopWords.blank(name)
            HyleField(
                args[name].orEmpty(), { onArgs(args + (name to it)) }, label = label, supportingText = hint, mandatory = required,
                singleLine = name != "body" && name != "command", modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The ways to say when a way out of a choice is taken. The first three are the names the runner knows. */
private enum class WayWhen(val name_: String?, val words: String) {
    APPROVED("approve", "It is approved"), NOT_APPROVED("refine", "It isn't approved"), OTHERWISE("else", "Nothing else fits"), TEST(null, "It passes a test"),
    /** A way that goes by something these can't say, like how often the loop has been round. */
    AS_IT_IS(null, "Leave it as it is");

    companion object {
        fun of(way: LoopEdge): WayWhen = if (way.condition.isNullOrBlank()) when (way.label?.trim()?.lowercase()) {
            "approve", "approved", "yes" -> APPROVED
            "refine", "reject", "no" -> NOT_APPROVED
            else -> OTHERWISE
        } else when (ConditionSyntax.parse(way.condition)) {
            null -> AS_IT_IS
            LoopCondition.Approved -> APPROVED
            LoopCondition.NotApproved -> NOT_APPROVED
            else -> TEST
        }
    }
}

/** Another way out of the choice being drawn from, to try an answer against. */
internal data class WayOut(val to: String, val edge: GatewayConditionPresenter.CandidateEdge)

/**
 * When a choice goes the way just drawn. Every change goes through [GatewayConditionPresenter], and trying
 * an answer asks the same policy a run does, so the page can't promise what a run wouldn't do.
 */
@Composable
internal fun WaySheet(
    fromId: String, toId: String, to: String, others: List<WayOut>, onDismiss: () -> Unit,
    /** The way as it is, and in words, when it is there already and only its when changes. */
    was: LoopEdge? = null, wasWords: String = "",
    onDone: (label: String?, condition: String?) -> Unit,
) {
    val before = remember { was?.let(WayWhen::of) }
    val testBefore = remember { ConditionDraft.from(was?.condition).takeIf { before == WayWhen.TEST } ?: ConditionDraft(ConditionKind.CONTAINS) }
    var chosen by remember { mutableStateOf(before ?: if (others.any { it.edge.label.equals("approve", ignoreCase = true) }) WayWhen.NOT_APPROVED else WayWhen.APPROVED) }
    var test by remember { mutableStateOf(testBefore) }
    var sample by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val condition = if (chosen == WayWhen.TEST) test.build() else null
    val ready = chosen != WayWhen.TEST || condition != null
    val label = chosen.name_ ?: condition?.let(LoopWords::shortTest).orEmpty()

    /** The drawn way with its name and test, ready to be looked at or added; null when it isn't allowed. */
    fun drawn(): TouchConnectionGrammar.ConnectionDraft? {
        val text = condition?.let(ConditionSyntax::format)
        var d = (GatewayConditionPresenter.chooseLabel(GatewayConditionPresenter.start(fromId, toId), label, text) as? TouchConnectionGrammar.Result.Advanced)?.draft ?: return null
        if (d.gatewayRequiresCondition) d = (GatewayConditionPresenter.defineCondition(d, text.orEmpty()) as? TouchConnectionGrammar.Result.Advanced)?.draft ?: return null
        return (GatewayConditionPresenter.requestPreview(d) as? TouchConnectionGrammar.Result.Advanced)?.draft
    }
    fun done() {
        // Left alone, it keeps the name and the test it came with.
        if (was != null && chosen == before && test == testBefore) { onDone(was.label, was.condition); return }
        val d = drawn()
        if (d == null || GatewayConditionPresenter.commit(d) !is TouchConnectionGrammar.Result.Advanced) problem = if (was == null) "That way can't be added." else "It can't be changed to that."
        else onDone(d.label, d.conditionExpression)
    }

    ChatSheet(onDismiss) {
        SheetBody("When does it go to $to?") {
            SettingsSection("When the last answer is like this", info = "An answer is approved when it begins with the word APPROVE, so tell the step before to begin that way when it is content. If nothing fits, the way for that is taken, or the first one there is.") {
                if (was != null && wasWords.isNotEmpty()) SettingsNote("Now it goes this way $wasWords.")
                SettingsChoice(null, WayWhen.entries.filter { it != WayWhen.AS_IT_IS || it == before }.map { it to it.words }, chosen) { chosen = it; problem = null }
                if (chosen == WayWhen.TEST) AnswerTest(test) { test = it }
            }
            if (ready && chosen != WayWhen.AS_IT_IS) TryAnAnswer(sample, { sample = it }, to, others) { drawn() }
            problem?.let { SettingsNote(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            HylePill(if (was == null) "Go this way" else "Done", ::done, enabled = ready, height = 56.dp, modifier = Modifier.fillMaxWidth())
            HylePill("Take me back", onDismiss, tone = HylePillTone.TEXT, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

/** One of the tests a run can make on an answer, and what it looks for. */
@Composable
private fun AnswerTest(draft: ConditionDraft, onChange: (ConditionDraft) -> Unit) {
    val kinds = ConditionKind.entries - ConditionKind.APPROVED - ConditionKind.NOT_APPROVED
    SettingsChoice(null, kinds.map { it to it.label.replaceFirstChar(Char::uppercase) }, draft.kind ?: ConditionKind.CONTAINS) { onChange(draft.copy(kind = it, text = if (it.takesNumber == draft.kind?.takesNumber) draft.text else "")) }
    val k = draft.kind ?: return
    if (k.takesText) HyleField(draft.text, { onChange(draft.copy(text = it.take(ConditionSyntax.MAX_TEXT))) }, label = "These words", modifier = Modifier.fillMaxWidth())
    if (k.takesNumber) {
        HyleField(
            draft.text, { onChange(draft.copy(text = it.filter(Char::isDigit).take(5))) }, label = "This many characters", modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
    if (k.hasCase) SettingsSwitch("Capitals matter", !draft.ignoreCase, { onChange(draft.copy(ignoreCase = !it)) })
}

@Composable
private fun TryAnAnswer(sample: String, onSample: (String) -> Unit, to: String, others: List<WayOut>, drawn: () -> TouchConnectionGrammar.ConnectionDraft?) {
    SettingsSection("Try an answer", info = "Write what the step before might say, and see which way it goes. A run makes the same check.") {
        HyleField(sample, onSample, label = "An answer", singleLine = false, modifier = Modifier.fillMaxWidth())
        val d = if (sample.isBlank()) null else drawn()
        if (d != null) {
            val key = GatewayConditionPresenter.previewFor(d, others.map { it.edge }, sample).chosenKey
            val goes = if (key == GatewayConditionPresenter.DRAFT_KEY) to else others.firstOrNull { it.edge.key == key }?.to
            SettingsNote(if (goes == null) "It would go nowhere." else "It would go to $goes.", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}
