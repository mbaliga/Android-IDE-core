package dev.fonebrew.ui.benchmark

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePanel
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.LocalModel
import dev.fonebrew.data.benchmark.BenchmarkController
import dev.fonebrew.data.benchmark.BenchmarkUiState
import dev.fonebrew.domain.benchmark.BenchmarkPlan
import dev.fonebrew.domain.benchmark.BenchmarkProgress
import dev.fonebrew.domain.benchmark.BenchmarkResult
import dev.fonebrew.domain.benchmark.BenchmarkTextExport
import dev.fonebrew.inference.toSpec

/**
 * Models-screen entry point: one card, one button. The benchmark itself lives in a full-screen
 * dialog so the existing Models layout is untouched. Nothing starts from here; the dialog opens
 * a screen that explains the run and waits for its own Start tap.
 */
@Composable
fun BenchmarkEntry(models: List<LocalModel>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    HylePanel(modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Column {
            Text("Speed test", style = MaterialTheme.typography.titleMedium)
            Text(
                "Measure how fast a downloaded model runs on this phone. Nothing runs until you tap Start.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            HylePill("Open the speed test", onClick = { open = true }, secondary = true)
        }
    }
    if (open) {
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) { BenchmarkScreen(models, onClose = { open = false }) }
        }
    }
}

@Composable
fun BenchmarkScreen(models: List<LocalModel>, onClose: () -> Unit) {
    val controller = (LocalContext.current.applicationContext as FonebrewApp).container.benchmarkController
    val state by controller.state.collectAsState()
    val history by controller.history.collectAsState()
    val plan = remember { BenchmarkPlan.default() }
    var selected by remember { mutableStateOf(models.firstOrNull()?.name) }
    val clipboard = LocalClipboardManager.current

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Speed test", style = MaterialTheme.typography.titleLarge)
            HylePill("Close", onClose, tone = HylePillTone.TEXT)
        }
        Spacer(Modifier.height(8.dp))
        when (val s = state) {
            is BenchmarkUiState.Running -> RunningPanel(s, controller)
            is BenchmarkUiState.Idle -> SetupPanel(models, selected, { selected = it }, plan, controller, s.refusal)
        }
        Spacer(Modifier.height(20.dp))
        Text("Results", style = MaterialTheme.typography.titleMedium)
        Text(
            BenchmarkResult.SCOPE_STATEMENT,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (history.isEmpty()) {
            Text("No results yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        } else {
            Spacer(Modifier.height(8.dp))
            HylePill(
                "Copy results as text",
                onClick = { clipboard.setText(AnnotatedString(BenchmarkTextExport.render(history))) },
                secondary = true,
            )
            Text(
                "Copies to your clipboard only. Nothing is sent anywhere.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            history.groupBy { it.modelFileName }.forEach { (model, runs) ->
                Spacer(Modifier.height(12.dp))
                Text(model, style = MaterialTheme.typography.titleSmall)
                runs.asReversed().forEach { ResultCard(it) }
            }
        }
    }
}

@Composable
private fun SetupPanel(
    models: List<LocalModel>,
    selected: String?,
    onSelect: (String) -> Unit,
    plan: BenchmarkPlan,
    controller: BenchmarkController,
    refusal: String?,
) {
    Text("What Start will do", style = MaterialTheme.typography.titleSmall)
    listOf(
        "Open the model you pick below. It has to be on this phone already.",
        "Ask it ${plan.prompts.size} questions ${plan.repeats} times each, ${plan.generationCount} answers in all, each up to ${plan.decodeTokens} tokens long. " +
            "A token is a word or a piece of one.",
        "Take some minutes. Larger models take longer.",
        "Warm the phone. It stops by itself if the phone gets too hot.",
        "Keep running with the screen off. You can Stop at any time.",
        "Stay on this phone. It downloads nothing and asks no cloud model.",
    ).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp)) }

    Spacer(Modifier.height(12.dp))
    Text("Model", style = MaterialTheme.typography.titleSmall)
    models.forEach { m ->
        com.asystemofcells.hyle.cells.HyleChoicePill(m.name == selected, { onSelect(m.name) }, m.name)
    }

    val spec = models.firstOrNull { it.name == selected }?.toSpec()
    val willUnload = spec != null && controller.wouldUnloadResidentModel(spec)
    if (willUnload) {
        Text(
            "A chat has a model open. It is closed first, which ends an answer it is still writing. It opens again when you go on with that chat.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    refusal?.let {
        Text("It didn't start. $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
    }
    Spacer(Modifier.height(8.dp))
    HylePill(
        if (willUnload) "Close the chat's model and start" else "Start",
        onClick = { spec?.let { controller.start(it, plan, unloadResidentModel = willUnload) } },
        enabled = spec != null,
    )
}

@Composable
private fun RunningPanel(s: BenchmarkUiState.Running, controller: BenchmarkController) {
    val p = s.progress
    val line = when (p.phase) {
        BenchmarkProgress.Phase.LOADING -> "Opening the model"
        BenchmarkProgress.Phase.GENERATING -> "Answering: ${p.promptLabel ?: ""}, ${p.completedGenerations + 1} of ${p.totalGenerations}"
        BenchmarkProgress.Phase.UNLOADING -> "Closing the model"
        BenchmarkProgress.Phase.DONE -> "Finishing"
    }
    Text(line, style = MaterialTheme.typography.bodyMedium)
    Text(
        "Heat: ${heat(p.thermal)}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LinearProgressIndicator(
        progress = { if (p.totalGenerations == 0) 0f else p.completedGenerations / p.totalGenerations.toFloat() },
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    )
    if (s.stopRequested) {
        Text("Stopping", style = MaterialTheme.typography.bodySmall)
    } else {
        HylePill("Stop", onClick = { controller.stop() }, secondary = true)
    }
}

private fun heat(l: dev.fonebrew.domain.benchmark.ThermalLevel?): String = when {
    l == null -> "unknown"
    l.ordinal == 0 -> "normal"
    l.ordinal <= 2 -> "warm"
    else -> "hot"
}

@Composable
private fun ResultCard(r: BenchmarkResult) {
    HylePanel(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column {
            Text("${r.outcome.glyph} ${r.outcome.label}", style = MaterialTheme.typography.titleSmall)
            r.outcomeDetail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(
                "Opened in ${BenchmarkTextExport.ms(r.loadMillis)}. Heat went from ${heat(r.thermalBefore)} to ${heat(r.thermalAfter)}, " +
                    "battery from ${BenchmarkTextExport.pct(r.batteryPercentBefore)} to ${BenchmarkTextExport.pct(r.batteryPercentAfter)}.",
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                "Memory in MB: ${BenchmarkTextExport.mb(r.pssKbBeforeLoad)} before, ${BenchmarkTextExport.mb(r.pssKbAfterLoad)} with the model open, " +
                    "${BenchmarkTextExport.mb(r.pssKbAfterGeneration)} at the end.",
                style = MaterialTheme.typography.labelSmall,
            )
            Spacer(Modifier.height(6.dp))
            r.summaries().forEach { s ->
                Text(
                    "${s.promptId}: the first word came after ${BenchmarkTextExport.ms(s.ttftMillis.median)}, then ${BenchmarkTextExport.num(s.decodeTokensPerSec.median)} tokens a second.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("The middle value of each. Copy the results as text for all of them.", style = MaterialTheme.typography.labelSmall)
        }
    }
}
