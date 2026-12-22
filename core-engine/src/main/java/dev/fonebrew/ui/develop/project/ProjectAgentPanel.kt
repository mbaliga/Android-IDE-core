package dev.fonebrew.ui.develop.project

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.cells.HyleField
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.AgentRepoRunner
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.agent.ConsentGate
import dev.fonebrew.domain.agent.ConsentRequest
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.project.ProjectAgentRepo
import dev.fonebrew.domain.project.ProjectEditApplier
import dev.fonebrew.domain.project.ProjectGitTools
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.ui.develop.Hint
import dev.fonebrew.ui.develop.WireButton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

/**
 * The agent, pointed at THIS project instead of a remote host. It reads the working tree through
 * the project workspace, proposes changes for per-hunk review, and applies approved hunks through
 * the same [dev.fonebrew.domain.project.DocumentSession] save path the editor uses. Its Git tools
 * (status, stage, commit, pull, push) ask for your approval on every call - nothing is committed,
 * pulled or pushed unseen, and discard / force-push / abort are not offered to it at all.
 * A cloud model is a watched object: the files it reads leave the device.
 */
@Composable
fun ProjectAgentPanel(c: ProjectController, project: ProjectRecord, ws: ProjectWorkspace) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val runner = container.agentRepoRunner
    val scope = rememberCoroutineScope()
    val runnable = remember { container.modelRegistry.allSpecs().filter { container.engineProvider.isRunnable(it) } }

    var objective by remember { mutableStateOf("") }
    var modelId by remember { mutableStateOf(dev.fonebrew.domain.agent.AgentModelDefault.defaultModelId(runnable)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var proposal by remember { mutableStateOf<AgentRepoRunner.Proposal?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var cancel by remember { mutableStateOf<CancelToken?>(null) }
    var consent by remember { mutableStateOf<Pair<ConsentRequest, CompletableDeferred<Boolean>>?>(null) }
    val applied = remember { mutableStateListOf<String>() }
    val steps = remember { mutableStateListOf<String>() }

    Text("Agent on ${project.name}", style = MaterialTheme.typography.titleSmall)
    Hint("It reads this project, proposes changes you review hunk by hunk, and can use Git - each Git action asks you first.")
    if (runnable.isEmpty()) { Hint("No model to run yet. Download one or add a cloud provider in Settings, Models."); return }
    Spacer(Modifier.height(6.dp))
    HyleField(objective, { objective = it }, label = "Objective", singleLine = false, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        runnable.forEach { s -> WireButton((if (s.isOnDevice) "⌂ " else "☁ ") + s.displayName, selected = s.id == modelId, enabled = !busy, onClick = { modelId = s.id }) }
    }
    runnable.firstOrNull { it.id == modelId }?.let { Hint(EngineBadge(it.displayName, cloud = !it.isOnDevice).let { b -> "${b.glyph} ${b.label}" }) }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WireButton(if (busy) "Working…" else "Run", enabled = !busy && objective.isNotBlank() && modelId != null, onClick = {
            val mid = modelId ?: return@WireButton
            val token = CancelToken(); cancel = token; busy = true; proposal = null; applied.clear(); steps.clear(); status = "running…"
            scope.launch {
                val gate = ConsentGate { req ->
                    val d = CompletableDeferred<Boolean>(); consent = req to d
                    try { d.await() } finally { consent = null }
                }
                val result = try {
                    runner.runAgentOn(
                        ProjectAgentRepo(ws), objective, emptyList(), mid, AgentBudgets(), token,
                        object : AgentObserver {
                            override fun onStepStart(number: Int) { status = "step $number…" }
                            override fun onStep(step: AgentStep, totals: dev.fonebrew.domain.agent.RunTotals) { steps += "step ${step.number}: ${step.calls.joinToString { it.tool ?: "?" }}" }
                        },
                        gate,
                        subject = AgentRepoRunner.Subject(project.name),
                    ) { reg ->
                        ProjectGitTools.register(reg, container.projectGit, c.path(project)) { container.gitAccessStore.identity() }
                        dev.fonebrew.domain.project.ProjectRunTools.register(reg, container.commandService)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { busy = false; throw e }
                result.fold(
                    { p -> proposal = p; status = "done - ${p.changeSet.effective.size} change(s) proposed"; c.refresh() },
                    { status = "failed: ${it.message}" },
                )
                busy = false; cancel = null
            }
        })
        if (busy) WireButton("■ Stop", onClick = { cancel?.cancel(); consent?.second?.complete(false) })
    }
    status?.let { Hint(it) }
    steps.forEach { Hint(it) }

    consent?.let { (req, answer) ->
        Spacer(Modifier.height(6.dp))
        HylePanel(Modifier.fillMaxWidth()) {
            Text("The agent wants to run ${req.tool}", style = MaterialTheme.typography.titleSmall)
            Hint("Effect: ${req.effect.name.lowercase().replace('_', ' ')}  ·  ${req.argsSummary}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HylePill("Allow this once", onClick = { answer.complete(true) })
                HylePill("Refuse", secondary = true, onClick = { answer.complete(false) })
            }
        }
    }

    proposal?.let { p ->
        Spacer(Modifier.height(6.dp))
        if (applied.isEmpty()) WireButton("Review ${p.changeSet.effective.size} change(s) ▸", enabled = !p.changeSet.isEmpty, onClick = { reviewing = true })
        applied.forEach { Hint(it) }
    }
    if (reviewing) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { reviewing = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                dev.fonebrew.ui.ide.ReviewSheet(
                    changeSet = proposal?.changeSet ?: ChangeSet(emptyList()),
                    title = "Review - agent changes to ${project.name}",
                    commitLabel = "Apply to the project",
                    busy = false,
                    onCancel = { reviewing = false },
                    onCommit = { approved ->
                        reviewing = false
                        if (approved.isEmpty) { status = "nothing approved; nothing was changed" }
                        else {
                            val results = ProjectEditApplier(ws, container.draftJournal).apply(approved)
                            val done = results.filterIsInstance<ProjectEditApplier.Result.Applied>().map { it.path }.toSet()
                            runner.recordApplied(proposal?.recordId, approved, dev.fonebrew.domain.record.AgentRunRecording.written(approved).filter { it.path in done })
                            applied.clear()
                            results.forEach { r ->
                                applied += when (r) {
                                    is ProjectEditApplier.Result.Applied -> "✓ ${r.path}"
                                    is ProjectEditApplier.Result.Stale -> "✗ ${r.path} - changed since the agent read it; nothing written"
                                    is ProjectEditApplier.Result.Failed -> "✗ ${r.path} - ${r.reason}"
                                }
                            }
                            c.refresh()
                        }
                    },
                )
            }
        }
    }
}
