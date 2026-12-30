// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopCommand
import dev.fonebrew.domain.loop.LoopParams
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.RunCommandTool
import dev.fonebrew.domain.loop.RunConfirmation
import dev.fonebrew.domain.loop.RunConfirmationPresenter
import dev.fonebrew.domain.loop.RunPlan
import dev.fonebrew.domain.loop.ToolSideEffect
import dev.fonebrew.domain.loop.ToolWords
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.develop.SpendLimitField
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import dev.fonebrew.ui.rooms.SettingsSwitch

/** What a loop asks for before it can start, as the person fills it in. */
internal data class RunAnswers(val params: Map<String, String>, val budget: LoopBudget?, val confirmation: RunConfirmation, val commands: List<LoopCommand>)

/**
 * The last look before a loop runs: what it needs to be told, what it will reach, and what it may spend.
 * Run stays off until the loop has everything and, with a cloud step, until the spending is settled.
 */
@Composable
internal fun RunSheet(
    name: String,
    /** The saved loop's id, or null for one that isn't saved. */
    loopId: String?,
    graph: BpmnGraph,
    objective: String,
    lastConfirmedHosts: Set<String>?,
    imported: Boolean,
    onDismiss: () -> Unit,
    onTry: (Map<String, String>) -> Unit,
    onRun: (RunAnswers) -> Unit,
) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val choices by container.agentChoices.state.collectAsState()
    val currency by container.pricingStore.currencyCode.collectAsState()
    val cloud = remember(graph) { container.loopRunner.cloudModels(graph) }
    val priced = remember(cloud) { cloud.all(container::isPriced) }
    val keys = remember(graph) { LoopParams.scan(graph, objective) }

    var values by remember { mutableStateOf(emptyMap<String, String>()) }
    var steps by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }

    // The plan follows what is typed, and any change takes the yes back: what was agreed to is what runs.
    val params = values.filterValues { it.isNotBlank() }
    val missing = keys.filter { it !in params }
    val plan = RunPlan.of(graph, LoopTools.describeOnly, params)
    val sheet = RunConfirmationPresenter.present(plan, lastConfirmedHosts, imported, cloud.isNotEmpty())
    val settled = cloud.isEmpty() || choices.spendingSettled
    val commands = remember(params) { container.loopRunner.commandsOf(graph, params) }
    // A yes to a command is kept. One to an address, or to looking through this phone, is asked for each time.
    val saidBefore = commands.isNotEmpty() && commands.all { it.key in container.loopCommandYes.keys(loopId) } && plan.toolUses.all { it.toolId == RunCommandTool.ID }
    val cannot = remember(params) { container.loopRunner.missingFor(commands) }

    ChatSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Run ${name.ifBlank { "this loop" }}", style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh, modifier = Modifier.semantics { heading() })
            keys.forEach { key ->
                HyleField(values[key].orEmpty(), { values = values + (key to it); confirmed = false }, label = key.replace('_', ' '), singleLine = false, modifier = Modifier.fillMaxWidth())
            }
            RunConfirmationBlock(sheet, commands, askNoMore = saidBefore, kept = loopId != null, confirmed, { confirmed = it })
            if (cloud.isNotEmpty()) {
                SettingsNote("☁ ${cloud.joinToString(", ") { it.displayName }} will get what its steps read.")
                SpendLimitField(choices.spendLimitMinor, choices.noSpendLimit, currency, priced) { limit, none ->
                    container.agentChoices.set(choices.copy(spendLimitMinor = limit, noSpendLimit = none))
                }
            }
            SettingsSection("Other limits", info = "A limit is looked at before each step, so a step that has begun is finished. No run takes more than 24 steps.") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    val digits = KeyboardOptions(keyboardType = KeyboardType.Number)
                    HyleField(steps, { steps = it.filter(Char::isDigit).take(3) }, label = "Most steps", modifier = Modifier.weight(1f), keyboardOptions = digits)
                    HyleField(minutes, { minutes = it.filter(Char::isDigit).take(4) }, label = "Most minutes", modifier = Modifier.weight(1f), keyboardOptions = digits)
                }
                SettingsSwitch(
                    "Check that it stays on the task", choices.askJudge, { container.agentChoices.set(choices.copy(askJudge = it)) },
                    info = "Fonebrew always watches for a loop that repeats itself or goes back and forth, and asks you. " +
                        "With this on, a model on this phone is also asked now and then whether the work is still what you asked for. That takes time and battery.",
                )
                SettingsLink("Try it out first", { onTry(params) }, "No model, no cost")
            }
            val waits = when {
                missing.isNotEmpty() -> "Run waits for ${missing.joinToString(", ") { it.replace('_', ' ') }}."
                sheet.blocked -> "It can't run in this version of Fonebrew."
                cannot != null -> cannot
                sheet.needed && !confirmed && !saidBefore -> "Run waits for your yes to what it reaches."
                !settled -> "Run waits for a spending limit, or No limit."
                else -> null
            }
            if (waits != null) SettingsNote(waits, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            HylePill(
                "Run", {
                    val budget = LoopBudget(
                        maxSteps = steps.toIntOrNull(), maxWallMs = minutes.toLongOrNull()?.times(60_000L),
                        maxSpendMinor = choices.spendLimitMinor.takeIf { cloud.isNotEmpty() && !choices.noSpendLimit },
                    )
                    onRun(RunAnswers(params, budget.takeIf { !it.isEmpty }, if (sheet.needed) RunConfirmation.accepting(plan) else RunConfirmation.NONE, commands))
                },
                enabled = waits == null, height = 56.dp, glyph = HyleGlyph.PLAY, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** A run that has stopped to ask. */
@Composable
internal fun LoopQuestionPanel(q: LoopQuestion, onAnswer: (Boolean) -> Unit) = HylePanel(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
    when (q) {
        is LoopQuestion.Course -> {
            Text(q.sign.kind.label, style = MaterialTheme.typography.titleSmall)
            SettingsNote(q.sign.detail)
            Answers("Stop here", { onAnswer(false) }, "Let it go on", { onAnswer(true) })
        }
        is LoopQuestion.Cloud -> {
            Text("Use ${q.model} in the cloud?", style = MaterialTheme.typography.titleSmall)
            SettingsNote("☁ This phone chose it for ${ToolWords.list(q.steps)}. ${q.why}".trim())
            SettingsNote("It would get what its steps read.")
            Answers("Use it", { onAnswer(true) }, "Keep it on this phone", { onAnswer(false) })
        }
        is LoopQuestion.Step -> {
            Text("${q.use.sideEffect.glyph} ${q.use.nodeName}", style = MaterialTheme.typography.titleSmall)
            SettingsNote(
                when (q.use.sideEffect) {
                    ToolSideEffect.NETWORK -> "It wants to reach ${q.use.hosts.joinToString(", ")}."
                    ToolSideEffect.EXECUTE -> "It wants to run this command. A yes is for this one only."
                    ToolSideEffect.READ_LOCAL -> "It wants to look through your chats and notes, ${q.use.argsSummary}"
                },
            )
            q.use.detail?.let { CommandWhole(it) }
            Answers("Allow", { onAnswer(true) }, "Stop here", { onAnswer(false) })
        }
        is LoopQuestion.Key -> {
            Text("May what ${q.found.step} gave back go to the cloud?", style = MaterialTheme.typography.titleSmall)
            SettingsNote("Something in it looks like a key or a password. ${q.found.model} runs in the cloud and would get all of it. If you keep it here, the loop goes on without it in the cloud.")
            // It can be very long, and the rest of the page has to stay in reach.
            Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) { CommandWhole(q.found.text) }
            Answers("Keep it here", { onAnswer(false) }, "Let it go", { onAnswer(true) })
        }
    }
}

@Composable
private fun Answers(first: String, onFirst: () -> Unit, other: String, onOther: () -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HylePill(first, onFirst)
        HylePill(other, onOther, tone = HylePillTone.TEXT)
    }
