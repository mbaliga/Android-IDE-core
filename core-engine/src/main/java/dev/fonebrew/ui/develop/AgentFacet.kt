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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleBanner
import com.asystemofcells.hyle.cells.HyleStatusLabel
import com.asystemofcells.hyle.component.HyleStepper
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.AgentRepoRunner
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.agent.ContextPick
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.format.LocaleFormat
import kotlinx.coroutines.launch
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
    val scope = rememberCoroutineScope()
    val runnable = remember { container.modelRegistry.allSpecs().filter { container.engineProvider.isRunnable(it) } }
    val currencyCode by container.pricingStore.currencyCode.collectAsState()
    val format: (Long) -> String = { LocaleFormat.currencyMinor(it, currencyCode, Locale.getDefault()) }

    var objective by remember { mutableStateOf("") }
    var modelId by remember { mutableStateOf(dev.fonebrew.domain.agent.AgentModelDefault.defaultModelId(runnable)) }
    var maxSteps by remember { mutableStateOf(StepCapBounds.default) }
    val picks = remember { mutableStateListOf<ContextPick>() }
    var notice by remember { mutableStateOf<AgentNotice?>(null) }
    var proposal by remember { mutableStateOf<AgentRepoRunner.Proposal?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var approved by remember { mutableStateOf<ChangeSet?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cancel by remember { mutableStateOf<CancelToken?>(null) }
    val liveSteps = remember { mutableStateListOf<AgentStep>() }
    var liveTotals by remember { mutableStateOf(RunTotals()) }
    var showLog by remember { mutableStateOf(false) }

    val hosts by container.gitHostStore.hosts.collectAsState()
    var chosenId by remember { mutableStateOf(runner.chosenHostId) }
    val target = dev.fonebrew.domain.git.AgentTarget.resolve(hosts, chosenId)
    val resolvedHost = (target as? dev.fonebrew.domain.git.AgentTarget.Resolution.Resolved)?.host
    val targetLabel = resolvedHost?.let { dev.fonebrew.domain.git.AgentTarget.label(it) }

    // The home-screen "Agent review" widget follows this tab through AgentReviewHolder (a mirror; the
    // proposal itself stays here, bound to this screen and the host it was read from). When the tab
    // leaves composition its proposal and run are gone, so the mirror is cleared with them.
    DisposableEffect(Unit) {
        onDispose { container.agentReview.clear() }
    }

    if (hosts.isEmpty()) {
        AgentBanner(AgentBanners.needsYou("Connect a Git host (Settings → Global → Git & coding) - the agent reads your repo and proposes changes for you to review."))
        return
    }
    Text("Agent", style = MaterialTheme.typography.titleSmall)
    Hint(
        "A multi-step agent: it lists, reads and searches your repo, then proposes changes. It never writes " +
            "on its own: you review per-hunk, then choose where the change goes. A cloud engine is a watched object.",
    )
    if (runnable.isEmpty()) {
        Spacer(Modifier.height(6.dp))
        AgentBanner(AgentBanners.needsYou("No runnable model. Download one (Models) or add a cloud provider (Settings → Text)."))
        return
    }
    Spacer(Modifier.height(8.dp))
    if (hosts.size > 1) {
        Text("Git host", style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            hosts.forEach { h ->
                WireButton(
                    (if (h.id == resolvedHost?.id) "● " else "○ ") + dev.fonebrew.domain.git.AgentTarget.label(h),
                    selected = h.id == resolvedHost?.id, enabled = !busy,
                    onClick = { chosenId = h.id; runner.chosenHostId = h.id; proposal = null; approved = null; notice = null; picks.clear(); container.agentReview.clear() },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
    if (targetLabel != null) Hint("Will read from: $targetLabel")
    else AgentBanner(AgentBanners.needsYou("Several Git hosts are connected - choose which one the agent targets before Run."))
    Spacer(Modifier.height(6.dp))
    com.asystemofcells.hyle.cells.HyleField(objective, { objective = it }, label = "Objective", singleLine = false, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    Text("Model", style = MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        runnable.forEach { s ->
            WireButton((if (s.isOnDevice) "⌂ " else "☁ ") + s.displayName, selected = s.id == modelId, enabled = !busy, onClick = { modelId = s.id })
        }
    }
    val spec = runnable.firstOrNull { it.id == modelId }
    spec?.let { Hint(EngineBadge(it.displayName, cloud = !it.isOnDevice).let { b -> "${b.glyph} ${b.label}" }) }
    if (spec == null && dev.fonebrew.domain.agent.AgentModelDefault.needsExplicitCloudChoice(runnable)) {
        AgentBanner(AgentBanners.cloudChoice("No on-device model is available. Choosing a ☁ model sends the files the agent reads to that provider - pick one to continue."))
    }
    Spacer(Modifier.height(6.dp))
    Text("Step cap", style = MaterialTheme.typography.labelMedium)
    if (busy) {
        // The cap is fixed once a run starts; the stepper has no disabled state, so show the value.
        Hint("$maxSteps steps (max ${StepCapBounds.max})")
    } else {
        HyleStepper(
            value = maxSteps, onValueChange = { maxSteps = StepCapBounds.clamp(it) },
            min = StepCapBounds.min, max = StepCapBounds.max, label = "Step cap", unit = "steps",
        )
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
                val token = CancelToken()
                cancel = token; busy = true; proposal = null; approved = null; notice = AgentNotice.running("running…")
                val onDevice = container.modelRegistry.byId(mid)?.isOnDevice == true
                container.agentReview.started(onDevice)
                liveSteps.clear(); liveTotals = RunTotals(); showLog = true
                scope.launch {
                    val jobId = container.backgroundJobs.start("Agent: ${objective.take(40)}${if (objective.length > 40) "…" else ""}", "agent")
                    val result = try {
                        runner.runAgent(
                            objective, picks.toList(), mid,
                            budgets = AgentBudgets(maxSteps = maxSteps), cancel = token,
                            observer = object : AgentObserver {
                                override fun onStepStart(number: Int) { notice = AgentNotice.running("step $number…") }
                                override fun onStep(step: AgentStep, totals: RunTotals) { liveSteps += step; liveTotals = totals }
                            },
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        // Leaving this room cancels the run; without this the job would read "running"
                        // forever (Chat's background strip, the Agent review widget).
                        container.agentReview.finished()
                        container.backgroundJobs.finish(jobId, failed = true)
                        throw e
                    }
                    result.fold(
                        { p ->
                            proposal = p
                            container.agentReview.offer(p, onDevice)
                            notice = AgentNotice.proposed(p.log?.outcome, p.changeSet.effective.size)
                            container.backgroundJobs.finish(jobId)
                        },
                        { notice = AgentNotice.failed(it.message); container.agentReview.finished(); container.backgroundJobs.finish(jobId, failed = true) },
                    )
                    busy = false; cancel = null
                }
            },
        )
        if (busy) WireButton("■ Stop", onClick = { cancel?.cancel(); notice = AgentNotice.running("stopping after the current step…") })
    }
    notice?.let { Spacer(Modifier.height(8.dp)); AgentNoticeView(it) }
    val badge = spec?.let { EngineBadge(it.displayName, cloud = !it.isOnDevice) }
    if (busy && badge != null) AgentRunLogView(badge, emptyList(), liveSteps, liveTotals, null, format, AgentBudgets(maxSteps = maxSteps).maxTotalTokens)
    proposal?.let { p ->
        Spacer(Modifier.height(6.dp))
        p.log?.let { log ->
            WireButton(if (showLog) "▾ How the agent got here" else "▸ How the agent got here", onClick = { showLog = !showLog })
            if (showLog) AgentRunLogView(log, format, AgentBudgets(maxSteps = maxSteps).maxTotalTokens)
        }
        if (approved == null) WireButton("Review ${p.changeSet.effective.size} change(s) ▸", enabled = !p.changeSet.isEmpty, onClick = { reviewing = true })
    }

    val ap = approved
    if (ap != null && resolvedHost != null && !ap.isEmpty) {
        Spacer(Modifier.height(10.dp))
        AgentPublishSheet(
            runner, resolvedHost, ap, objective,
            proposal?.log?.engine ?: badge ?: EngineBadge("unknown", cloud = false),
            proposal?.rawModelOutput,
            onDone = { approved = null; proposal = null; notice = null; container.agentReview.clear() },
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
                    onCommit = { a -> if (a.isEmpty) notice = AgentNotice.plain("nothing approved; nothing was sent") else approved = a; reviewing = false },
                )
            }
        }
    }
}

@Composable
private fun AgentBanner(b: AgentBannerSpec) {
    HyleBanner(tone = b.tone, status = b.status, body = b.body)
}

/** The tab's status line: a failure stays as an error banner; anything else is a status label over its sentence. */
@Composable
private fun AgentNoticeView(n: AgentNotice) {
    val banner = AgentBanners.forNotice(n)
    if (banner != null) { AgentBanner(banner); return }
    n.status?.let { HyleStatusLabel(it, live = true) }
    Hint(n.text)
}
