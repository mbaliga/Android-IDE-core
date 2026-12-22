package dev.fonebrew.ui.develop.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.AgentRepoRunner
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.project.ProjectAgentRepo
import dev.fonebrew.domain.project.ProjectEditApplier
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.ui.develop.AgentRunLogView
import dev.fonebrew.ui.develop.Hint
import dev.fonebrew.ui.develop.WireButton
import kotlinx.coroutines.launch

/** The agent reads and suggests; nothing is written until each change has been looked at and kept. */
@Composable
internal fun SuggestPanel(c: ProjectController, project: ProjectRecord, ws: ProjectWorkspace, objective: String, modelId: String?, engine: EngineBadge?, spendLimitMinor: Long?) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val runner = container.agentRepoRunner
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var cancel by remember { mutableStateOf<CancelToken?>(null) }
    var proposal by remember { mutableStateOf<AgentRepoRunner.Proposal?>(null) }
    var totals by remember { mutableStateOf(RunTotals()) }
    var reviewing by remember { mutableStateOf(false) }
    val steps = remember { mutableStateListOf<AgentStep>() }
    val applied = remember { mutableStateListOf<String>() }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HylePill(if (cancel != null) "Working" else "Suggest changes", enabled = cancel == null && objective.isNotBlank() && modelId != null, onClick = {
            val id = modelId ?: return@HylePill
            val token = CancelToken(); cancel = token; proposal = null; applied.clear(); steps.clear(); status = "Starting"
            scope.launch {
                try {
                    runner.runAgentOn(
                        ProjectAgentRepo(ws), objective, emptyList(), id, AgentBudgets(maxSpendMinor = spendLimitMinor), token,
                        object : AgentObserver {
                            override fun onStepStart(number: Int) { status = "Step $number" }
                            override fun onStep(step: AgentStep, totals_: RunTotals) { steps += step; totals = totals_ }
                        },
                        subject = AgentRepoRunner.Subject(project.name),
                    ).fold(
                        { p -> proposal = p; val n = p.changeSet.effective.size; status = if (n == 0) "It suggests no changes." else "It suggests $n change${if (n == 1) "" else "s"}." },
                        { status = "It stopped: ${it.message}" },
                    )
                } finally { cancel = null }
            }
        })
        if (cancel != null) WireButton("Stop", onClick = { cancel?.cancel() })
    }
    status?.let { Spacer(Modifier.height(6.dp)); Hint(it) }
    if (steps.isNotEmpty() && engine != null) AgentRunLogView(engine, emptyList(), steps, totals, null) { it.toString() }
    proposal?.let { p -> if (applied.isEmpty() && !p.changeSet.isEmpty) WireButton("Look at the changes", onClick = { reviewing = true }) }
    applied.forEach { Hint(it) }

    if (reviewing) androidx.compose.ui.window.Dialog({ reviewing = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            dev.fonebrew.ui.ide.ReviewSheet(
                changeSet = proposal?.changeSet ?: ChangeSet(emptyList()), title = "What the agent suggests for ${project.name}", commitLabel = "Write to the project", busy = false,
                onCancel = { reviewing = false },
                onCommit = { approved ->
                    reviewing = false
                    if (approved.isEmpty) status = "Nothing was ticked, so nothing was written."
                    else {
                        val results = ProjectEditApplier(ws, container.draftJournal(project)).apply(approved)
                        val done = results.filterIsInstance<ProjectEditApplier.Result.Applied>().map { it.path }.toSet()
                        runner.recordApplied(proposal?.recordId, approved, dev.fonebrew.domain.record.AgentRunRecording.written(approved).filter { it.path in done })
                        applied.clear()
                        results.forEach { r ->
                            applied += when (r) {
                                is ProjectEditApplier.Result.Applied -> "✓ ${r.path}"
                                is ProjectEditApplier.Result.Stale -> "✗ ${r.path} changed since the agent read it, so nothing was written"
                                is ProjectEditApplier.Result.Failed -> "✗ ${r.path}: ${r.reason}"
                            }
                        }
                        c.refresh()
                    }
                },
            )
        }
    }
}
