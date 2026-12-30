package dev.fonebrew.ui.develop.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.project.ProjectPart
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.ui.develop.AgentRunLogView
import dev.fonebrew.ui.develop.Hint
import dev.fonebrew.ui.develop.StartOver
import dev.fonebrew.ui.develop.WholePage
import dev.fonebrew.ui.develop.PutAway
import dev.fonebrew.ui.develop.WireButton
import dev.fonebrew.ui.rooms.SettingsLink
import java.util.Locale

/**
 * The agent reads and suggests; nothing is written until each change has been looked at and kept. This only
 * shows the run and what came of it: both belong to the app ([dev.fonebrew.data.ProjectSuggestions]), so
 * leaving the page ends neither.
 */
@Composable
internal fun SuggestPanel(c: ProjectController, project: ProjectRecord, ws: ProjectWorkspace, objective: String, modelId: String?, engine: EngineBadge?, spendLimitMinor: Long?) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val suggestions = container.projectSuggestions
    val work = suggestions.of(project)
    val now by work.state.collectAsState()
    val running by suggestions.running.collectAsState()
    val currency by container.pricingStore.currencyCode.collectAsState()
    val askToNotify = dev.fonebrew.ui.notice.rememberAskToNotify()
    var reviewing by remember { mutableStateOf(false) }
    var startingOver by remember { mutableStateOf(false) }

    fun go() {
        val id = modelId ?: return
        askToNotify()
        suggestions.start(project, objective.trim(), id, container.modelRegistry.byId(id)?.isOnDevice == true, AgentBudgets(maxSpendMinor = spendLimitMinor))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HylePill(
            if (now.busy) "Working" else "Suggest changes", enabled = running == null && !now.busy && objective.isNotBlank() && modelId != null,
            onClick = { if (now.waiting) startingOver = true else go() },
        )
        if (now.busy) WireButton("Stop", onClick = work::stop)
    }
    running?.takeIf { it.id != project.id }?.let { Spacer(Modifier.height(6.dp)); Hint("The agent is looking at ${it.name}. It takes one project at a time.") }
    if (now.busy) Hint("You can leave. It carries on, and what it suggests waits here for you.")
    now.status?.let { Spacer(Modifier.height(6.dp)); Hint(it) }
    if (now.waiting) now.ask?.objective?.takeIf { it != objective.trim() }?.let { Hint("You asked: $it") }
    val log = now.proposal?.log
    val money: (Long) -> String = { LocaleFormat.currencyMinor(it, currency, Locale.getDefault()) }
    if (now.steps.isEmpty() && log != null) AgentRunLogView(log, money)
    else if (now.steps.isNotEmpty()) (log?.engine ?: engine)?.let { AgentRunLogView(it, emptyList(), now.steps, now.totals, null, money) }
    if (now.waiting) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WireButton("Look at the changes", onClick = { reviewing = true })
        PutAway(work::clear)
    }
    now.proposal?.let { p -> dev.fonebrew.ui.ReportAnswer({ dev.fonebrew.domain.report.AnswerReport.ofChanges(p.rawModelOutput, p.changeSet, p.log?.engine?.name ?: engine?.name) }) }
    now.said.forEach { Hint(it) }
    LaunchedEffect(now.said) { if (now.said.isNotEmpty()) c.refresh() }

    if (startingOver) StartOver({ startingOver = false; go() }, { startingOver = false })
    if (reviewing) WholePage({ reviewing = false }) {
        dev.fonebrew.ui.ide.ReviewSheet(
            changeSet = now.proposal?.changeSet ?: ChangeSet(emptyList()), title = "What the agent suggests for ${project.name}", commitLabel = "Write to the project", busy = false,
            onCancel = { reviewing = false },
            onCommit = { approved ->
                reviewing = false
                if (approved.isEmpty) work.say("Nothing was ticked, so nothing was written.") else suggestions.write(project, approved)
            },
        )
    }
}

/** The way to what the agent is suggesting, or has suggested, for the projects that aren't [open]. */
@Composable
internal fun SuggestionsElsewhere(c: ProjectController, open: ProjectRecord?) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val projects by c.projects.collectAsState()
    val choices by container.agentChoices.state.collectAsState()
    for (p in projects) if (p.id != open?.id) key(p.id) {
        val now by container.projectSuggestions.of(p).state.collectAsState()
        if (now.busy || now.waiting) SettingsLink(
            if (now.busy) "The agent is looking for changes" else "The agent suggests changes",
            { container.agentChoices.set(choices.copy(works = false)); c.open(p, ProjectPart.AGENT) }, p.name,
        )
    }
}
