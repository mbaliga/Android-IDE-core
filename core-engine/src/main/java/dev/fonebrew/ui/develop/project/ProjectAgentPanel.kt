package dev.fonebrew.ui.develop.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HylePanel
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.ProjectAgentWork
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentModelDefault
import dev.fonebrew.domain.agent.ConsentRequest
import dev.fonebrew.domain.agent.EngineBadge
import dev.fonebrew.domain.drift.DriftSign
import dev.fonebrew.domain.execution.RunCommandPresets
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectWork
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.WorkOrders
import dev.fonebrew.ui.develop.AgentRunLogView
import dev.fonebrew.ui.develop.Hint
import dev.fonebrew.ui.develop.bytesOf
import dev.fonebrew.ui.develop.ModelPick
import dev.fonebrew.ui.develop.SpendLimitField
import dev.fonebrew.ui.develop.WholePage
import dev.fonebrew.ui.develop.WireButton
import dev.fonebrew.domain.runtime.termux.TermuxStep
import dev.fonebrew.ui.rooms.SettingsChoice
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSwitch
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * The agent on this project. It changes the files, runs the tests, fixes what fails and commits, all in
 * the copy on this phone, so with a model on the phone it needs no network. What it may do without asking
 * is chosen here before each run; other commands, pulling and pushing are asked for every time.
 */
@Composable
fun ProjectAgentPanel(c: ProjectController, project: ProjectRecord, ws: ProjectWorkspace) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val work = container.projectAgentWork
    val now by work.state.collectAsState()
    val mine = now.ask?.project?.id == project.id
    if (now.busy && !mine) { Hint("The agent is working on ${now.ask?.project?.name}. It takes one project at a time."); return }
    if (mine && now.busy) RunningPanel(work, now) else {
        if (mine && now.outcome != null) OutcomePanel(c, work, now)
        else {
            if (mine) now.status?.let { SettingsNote(it) }
            StartPanel(c, project, ws)
        }
    }
    if (mine) LaunchedEffect(now.busy) { if (!now.busy) c.refresh() }
}

@Composable
private fun StartPanel(c: ProjectController, project: ProjectRecord, ws: ProjectWorkspace) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val runnable = remember { container.modelRegistry.allSpecs().filter { container.engineProvider.isRunnable(it) } }
    if (runnable.isEmpty()) { Hint("No model to run yet. Download one or add a cloud provider in Settings, Models."); return }
    val choices by container.agentChoices.state.collectAsState()
    val currency by container.pricingStore.currencyCode.collectAsState()
    val askToNotify = dev.fonebrew.ui.notice.rememberAskToNotify()
    val practice = project.name == PracticeProject.NAME
    val root = remember(project.id) { runCatching { ws.list("") }.getOrDefault(emptyList()).map { it.name } }
    val termuxState = dev.fonebrew.ui.develop.rememberTermux()
    val termux = termuxState.value.installed
    var settingUp by rememberSaveable { mutableStateOf(false) }

    var objective by rememberSaveable(project.id) { mutableStateOf(if (practice) PracticeProject.OBJECTIVE else "") }
    val handed by container.forTheAgent.collectAsState()
    LaunchedEffect(handed) { handed?.takeIf { it.first == project.id }?.let { objective = it.second; container.forTheAgent.value = null } }
    var modelId by rememberSaveable(project.id) { mutableStateOf(AgentModelDefault.defaultModelId(runnable, ::bytesOf)) }
    var test by rememberSaveable(project.id) { mutableStateOf(RunCommandPresets.detect(root).orEmpty()) }
    var target by rememberSaveable(project.id) { mutableStateOf(if (termux && !test.startsWith("sh ")) "termux" else "phone") }
    var steps by rememberSaveable(project.id) { mutableStateOf(AgentBudgets.DEFAULT_WORK_STEPS) }
    var needsName by remember { mutableStateOf(false) }
    val phoneChooses = choices.works && modelId == dev.fonebrew.data.Chooser.MODEL_ID && container.chooser.ready()
    val spec = runnable.firstOrNull { it.id == modelId }
    // What a run might use in the cloud, so its limit is settled before it starts.
    val cloud = if (phoneChooses) container.chooser.seats().filter { it.cloud }.mapNotNull { s -> runnable.firstOrNull { it.id == s.modelId } } else listOfNotNull(spec?.takeIf { !it.isOnDevice })
    val priced = remember(modelId, cloud) { cloud.all(container::isPriced) }

    HyleField(objective, { objective = it }, label = "What should it do?", singleLine = false, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    // Written work is what the phone can be let loose on; suggesting stays with a model picked by name.
    ModelPick(runnable, modelId, phoneChooses = if (choices.works && container.chooser.ready()) dev.fonebrew.data.Chooser.MODEL_ID to phoneChooses else null) { modelId = it }
    if (phoneChooses && cloud.isNotEmpty()) Hint("It may choose ${cloud.joinToString(" or ") { it.displayName.removePrefix("☁").trim() }}, in the cloud, which then gets the files the agent reads.")
    val small = remember(spec?.id) { spec != null && AgentModelDefault.seldomFinishes(bytesOf(spec)) }
    if (small && !phoneChooses) {
        Hint("A model this small seldom finishes this kind of work. One of 4B or more does better, and 7B does best.")
    }
    if (spec == null && !phoneChooses && AgentModelDefault.needsExplicitCloudChoice(runnable)) Hint("There is no model on this phone that can do this. A cloud one gets the files the agent reads, so pick it yourself to go on.")
    Spacer(Modifier.height(8.dp))
    SettingsChoice("How it works", listOf(true to "Does the work", false to "Only suggests"), choices.works, { container.agentChoices.set(choices.copy(works = it)) })
    if (!choices.works) {
        // A picked model only: the choice that is left to the phone belongs to work it does by itself.
        if (cloud.isNotEmpty()) SpendLimitField(choices.spendLimitMinor, choices.noSpendLimit, currency, priced) { limit, none ->
            container.agentChoices.set(choices.copy(spendLimitMinor = limit, noSpendLimit = none))
        }
        val settled = cloud.isEmpty() || (choices.spendingSettled && (priced || choices.noSpendLimit))
        SuggestPanel(c, project, ws, objective, spec?.id?.takeIf { settled }, spec?.let(::badgeOf), choices.spendLimitMinor.takeIf { cloud.isNotEmpty() })
        return
    }

    HyleField(test, { test = it }, label = "How are the tests run?", placeholder = "pytest", modifier = Modifier.fillMaxWidth())
    if (termux) SettingsChoice(null, listOf("phone" to "On this phone", "termux" to "In Termux"), target, { target = it })
    val basic = test.isBlank() || test.trim().startsWith("sh ")
    if (target == "termux") { if (termuxState.value.step != TermuxStep.READY) SettingsLink("Finish setting up Termux", { settingUp = true }, "Needed first") }
    else {
        if (!basic) SettingsLink("Set up Termux", { settingUp = true }, "For Python, Node and compilers")
        if (test.isNotBlank()) SettingsNote("Tests here run inside Fonebrew. They can read your chats and use the network, so you're asked before each run on changed code.")
    }
    if (settingUp) dev.fonebrew.ui.develop.TermuxSetupSheet(termuxState, test, { target = "termux" }) { settingUp = false }
    SettingsSwitch(
        "Work without asking each time", choices.withoutAsking, { container.agentChoices.set(choices.copy(withoutAsking = it)) },
        info = "It may change files, run the test command above, for up to half an hour, and commit. The tests run the code it has just written, so on this phone alone it still asks before it tests changed code. It always asks when it has changed how the tests are run, before any other command, and before it pulls or pushes.",
    )
    SettingsSwitch(
        "Keep to its own branch", choices.ownBranch, { container.agentChoices.set(choices.copy(ownBranch = it)) },
        info = "Your branch stays as it is, and you bring the work into it when you're happy with it.",
    )
    SettingsSwitch(
        "Check that it stays on the task", choices.askJudge, { container.agentChoices.set(choices.copy(askJudge = it)) },
        info = "The app always watches for signs that a run is going wrong, such as repeating itself or making a test check less. " +
            "With this on, a model on this phone is also asked now and then whether the work is still what you asked for. That takes time and battery.",
    )
    if (cloud.isNotEmpty()) SpendLimitField(choices.spendLimitMinor, choices.noSpendLimit, currency, priced) { limit, none ->
        container.agentChoices.set(choices.copy(spendLimitMinor = limit, noSpendLimit = none))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("At most $steps steps", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        WireButton("Fewer", enabled = steps > 4, onClick = { steps -= 4 })
        WireButton("More", enabled = steps < AgentBudgets.HARD_MAX_STEPS, onClick = { steps = (steps + 4).coerceAtMost(AgentBudgets.HARD_MAX_STEPS) })
    }
    Spacer(Modifier.height(10.dp))
    fun go() {
        val id = if (phoneChooses) dev.fonebrew.data.Chooser.MODEL_ID else spec?.id ?: return
        askToNotify()
        container.projectAgentWork.start(
            ProjectAgentWork.Ask(
                project, objective.trim(), id, cloud.isEmpty(),
                WorkOrders(choices.withoutAsking, test.trim().ifEmpty { null }, target, choices.withoutAsking, choices.withoutAsking),
                choices.ownBranch,
                AgentBudgets(maxSteps = steps, maxContextBytes = ProjectAgentWork.MAX_CONTEXT_BYTES, maxSpendMinor = if (cloud.isEmpty()) null else choices.spendLimitMinor),
                askJudge = choices.askJudge,
            ),
        )
    }
    var lettingGo by remember { mutableStateOf(false) }
    val before by container.projectAgentWork.state.collectAsState()
    val spendingOk = cloud.isEmpty() || (choices.spendingSettled && (priced || choices.noSpendLimit))
    HylePill("Start", onClick = { if (before.outcome?.waits == true) lettingGo = true else if (c.identity == null) needsName = true else go() }, enabled = objective.isNotBlank() && (spec != null || phoneChooses) && spendingOk)
    if (lettingGo) LetGo(before.ask?.project?.name, { lettingGo = false; if (c.identity == null) needsName = true else go() }) { lettingGo = false }
    if (needsName) { Spacer(Modifier.height(8.dp)); CommitName { needsName = false; go() } }
}

/** Asked before a run whose changes nobody has gone through is put away. */
@Composable
private fun LetGo(project: String?, onYes: () -> Unit, onBack: () -> Unit) = dev.fonebrew.ui.develop.AskSheet(
    "Leave the last run as it is?", "You haven't chosen what to keep from the agent's last work${project?.let { " on $it" }.orEmpty()}. Everything it changed stays, and you can't put it back from here any more.",
    "Leave it all in", onYes, onBack,
)

private fun badgeOf(s: dev.fonebrew.domain.model.ModelSpec) = EngineBadge(s.displayName.removePrefix("☁").trim(), cloud = !s.isOnDevice)

@Composable
private fun money(): (Long) -> String {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val code by container.pricingStore.currencyCode.collectAsState()
    return { LocaleFormat.currencyMinor(it, code, Locale.getDefault()) }
}

@Composable
private fun engineOf(now: ProjectAgentWork.State): EngineBadge {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    return now.ask?.let { a -> container.modelRegistry.byId(a.modelId)?.let(::badgeOf) } ?: EngineBadge("the model", cloud = false)
}

@Composable
private fun RunningPanel(work: ProjectAgentWork, now: ProjectAgentWork.State) {
    Text(now.ask?.objective.orEmpty(), style = MaterialTheme.typography.titleSmall)
    Hint(listOfNotNull(now.status, now.branch?.let { "on $it" }).joinToString(" "))
    now.chosen?.let { Hint(it) }
    Spacer(Modifier.height(8.dp))
    when (val q = now.question) {
        is ProjectAgentWork.Question.Allow -> { AllowPanel(q.request, now.ask?.orders, onAnswer = work::answer); Spacer(Modifier.height(8.dp)) }
        is ProjectAgentWork.Question.GoOn -> { GoOnPanel(q.sign, onAnswer = work::answer); Spacer(Modifier.height(8.dp)) }
        null -> Hint("You can leave. It carries on, and tells you when it needs you or is done.")
    }
    AgentRunLogView(engineOf(now), emptyList(), now.steps, now.totals, null, money())
    Spacer(Modifier.height(8.dp))
    WireButton("Stop", onClick = work::stop)
}

/** What it wants to do, in full, before it does it. */
@Composable
private fun AllowPanel(r: ConsentRequest, orders: WorkOrders?, onAnswer: (Boolean) -> Unit) = HylePanel(Modifier.fillMaxWidth()) {
    val what = when (r.tool) {
        ProjectWork.WRITE, ProjectWork.REPLACE -> "May it change this file?"
        ProjectWork.DELETE -> "May it delete this file?"
        ProjectWork.TEST -> "May it run the tests?"
        ProjectWork.COMMAND -> "May it run this command?"
        ProjectWork.COMMIT -> "May it commit?"
        dev.fonebrew.data.AgentRepoRunner.READ_PRIVATE -> "May this file go to the cloud?"
        dev.fonebrew.data.AgentRepoRunner.SHOW_PRINTED -> "May what it printed go to the cloud?"
        ProjectAgentWork.CLOUD_MODEL -> "May a cloud model do this?"
        "git_push" -> "May it push to your Git host?"
        "git_pull" -> "May it pull from your Git host?"
        else -> "May it use ${r.tool}?"
    }
    Text(what, style = MaterialTheme.typography.titleSmall)
    r.asking?.why?.let { Hint(it) }
    val said = r.asking?.what ?: when (r.tool) {
        ProjectWork.TEST -> orders?.testCommand
        ProjectWork.WRITE, ProjectWork.REPLACE, ProjectWork.DELETE -> null
        else -> r.detail
    }
    if (r.argsSummary.isNotBlank() && said == null) Hint(r.argsSummary.substringBefore(", body"))
    val shown = said ?: r.detail
    if (!shown.isNullOrBlank()) SelectionContainer {
        Column(Modifier.padding(vertical = 6.dp).heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
            Text(shown, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = LocalHyleColors.current.textHigh)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HylePill("Allow", onClick = { onAnswer(true) })
        HylePill("Refuse", tone = HylePillTone.TEXT, onClick = { onAnswer(false) })
    }
}

@Composable
private fun GoOnPanel(sign: DriftSign, onAnswer: (Boolean) -> Unit) = HylePanel(Modifier.fillMaxWidth()) {
    Text(sign.kind.label, style = MaterialTheme.typography.titleSmall)
    Hint(sign.detail)
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HylePill("Stop here", onClick = { onAnswer(false) })
        HylePill("Let it go on", tone = HylePillTone.TEXT, onClick = { onAnswer(true) })
    }
}

@Composable
private fun OutcomePanel(c: ProjectController, work: ProjectAgentWork, now: ProjectAgentWork.State) {
    val o = now.outcome ?: return
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    var steps by remember { mutableStateOf(false) }
    var undoing by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf(false) }
    val files = o.changes.effective.size
    Text(now.ask?.objective.orEmpty(), style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(4.dp))
    // What it says it did is the next line, so the way it ended needn't say it again.
    Hint(if (o.stop == dev.fonebrew.domain.agent.StopReason.FINISHED && !o.undone && now.status == o.words) "Finished" else now.status ?: o.words)
    now.chosen?.let { Hint(it) }
    o.summary?.takeIf { it.isNotBlank() }?.let { Spacer(Modifier.height(6.dp)); Text(it, style = MaterialTheme.typography.bodyMedium) }
    Spacer(Modifier.height(8.dp))
    SettingsNote(if (files == 0) "No files are different from before." else "$files file${if (files == 1) "" else "s"} changed, ${o.changes.stat.added} line${if (o.changes.stat.added == 1) "" else "s"} in and ${o.changes.stat.removed} out")
    SettingsNote(
        when (o.testsPassed) {
            true -> "The tests passed on what is there now"
            false -> "The tests failed the last time they ran"
            null -> "The tests haven't run on what is there now"
        },
    )
    SettingsNote(
        when {
            o.commits.isEmpty() -> "Nothing is committed"
            else -> "Committed ${o.commits.joinToString { it.take(10) }}" + (now.branch?.let { " on $it" } ?: "")
        },
    )
    if (o.unseen.isNotEmpty()) SettingsNote("Also changed, with nothing to show or put back: ${o.unseen.take(6).joinToString()}${if (o.unseen.size > 6) " and ${o.unseen.size - 6} more" else ""}")
    if (o.pulled) SettingsNote("It pulled from your Git host too. What came in that way isn't counted here.")
    Spacer(Modifier.height(8.dp))
    if (files > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WireButton("Look at the changes", onClick = { looking = true })
            WireButton("Put everything back", onClick = { undoing = true })
        }
        Spacer(Modifier.height(8.dp))
    }
    if (undoing) dev.fonebrew.ui.develop.AskSheet(
        "Put everything back?", "Every file goes back to how it was before the run." + if (o.commits.isEmpty()) "" else " The agent's commits stay in the history, and undoing them shows as a new change for you to commit.",
        "Put it back", { undoing = false; scope.launch { work.keep(dev.fonebrew.domain.diff.ChangeSet(emptyList())); c.refresh() } }, { undoing = false },
    )
    WireButton(if (steps) "Hide the steps" else "Show the steps", onClick = { steps = !steps })
    if (steps) AgentRunLogView(engineOf(now), emptyList(), now.steps, now.totals, o.words, money())
    if (files > 0 || !o.summary.isNullOrBlank()) dev.fonebrew.ui.ReportAnswer({ dev.fonebrew.domain.report.AnswerReport.ofChanges(o.summary, o.changes, now.ask?.modelId) })
    Spacer(Modifier.height(8.dp))
    if (o.stop != dev.fonebrew.domain.agent.StopReason.FINISHED && !o.undone) { HylePill("Go on from here", onClick = { work.goOn() })
        now.ask?.budgets?.maxSpendMinor?.takeIf { it > 0 }?.let { SettingsNote("That may spend up to ${money()(it)} more.") }
        Spacer(Modifier.height(8.dp))
    }
    val home = now.home; val made = now.branch
    if (home != null && made != null && o.commits.isNotEmpty()) {
        HylePill("Bring it into $home", onClick = { joining = true })
        Spacer(Modifier.height(8.dp))
        if (joining) dev.fonebrew.ui.develop.AskSheet(
            "Bring this into $home?", "The agent's commits on $made become part of $home, and $home opens. If both changed the same lines, you choose which to keep.",
            "Bring it in", { joining = false; c.bringIn(made, home) }, { joining = false },
        )
    }
    HylePill("Ask for something else", secondary = true, onClick = { if (o.waits) leaving = true else { work.clear(); c.refresh() } })
    if (leaving) LetGo(null, { leaving = false; work.clear(); c.refresh() }) { leaving = false }

    if (looking) WholePage({ looking = false }) {
        dev.fonebrew.ui.ide.ReviewSheet(
            changeSet = o.changes, title = "What the agent changed", commitLabel = "Keep what's on", noneLabel = "Put everything back", busy = false,
            onCancel = { looking = false },
            onCommit = { kept -> looking = false; scope.launch { work.keep(kept); c.refresh() } },
        )
    }
}
