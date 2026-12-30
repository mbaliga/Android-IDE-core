package dev.fonebrew.ui.develop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import dev.fonebrew.domain.cost.CloudSpend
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
    // While it works, the one that works. A cloud model is never picked again for a new run by itself.
    var modelId by remember { mutableStateOf(now.ask?.takeIf { a -> (now.busy || a.onDevice) && runnable.any { it.id == a.modelId } }?.modelId ?: dev.fonebrew.domain.agent.AgentModelDefault.defaultModelId(runnable, ::bytesOf)) }
    var maxSteps by rememberSaveable { mutableStateOf(AgentBudgets.DEFAULT_STEPS) }
    val picks = remember { mutableStateListOf<ContextPick>() }
    val status = now.status
    val proposal = now.proposal
    val approved = now.approved
    val busy = now.busy
    var reviewing by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var startingOver by remember { mutableStateOf(false) }
    // The page that says where they went is this visit's; after another one only the fact is left.
    var sentNow by remember { mutableStateOf(false) }

    val hosts by container.gitHostStore.hosts.collectAsState()
    // Changes that waited while the app was closed bring back the host they were read from.
    var chosenId by remember(now.ask?.from) { mutableStateOf(runner.chosenHostId) }
    val target = dev.fonebrew.domain.git.AgentTarget.resolve(hosts, chosenId)
    val resolvedHost = (target as? dev.fonebrew.domain.git.AgentTarget.Resolution.Resolved)?.host
    val targetLabel = resolvedHost?.let { dev.fonebrew.domain.git.AgentTarget.label(it) }

    if (hosts.isEmpty()) {
        Hint("To have the agent work on this phone, open a project under Projects. For a repository that isn't on it, connect a Git host in Settings, Dev.")
        if (now.waiting) {
            Hint("The agent's last changes still wait here, but the Git host they were for isn't connected any more.")
            PutAway(work::clear)
        }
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
        if (!now.waiting) return
    }
    Spacer(Modifier.height(8.dp))
    if (hosts.size > 1) {
        Text("Git host", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            hosts.forEach { h ->
                WireButton(
                    dev.fonebrew.domain.git.AgentTarget.label(h),
                    selected = h.id == resolvedHost?.id, enabled = !busy,
                    onClick = { chosenId = h.id; runner.chosenHostId = h.id; picks.clear() },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
    Hint(targetLabel?.let { "Reads from $it" } ?: "Several Git hosts are connected. Choose which one the agent should read.")
    Spacer(Modifier.height(6.dp))
    com.asystemofcells.hyle.cells.HyleField(objective, { objective = it }, label = "What should change?", singleLine = false, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    ModelPick(runnable, modelId, enabled = !busy) { modelId = it }
    val spec = runnable.firstOrNull { it.id == modelId }
    if (spec == null && dev.fonebrew.domain.agent.AgentModelDefault.needsExplicitCloudChoice(runnable)) {
        Hint("There is no model on this phone that can do this. A cloud one gets the files the agent reads, so pick it yourself to go on.")
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("At most $maxSteps steps", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        WireButton("Fewer", enabled = !busy && maxSteps > 1, onClick = { maxSteps-- })
        WireButton("More", enabled = !busy && maxSteps < AgentBudgets.HARD_MAX_STEPS, onClick = { maxSteps++ })
    }
    // The same rule as a project and a loop: nothing starts in the cloud before what it may cost is settled.
    val choices by container.agentChoices.state.collectAsState()
    val cloud = spec?.isOnDevice == false
    val priced = remember(modelId) { spec == null || container.isPriced(spec) }
    if (cloud) SpendLimitField(choices.spendLimitMinor, choices.noSpendLimit, currencyCode, priced) { limit, none ->
        container.agentChoices.set(choices.copy(spendLimitMinor = limit, noSpendLimit = none))
    }
    val settled = CloudSpend.settled(cloud, choices.spendLimitMinor, choices.noSpendLimit, priced)
    Spacer(Modifier.height(6.dp))
    val repo = remember(resolvedHost, busy) { if (resolvedHost != null) runner.repoView() else null }
    if (!busy) AgentContextPicker(repo, picks, spec?.contextWindow ?: 4096)
    Spacer(Modifier.height(8.dp))
    fun go() {
        val s = spec ?: return
        showLog = true
        askToNotify()
        work.start(
            dev.fonebrew.data.AgentWork.Ask(
                objective, picks.toList(), s.id, onDevice = s.isOnDevice,
                budgets = AgentBudgets(maxSteps = maxSteps, maxSpendMinor = CloudSpend.limit(cloud, choices.spendLimitMinor, choices.noSpendLimit)),
                from = resolvedHost?.id,
            ),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WireButton(
            if (busy) "Working" else "Run",
            enabled = !busy && objective.isNotBlank() && spec != null && resolvedHost != null && settled,
            onClick = { if (now.waiting) startingOver = true else go() },
        )
        if (busy) WireButton("Stop", onClick = work::stop)
    }
    if (startingOver) StartOver({ startingOver = false; go() }, { startingOver = false })
    if (busy) Hint("You can leave. It carries on, and the changes wait here for you.")
    status?.let { Spacer(Modifier.height(8.dp)); Hint(it) }
    // Named after the model that was asked, whatever the page has picked since.
    val badge = (now.ask?.let { a -> runnable.firstOrNull { it.id == a.modelId } } ?: spec)?.let { EngineBadge(it.displayName.removePrefix("☁").trim(), cloud = !it.isOnDevice) }
    if (busy && badge != null) AgentRunLogView(badge, emptyList(), now.steps, now.totals, null, format)
    proposal?.let { p ->
        Spacer(Modifier.height(6.dp))
        p.log?.let { log ->
            WireButton(if (showLog) "Hide the steps" else "Show the steps", onClick = { showLog = !showLog })
            if (showLog) AgentRunLogView(log, format)
        }
        val from = now.ask?.from
        // The changes go back to where they were read, and nowhere else.
        if (now.waiting && from != null && from != resolvedHost?.id) {
            Hint(hosts.firstOrNull { it.id == from }?.let { "These changes are for ${dev.fonebrew.domain.git.AgentTarget.label(it)}. Choose it above to go on with them." } ?: "The Git host these changes were for isn't connected any more.")
            PutAway(work::clear)
        } else if (approved == null && now.waiting) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WireButton("Look at the changes", onClick = { reviewing = true })
            PutAway(work::clear)
        }
        dev.fonebrew.ui.ReportAnswer({ dev.fonebrew.domain.report.AnswerReport.ofChanges(p.rawModelOutput, p.changeSet, p.log?.engine?.name ?: badge?.name) })
    }

    val ap = approved
    if (ap != null && resolvedHost != null && !ap.isEmpty && (now.ask?.from ?: resolvedHost.id) == resolvedHost.id) {
        Spacer(Modifier.height(10.dp))
        if (now.sent && !sentNow && container.publishWork.result?.of !== ap) {
            Hint("These changes have been sent.")
            WireButton("Done", onClick = work::clear)
        } else AgentPublishSheet(
            runner, resolvedHost, ap, now.ask?.objective ?: objective,
            proposal?.log?.engine ?: badge ?: EngineBadge("unknown", cloud = false),
            proposal?.rawModelOutput,
            recordId = proposal?.recordId,
            onSent = { sentNow = true; work.sent() }, onSentPart = work::sentPart, onBack = work::unapprove, onDone = { sentNow = false; work.clear() },
        )
    }

    if (reviewing) {
        val p = proposal
        WholePage({ reviewing = false }) {
            dev.fonebrew.ui.ide.ReviewSheet(
                changeSet = p?.changeSet ?: ChangeSet(emptyList()),
                title = "What the agent suggests" + (targetLabel?.let { " for $it" } ?: ""),
                commitLabel = "Keep what's on",
                busy = false,
                onCancel = { reviewing = false },
                onCommit = { a -> if (a.isEmpty) work.say("Nothing approved, so nothing was sent.") else work.approve(a); reviewing = false },
            )
        }
    }
}

/** Asked before a new run when the changes of the last one are still waiting, for the new one takes their place. */
@Composable
internal fun StartOver(onYes: () -> Unit, onBack: () -> Unit) =
    AskSheet("Let go of the changes that wait?", "What the agent suggested last time is still here, and nobody has written it. A new run takes its place.", "Start again", onYes, onBack)

/** The size of a model's file on this phone; 0 for one that has none. */
internal fun bytesOf(s: dev.fonebrew.domain.model.ModelSpec): Long = s.modelPath?.let { java.io.File(it).length() } ?: 0L
