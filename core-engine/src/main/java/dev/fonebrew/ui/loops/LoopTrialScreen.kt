// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.docs.DocLoopKeys
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.LoopTrial
import dev.fonebrew.domain.loop.ToolSideEffect
import dev.fonebrew.domain.loop.TrialModel
import dev.fonebrew.domain.cost.MoneyText
import dev.fonebrew.ui.rooms.OverRoomPage
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A walk through a loop with nothing run: the way it would go, what each step is told, and the most it could take. */
@Composable
internal fun LoopTrialScreen(name: String, graph: BpmnGraph, objective: String, params: Map<String, String>, onBack: () -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val currency by container.pricingStore.currencyCode.collectAsState()
    val prices by container.pricingStore.book.collectAsState()
    val models = remember { container.loopRunner.models() }
    val trial by produceState<LoopTrial?>(null, graph, objective, params, prices) {
        value = withContext(Dispatchers.Default) {
            LoopTrial.of(
                graph, objective, params, LoopTools.describeOnly,
                modelOf = { node -> container.loopRunner.modelOf(node, models)?.let { TrialModel(it.displayName, it.isOnDevice, container.engineProvider.engineFor(it)?.tokenizerId) } },
                prices = prices,
                readsBesides = { node -> if (node.ext[DocLoopKeys.DOC_ID] == null) 0 else Grounding.budget(container.loopRunner.modelOf(node, models)?.contextWindow ?: 0, used = 900) },
                reads = { node -> container.loopRunner.reads(node, models) },
            )
        }
    }
    OverRoomPage("Trying out ${name.ifBlank { "this loop" }}", onBack) {
        val t = trial ?: return@OverRoomPage
        SettingsNote("Nothing ran. No model was asked and no step reached anything.")
        SettingsSection(
            "At most", info = "The longest way through, with every answer sent back as often as the loop allows. " +
                "The cost takes each answer to be about 700 words; a longer one costs more.",
        ) { SettingsNote(worst(t.worst, currency)) }
        SettingsSection("When it goes well", info = "The shortest way to the end. Words in square brackets stand in for answers it doesn't have yet.") {
            t.steps.forEachIndexed { i, s -> TrialStep(i + 1, s) }
            if (!t.reachedEnd) SettingsNote("It doesn't reach an end: ${t.ended}.")
        }
    }
}

@Composable
private fun TrialStep(n: Int, s: LoopTrial.Step) {
    val c = LocalHyleColors.current
    var open by remember(n) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("$n. ${s.name}", style = MaterialTheme.typography.titleMedium, color = c.textHigh, modifier = Modifier.semantics { heading() })
        val m = s.model
        SettingsNote(
            when {
                s.tool != null -> "${s.tool.sideEffect.glyph} " + when (s.tool.sideEffect) {
                    ToolSideEffect.NETWORK -> "Would reach ${s.tool.hosts.joinToString(", ").ifEmpty { "an address it is given" }}"
                    ToolSideEffect.EXECUTE -> "Would run a command, ${s.tool.argsSummary}"
                    ToolSideEffect.READ_LOCAL -> "Would look through your chats and notes, ${s.tool.argsSummary}"
                }
                m == null -> "No model to run it yet"
                m.onDevice -> "⌂ ${m.name}, on this phone"
                else -> "☁ ${m.name} would get everything below"
            },
        )
        s.document?.let { SettingsNote("Looks things up in $it") }
        if (s.instructions.isNotEmpty()) {
            if (open) SelectionContainer {
                Text("${s.instructions}\n\n${s.given}", style = MaterialTheme.typography.bodyMedium, color = c.textMid, modifier = Modifier.padding(vertical = 8.dp))
            }
            SettingsLink(if (open) "Hide what it is told" else "What it is told", { open = !open })
        }
    }
}

internal fun worst(w: LoopTrial.Worst, currency: String): String = buildString {
    append(if (w.steps == 1) "1 step" else "${w.steps} steps")
    if (w.endsOnlyAtLimit) append(", where the limit on steps ends it")
    append(". ")
    append(
        when {
            w.cloudSteps == 0 -> "All on this phone, so it costs nothing."
            w.costMinor == null -> "${w.cloudSteps} on a cloud model without a price, so what it costs isn't known. Prices are in Settings, Models."
            else -> "${w.cloudSteps} on a cloud model, about $currency ${MoneyText.of(w.costMinor, currency)}."
        },
    )
}
