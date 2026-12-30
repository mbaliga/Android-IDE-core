// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import com.asystemofcells.hyle.cells.HyleChoicePill
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopCommand
import dev.fonebrew.domain.loop.LoopCommands
import dev.fonebrew.domain.loop.LoopEvery
import dev.fonebrew.domain.loop.LoopParams
import dev.fonebrew.domain.loop.LoopPurpose
import dev.fonebrew.domain.loop.LoopSchedule
import dev.fonebrew.domain.loop.LoopTiming
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.RunCommandTool
import dev.fonebrew.domain.loop.RunPlan
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.domain.cost.MoneyText
import dev.fonebrew.ui.rooms.OverRoomPage
import dev.fonebrew.ui.rooms.SettingsChoice
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import dev.fonebrew.ui.rooms.SettingsSwitch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What Android allows, said once. */
internal const val TIMING_INFO =
    "Android picks the exact moment, often within half an hour and later when the phone is asleep or saving battery. A turn more than six hours late is skipped. " +
        "A long loop can be cut off if Fonebrew isn't open. After the phone restarts, open Fonebrew once so the times are kept."

/** When [loop] runs by itself, what it is told each time, and what it may spend. */
@Composable
internal fun LoopTimingSheet(loop: Loop, onDismiss: () -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val timings = container.loopsByThemselves
    val before = remember(loop.id) { timings.of(loop.id) }
    val graph = remember(loop.id) { loop.bpmnXml?.let { runCatching { BpmnArchive.read(it) }.getOrNull() } }
    val currency by container.pricingStore.currencyCode.collectAsState()
    val askToNotify = dev.fonebrew.ui.notice.rememberAskToNotify()
    val today = remember { LocalDate.now() }

    var every by remember { mutableStateOf(before?.every ?: LoopEvery.DAY) }
    var day by remember { mutableStateOf(before?.let { nearest(LocalDate.ofEpochDay(it.from), today) } ?: today) }
    var time by remember { mutableStateOf(before?.let { "%02d:%02d".format(Locale.ENGLISH, it.hour, it.minute) } ?: "08:00") }
    var values by remember { mutableStateOf(before?.params.orEmpty()) }
    var purpose by remember { mutableStateOf(before?.purpose.orEmpty()) }
    var limit by remember { mutableStateOf(MoneyText.of(before?.spendLimitMinor, currency)) }

    ChatSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Run ${loop.name.ifBlank { "this loop" }} by itself", style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh,
                modifier = Modifier.semantics { heading() },
            )
            if (graph == null) { SettingsNote("This loop has no steps yet."); return@Column }
            val own = remember { LoopPurpose.of(graph) }
            val objective = own.ifBlank { purpose }
            val cloud = remember { container.loopRunner.cloudModels(graph, container.loopRunner.models().sortedBy { !it.isOnDevice }, attended = false) }
            val priced = remember { cloud.all(container::isPriced) }
            val keys = remember(objective) { LoopParams.scan(graph, objective) }
            val at = LoopSchedule.time(time)
            val now = System.currentTimeMillis()
            val made = LoopTiming(
                loop.id, loop.name, every, at?.first ?: 0, at?.second ?: 0, (if (every == LoopEvery.ONCE || every == LoopEvery.WEEK) day else today).toEpochDay(),
                params = values.filterKeys { it in keys }, spendLimitMinor = MoneyText.toMinor(limit, currency).takeIf { cloud.isNotEmpty() },
                purpose = if (own.isBlank()) purpose.trim() else "",
            )
            // A yes to an address is asked for on the way. One to a command is settled here, so no turn is spent on a run that would stop at it.
            val asks = RunPlan.of(graph, LoopTools.describeOnly, made.params).toolUses.filter { it.toolId != RunCommandTool.ID }
            val commands = remember(made.params) { container.loopRunner.commandsOf(graph, made.params) }
            var yesTo by remember { mutableStateOf(container.loopCommandYes.keys(loop.id)) }
            val cannot = remember(made.params) { container.loopRunner.missingFor(commands) ?: container.loopRunner.unnamedCloud(graph) }

            // The loop itself stays as it is, so what is written here is kept with its time.
            if (own.isBlank()) HyleField(purpose, { purpose = it }, label = "What should it do each time?", singleLine = false, modifier = Modifier.fillMaxWidth())
            SettingsSection("When", info = TIMING_INFO) {
                SettingsChoice(null, LoopEvery.entries.map { it to it.label }, every, { every = it })
                if (every == LoopEvery.ONCE || every == LoopEvery.WEEK) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (0L..6L).map(today::plusDays).forEach { d -> HyleChoicePill(d == day, { day = d }, dayName(d, today, every)) }
                    }
                }
                HyleField(
                    time, { time = it.take(5) }, label = "At", modifier = Modifier.fillMaxWidth(), placeholder = "08:00",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
            }
            keys.forEach { key -> HyleField(values[key].orEmpty(), { values = values + (key to it) }, label = key.replace('_', ' '), modifier = Modifier.fillMaxWidth()) }
            if (cloud.isEmpty()) SettingsNote("⌂ It runs on this phone and costs nothing.")
            else {
                SettingsNote("☁ ${cloud.joinToString(", ") { it.displayName }} will get what its steps read, each time.")
                HyleField(
                    limit, { limit = it }, label = "Most each run may spend ($currency)", modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), error = MoneyText.problem(limit, currency),
                )
                if (!priced) SettingsNote("This model has no price yet, so a limit can't be kept and the run would stop. Set one in Settings, Models.")
            }
            LoopCommandsAsk(commands, commands.all { it.key in yesTo }) { on ->
                if (!on) commands.forEach { container.loopCommandYes.takeBack(loop.id, it) }
                yesTo = if (on) yesTo + commands.map { it.key } else yesTo - commands.map { it.key }.toSet()
            }
            if (asks.isNotEmpty()) SettingsNote("It stops at ${asks.map { it.nodeName }.distinct().joinToString(", ")} and waits for your yes. A notification says so.")

            val waits = when {
                LoopPurpose.missing(graph, objective) -> "It needs to know what it should do."
                at == null -> "Write the time like 08:00."
                keys.any { values[it].isNullOrBlank() } -> "It needs ${keys.filter { values[it].isNullOrBlank() }.joinToString(", ") { it.replace('_', ' ') }}."
                cannot != null -> cannot
                commands.any { it.key !in yesTo } -> "It needs your yes to what it runs."
                cloud.isNotEmpty() && made.spendLimitMinor == null -> "By itself, a cloud step needs a spending limit."
                LoopSchedule.next(made, now, ZoneId.systemDefault()) == null -> "That time has gone by."
                else -> null
            }
            SettingsNote(waits ?: LoopSchedule.line(made), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            HylePill("Save", { askToNotify(); container.loopCommandYes.allow(loop.id, commands); timings.set(made); onDismiss() }, enabled = waits == null, height = 56.dp, modifier = Modifier.fillMaxWidth())
            if (before != null) HylePill("Don't run it by itself", { timings.remove(loop.id); onDismiss() }, tone = HylePillTone.TEXT, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

/** The commands a loop runs each time, whole, and the yes that covers them from now on. */
@Composable
private fun LoopCommandsAsk(commands: List<LoopCommand>, allowed: Boolean, onAllow: (Boolean) -> Unit) {
    if (commands.isEmpty()) return
    SettingsSection("What it runs", info = KEPT_YES) {
        CommandsWhole(commands)
        SettingsSwitch(if (commands.size == 1) "Let it run this each time" else "Let it run these each time", allowed, onAllow)
    }
}

/** What stands between a loop and its next turn, if anything does: nobody said what it is for, a command that changed, or one whose yes was taken back. */
@Composable
private fun waitingFor(t: LoopTiming, loop: Loop): String? {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val yes by container.loopCommandYes.kept.collectAsState()
    return remember(t.params, t.purpose, loop.bpmnXml, yes) {
        val graph = loop.bpmnXml?.let { runCatching { BpmnArchive.read(it) }.getOrNull() } ?: return@remember null
        val commands = container.loopRunner.commandsOf(graph, t.params)
        LoopPurpose.refusal(graph, LoopPurpose.of(graph, t))?.let { "$it Choose Change to say it." } ?: container.loopRunner.missingFor(commands) ?: "It won't run until you say yes to what it runs. Choose Change to see it.".takeIf { LoopCommands.waiting(commands, container.loopCommandYes.keys(loop.id)).isNotEmpty() }
    }
}

/** Every loop that has a time, how the last one went, and a switch for each. */
@Composable
internal fun LoopTimingsScreen(onChange: (Loop) -> Unit, onBack: () -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val kept by container.loopsByThemselves.kept.collectAsState()
    val zone = remember { ZoneId.systemDefault() }
    OverRoomPage("Loops that run by themselves", onBack) {
        if (kept.isEmpty()) SettingsNote("None yet. Hold a loop in the list and choose Run by itself.")
        kept.sortedBy { LoopSchedule.next(it, System.currentTimeMillis(), zone) ?: Long.MAX_VALUE }.forEach { t ->
            SettingsSwitch(t.name.ifBlank { "Untitled loop" }, t.on, { container.loopsByThemselves.switch(t.loopId, it) })
            SettingsNote("${LoopSchedule.line(t)}. ${LoopSchedule.state(t, System.currentTimeMillis(), zone)}")
            container.loopStore.get(t.loopId)?.let { loop -> if (t.on) waitingFor(t, loop)?.let { SettingsNote(it) }; SettingsLink("Change", { onChange(loop) }) }
        }
        if (kept.isNotEmpty()) SettingsNote(TIMING_INFO, Modifier.padding(top = 20.dp))
    }
}

/** The next day that is the same day of the week as [day], for a weekly loop that began a while ago. */
private fun nearest(day: LocalDate, today: LocalDate): LocalDate = if (day >= today) day else (0L..6L).map(today::plusDays).first { it.dayOfWeek == day.dayOfWeek }

private fun dayName(d: LocalDate, today: LocalDate, every: LoopEvery): String = when {
    every == LoopEvery.WEEK -> DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH).format(d)
    d == today -> "Today"
    d == today.plusDays(1) -> "Tomorrow"
    else -> DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH).format(d)
}
