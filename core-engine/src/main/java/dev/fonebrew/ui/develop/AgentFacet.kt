package dev.fonebrew.ui.develop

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.ContextPick
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.format.LocaleFormat
import java.util.Locale

/**
 * The multi-step agent tab (docs/design/agent-multistep.md). Pick the target and the engine,
 * optionally seed context from the repo tree, set the step cap, Run. The agent only reads and
 * proposes; every step is logged live; the proposal goes through per-hunk review; the user then
 * chooses where it goes. All of it is review-first. Network, generation and feel are owner-verified.
 */
@Composable
fun AgentFacet() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val runner = container.agentRepoRunner
    val work = container.agentWork
    val now by work.state.collectAsState()
    val askToNotify = dev.fonebrew.ui.notice.rememberAskToNotify()
    val runnable = remember { container.modelRegistry.allSpecs().filter { container.engineProvider.isRunnable(it) } }
    val currencyCode by container.pricingStore.currencyCode.collectAsState()
    val format: (Long) -> String = { LocaleFormat.currencyMinor(it, currencyCode, Locale.getDefault()) }

    var objective by rememberSaveable { mutableStateOf(now.ask?.objective.orEmpty()) }
    var modelId by remember { mutableStateOf(dev.fonebrew.domain.agent.AgentModelDefault.defaultModelId(runnable)) }
    var maxSteps by remember { mutableStateOf(AgentBudgets.DEFAULT_STEPS) }
    val picks = remember { mutableStateListOf<ContextPick>() }
    val status = now.status
    val proposal = now.proposal
    val approved = now.approved
    val busy = now.busy
    var reviewing by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }

    val hosts by container.gitHostStore.hosts.collectAsState()
    var chosenId by remember { mutableStateOf(runner.chosenHostId) }
    val target = dev.fonebrew.domain.git.AgentTarget.resolve(hosts, chosenId)
    val resolvedHost = (target as? dev.fonebrew.domain.git.AgentTarget.Resolution.Resolved)?.host
    val targetLabel = resolvedHost?.let { dev.fonebrew.domain.git.AgentTarget.label(it) }

    if (hosts.isEmpty()) {
        Hint("Connect a Git host in Settings, Dev. The agent then reads your repository and proposes changes for you to review.")
        return
    }
    dev.fonebrew.ui.rooms.SettingsSection(
        "Ask for a change",
        info = "The agent reads and searches your repository, then proposes changes. It never writes by itself: you go through " +
            "each change, then choose where it goes.",
    ) {}
    if (runnable.isEmpty()) {
        Spacer(Modifier.height(6.dp))
        Hint("No model to run yet. Download one or add a cloud provider in Settings, Models.")
        return
    }
    Spacer(Modifier.height(8.dp))
    if (hosts.size > 1) {
        Text("Git host", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            hosts.forEach { h ->
                WireButton(
                    dev.fonebrew.domain.git.AgentTarget.label(h),
                    selected = h.id == resolvedHost?.id, enabled = !busy,
                    onClick = { chosenId = h.id; runner.chosenHostId = h.id; picks.clear(); work.clear() },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
    Hint(targetLabel?.let { "Reads from $it" } ?: "Several Git hosts are connected. Choose which one the agent should read.")
    Spacer(Modifier.height(6.dp))
    com.asystemofcells.hyle.cells.HyleField(objective, { objective = it }, label = "What should change?", singleLine = false, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    Text("Model", style = MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        runnable.forEach { s ->
            WireButton((if (s.isOnDevice) "⌂ " else "☁ ") + s.displayName.removePrefix("☁").trim(), selected = s.id == modelId, enabled = !busy, onClick = { modelId = s.id })
        }
    }
    val spec = runnable.firstOrNull { it.id == modelId }
    spec?.let { Hint(EngineBadge(it.displayName.removePrefix("☁").trim(), cloud = !it.isOnDevice).let { b -> "${b.glyph} ${b.label}" }) }
    if (spec == null && dev.fonebrew.domain.agent.AgentModelDefault.needsExplicitCloudChoice(runnable)) {
        Hint("No on-device model is available. Choosing a ☁ model sends the files the agent reads to that provider - pick one to continue.")
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("Step cap: $maxSteps (max ${AgentBudgets.HARD_MAX_STEPS})", style = MaterialTheme.typography.labelMedium)
        WireButton("−", enabled = !busy && maxSteps > 1, onClick = { maxSteps-- })
        WireButton("+", enabled = !busy && maxSteps < AgentBudgets.HARD_MAX_STEPS, onClick = { maxSteps++ })
    }
    Spacer(Modifier.height(6.dp))
    if (!busy) AgentContextPicker(if (resolvedHost != null) runner.repoView() else null, picks, spec?.contextWindow ?: 4096)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WireButton(
            if (busy) "Working…" else "Run",
            enabled = !busy && objective.isNotBlank() && modelId != null && resolvedHost != null,
            onClick = {
                val mid = modelId ?: return@WireButton
                showLog = true
                askToNotify()
                work.start(
                    dev.fonebrew.data.AgentWork.Ask(
                        objective, picks.toList(), mid,
                        onDevice = container.modelRegistry.byId(mid)?.isOnDevice == true,
                        budgets = AgentBudgets(maxSteps = maxSteps),
                    ),
                )
            },
        )
        if (busy) WireButton("Stop", onClick = work::stop)
    }
    if (busy) Hint("You can leave. It carries on, and the changes wait here for you.")
    status?.let { Spacer(Modifier.height(8.dp)); Hint(it) }
    val badge = spec?.let { EngineBadge(it.displayName.removePrefix("☁").trim(), cloud = !it.isOnDevice) }
    if (busy && badge != null) AgentRunLogView(badge, emptyList(), now.steps, now.totals, null, format)
    proposal?.let { p ->
        Spacer(Modifier.height(6.dp))
        p.log?.let { log ->
            WireButton(if (showLog) "Hide the steps" else "Show the steps", onClick = { showLog = !showLog })
            if (showLog) AgentRunLogView(log, format)
        }
        if (approved == null) WireButton("Look at the changes", enabled = !p.changeSet.isEmpty, onClick = { reviewing = true })
    }

    val ap = approved
    if (ap != null && resolvedHost != null && !ap.isEmpty) {
        Spacer(Modifier.height(10.dp))
        AgentPublishSheet(
            runner, resolvedHost, ap, now.ask?.objective ?: objective,
            proposal?.log?.engine ?: badge ?: EngineBadge("unknown", cloud = false),
            proposal?.rawModelOutput,
            recordId = proposal?.recordId,
            onDone = { work.clear() },
        )
    }

    if (reviewing) {
        val p = proposal
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { reviewing = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                dev.fonebrew.ui.ide.ReviewSheet(
                    changeSet = p?.changeSet ?: ChangeSet(emptyList()),
                    title = "Review - agent changes" + (targetLabel?.let { " from $it" } ?: ""),
                    commitLabel = "Approve, then choose where it goes",
                    busy = false,
                    onCancel = { reviewing = false },
                    onCommit = { a -> if (a.isEmpty) work.say("Nothing approved, so nothing was sent.") else work.approve(a); reviewing = false },
                )
            }
        }
    }
}
