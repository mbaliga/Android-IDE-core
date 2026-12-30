package dev.fonebrew.ui.develop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HylePill
import dev.fonebrew.FonebrewApp
import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.ReconnectTokenHandle
import dev.fonebrew.domain.execution.Confirmation
import dev.fonebrew.domain.execution.Launch
import dev.fonebrew.domain.execution.LaunchRequest
import dev.fonebrew.domain.execution.LaunchSource
import dev.fonebrew.domain.execution.MissingTool
import dev.fonebrew.domain.execution.Preflight
import dev.fonebrew.domain.execution.ProjectLaunch
import dev.fonebrew.domain.execution.ProjectRef
import dev.fonebrew.domain.execution.WriteBackState
import dev.fonebrew.domain.execution.RunCommandPresets
import dev.fonebrew.domain.execution.RunOutcome
import dev.fonebrew.domain.execution.RunOutcomes
import dev.fonebrew.domain.execution.RunTarget
import dev.fonebrew.domain.execution.RunTargetCatalog
import dev.fonebrew.ui.components.ProvenanceBadge
import dev.fonebrew.ui.rooms.SettingsLink
import dev.fonebrew.ui.rooms.SettingsSection
import kotlinx.coroutines.launch

/**
 * Develop -> Audit -> **Run**: run your own product's build/test command for real, on a
 * configured target, through the Execution Contract + Authority engine (WP-4/WP-5's first real
 * consumer — see [dev.fonebrew.data.execution.RunSessionDriver]). Lives inside the Audit tab
 * rather than a fifth top-level tab: the free-core Develop surface is deliberately exactly
 * Hardware/Files/Terminal/Audit (see [DevelopRoom]'s own doc comment), and Audit is already the
 * "run a check for real" surface — its per-item buttons hand a question to the agent
 * ([AuditChecklist.promptFor]); this panel is the one place in Audit where "Run" means
 * *actually execute a command on a real target and record what happened*.
 *
 * Only the providers that exist are offered: [RunTargetCatalog] lists this phone plus whatever
 * SSH hosts / Git hosts are actually connected — never a target with nothing behind it.
 */
@Composable
fun RunPanel() {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val driver = container.runSessionDriver
    val scope = rememberCoroutineScope()

    val sshHosts by container.remoteHostStore.hosts.collectAsState()
    val gitHosts by container.gitHostStore.hosts.collectAsState()
    val projects by container.projectRegistry.projects.collectAsState()
    val termux = rememberTermux()
    val termuxInstalled = termux.value.installed
    var settingUp by remember { mutableStateOf(false) }
    val targets = remember(sshHosts, gitHosts, termuxInstalled) {
        RunTargetCatalog.list(localAvailable = true, termuxAvailable = termuxInstalled, sshHosts = sshHosts, ciHosts = gitHosts)
    }
    var selectedTargetId by remember { mutableStateOf(targets.firstOrNull()?.targetId) }
    LaunchedEffect(targets) { if (targets.none { it.targetId == selectedTargetId }) selectedTargetId = targets.firstOrNull()?.targetId }
    val target = targets.firstOrNull { it.targetId == selectedTargetId }
    var projectId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(projects) { if (projects.none { it.id == projectId }) projectId = projects.firstOrNull()?.id }
    val project = projects.firstOrNull { it.id == projectId }
    val usesProject = target is RunTarget.Local || target is RunTarget.Termux

    val run = container.panelRun
    var guess by remember(target?.targetId, project?.id) {
        mutableStateOf(when (target) { is RunTarget.Ci -> RunCommandPresets.DEFAULT_CI_WORKFLOW; null -> ""; else -> RunCommandPresets.DEFAULT_SHELL_COMMAND })
    }
    val place = "${target?.targetId} ${project?.id?.takeIf { usesProject }}"
    val command = run.typed[place] ?: guess
    fun type(words: String) { run.typed[place] = words }
    // Detection only pre-fills the editable field; it never runs anything.
    LaunchedEffect(target?.targetId, project?.id) {
        if (target == null || target is RunTarget.Ci) return@LaunchedEffect
        if (project != null) {
            val names = runCatching { container.projectWorkspace(project).list("").map { it.name } }.getOrDefault(emptyList())
            RunCommandPresets.detect(names)?.let { guess = it }
            return@LaunchedEffect
        }
        val host = container.gitHostStore.hosts.value.firstOrNull() ?: return@LaunchedEffect
        // Looking would mean fetching the whole branch there, and nobody asked for that yet.
        if (host.kind.usesGitForFiles) return@LaunchedEffect
        val token = container.gitHostStore.token(host.id) ?: return@LaunchedEffect
        container.gitBrowse.list(host, token, "").onSuccess { entries -> RunCommandPresets.detect(entries.map { it.name })?.let { guess = it } }
    }

    var allowing by remember { mutableStateOf(false) }
    var gate by remember { mutableStateOf<Preflight?>(null) }
    var busy by run::busy
    var status by run::status
    var error by run::error
    val output = run.output; val outcome = run.outcome; val writeBack = run.writeBack; val live = run.live; val leftOut = run.leftOut

    fun request(t: RunTarget) = LaunchRequest(LaunchSource.RUN_PANEL, t, command.trim(), projectLabel = project?.name, wallClockSeconds = 1800)

    fun launch(t: RunTarget, confirmation: Confirmation?) {
        busy = true; run.clear(); gate = null
        val req = request(t)
        run.title = "${req.command.take(60)}, on ${t.label}"
        // Not in this page's own scope: leaving it would drop the run without a word.
        run.scope.launch {
            val r: ProjectLaunch = try { if (usesProject && project != null) {
                container.projectRunner.run(ProjectRef(project.name, container.projectRegistry.directoryOf(project).absolutePath, container.projectWorkspace(project)), LaunchSource.RUN_PANEL, t, req.command, wallClockSeconds = req.wallClockSeconds, confirmation = confirmation)
            } else when (val l = driver.launch(req, confirmation)) {
                is Launch.Started -> ProjectLaunch.Started(l, kotlinx.coroutines.flow.MutableStateFlow(WriteBackState.NotApplicable))
                is Launch.Refused -> ProjectLaunch.Refused(l.why)
                is Launch.Unavailable -> ProjectLaunch.Unavailable(l.reason)
            } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { ProjectLaunch.Unavailable(dev.fonebrew.domain.net.Trouble.of(e, "It couldn't be started. Try again.")) }
            when (r) {
                is ProjectLaunch.Started -> { run.leftOut = r.leftOut; run.follow(r.started, t, req.command, r.writeBack, r.missing) }
                is ProjectLaunch.Refused -> { gate = r.why; busy = false }
                is ProjectLaunch.Unavailable -> {
                    error = r.reason.trimEnd('.') + "." + (if (t is RunTarget.Ci && container.gitHostStore.token(t.host.id) == null) " Add a token for this host in Settings, Dev." else "")
                    busy = false
                }
            }
        }
    }

    fun begin() {
        val t = target ?: return
        if (command.isBlank()) return
        busy = true; error = null
        run.scope.launch {
            val g = try { driver.preflight(request(t)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = dev.fonebrew.domain.net.Trouble.of(e, "It couldn't be started. Try again."); busy = false; return@launch }
            when (g) {
                Preflight.Allowed -> launch(t, null)
                else -> { gate = g; busy = false }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSection(
            "Run a command",
            info = "Runs for real, not as a question to a model. Fonebrew asks before the first run on this phone or in Termux, and before " +
                "every run on another machine or your Git host.",
        ) {}
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            targets.forEach { t -> WireButton(t.label, selected = t.targetId == selectedTargetId, enabled = !busy, onClick = { selectedTargetId = t.targetId }) }
        }
        target?.let { ProvenanceBadge(it.provenance) }
        if (termux.value.step != dev.fonebrew.domain.runtime.termux.TermuxStep.READY && (target is RunTarget.Termux || !termuxInstalled && target is RunTarget.Local))
            SettingsLink(if (termuxInstalled) "Finish setting up Termux" else "Set up Termux", { settingUp = true }, "For Python, Node and compilers")
        if (settingUp) TermuxSetupSheet(termux, command) { settingUp = false }
        if (target is RunTarget.Termux) Hint("Each run works on a copy. What it made, changed or deleted comes back when it succeeds, never over a file you edited meanwhile. A file over 8 MB stays there, and Fonebrew says where. Packages it installs, such as node_modules, stay in Termux for the next run.")
        if (usesProject) {
            if (projects.isEmpty()) Hint("Clone a project under Projects first.")
            else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                projects.forEach { p -> WireButton(p.name, selected = p.id == projectId, enabled = !busy, onClick = { projectId = p.id }) }
            }
        }
        com.asystemofcells.hyle.cells.HyleField(command, { type(it) }, label = if (target is RunTarget.Ci) "Workflow file" else "Command", placeholder = if (target is RunTarget.Ci) "ci.yml" else null, modifier = Modifier.fillMaxWidth())
        if (target is RunTarget.Ci) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WireButton("ci.yml", selected = command == RunCommandPresets.DEFAULT_CI_WORKFLOW, enabled = !busy, onClick = { type(RunCommandPresets.DEFAULT_CI_WORKFLOW) })
                WireButton("Build Fonebrew", selected = command == dev.fonebrew.domain.builds.SelfBuild.WORKFLOW, enabled = !busy, onClick = { type(dev.fonebrew.domain.builds.SelfBuild.WORKFLOW) })
            }
            if (command != dev.fonebrew.domain.builds.SelfBuild.WORKFLOW) Hint("Any workflow that may be started by hand, on: workflow_dispatch in its file.")
            if (command == dev.fonebrew.domain.builds.SelfBuild.WORKFLOW) Hint("Builds, tests and signs this app at the latest commit of ${(target as RunTarget.Ci).host.branch}. It never publishes. Find it under Builds when it finishes.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HylePill(
                if (busy) "Running" else "Run", { begin() }, glyph = if (busy) null else HyleGlyph.PLAY,
                enabled = !busy && target != null && command.isNotBlank() && (!usesProject || project != null),
            )
            if (busy && run.unsure) WireButton("Stop following", onClick = { run.letGo(); status = "Fonebrew doesn't follow it any more. It may still be going." })
            if (busy && live != null) WireButton("Stop", onClick = {
                val l = live
                run.scope.launch {
                    val c = l.provider.cancel(l.handle, CancelMode.COOPERATIVE)
                    status = (c.knownStoppedDescription ?: "Asked it to stop") + " (" + c.resultingState.name.lowercase().replace('_', ' ') + ")"
                }
            })
        }
        if (usesProject && target != null) {
            SettingsLink("Who else may run here", { allowing = !allowing }, if (allowing) "Hide" else "The agent")
            if (allowing) {
                Hint("Your own permission doesn't cover the agent. A loop asks about its own commands when you run it or give it a time.")
                WireButton("Allow the agent", onClick = { driver.grant(target, LaunchSource.AGENT); status = "For a day, or until Fonebrew closes, the agent may ask to run commands on ${target.label}. It still asks you before each one." })
            }
        }
        RecipesSection(termuxReady = target is RunTarget.Termux, onRunStep = { type(it) }, onMessage = { status = it })
    }
    if (busy || output.isNotBlank() || outcome != null) run.title?.let { Hint(if (busy) "Running: $it" else it) }
    status?.let { Hint(it) }

    when (val g = gate) {
        null, Preflight.Allowed -> {}
        is Preflight.NeedsGrant -> AskSheet("Allow ${target?.label} to run commands?", "This covers running commands there and nothing else.", "Allow", {
            target?.let { t ->
                driver.grant(t)
                gate = null
                begin()      // re-asks authority for real; a confirmation-required target will then show its own prompt
            }
        }, { gate = null })
        is Preflight.NeedsConfirmation -> AskSheet("Run this on ${target?.label}?", "$command\n\nIt runs outside this phone, so Fonebrew asks every time.", "Run it", { target?.let { launch(it, Confirmation(g.promptRef)) } }, { gate = null })
    }

    error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    outcome?.let { o ->
        Spacer(Modifier.height(8.dp))
        OutcomeBox(o)
    }
    leftOut?.let { Spacer(Modifier.height(6.dp)); Hint(it) }
    writeBack?.let { wb -> if (wb == WriteBackState.Pending && run.busy) "Waiting for the run to end before its files come back." else wb.said() }?.let {
        Spacer(Modifier.height(6.dp))
        Hint(it)
    }
    if (output.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        WireBox { Text(output, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
    }

    // ---- reattach: runs that outlive the screen (or the app) are found again from the journal and the job's own files
    var recent by remember { mutableStateOf(container.runJournal.all().sortedByDescending { it.startedAtMs }.take(6)) }
    LaunchedEffect(busy) { recent = container.runJournal.all().sortedByDescending { it.startedAtMs }.take(6) }
    if (recent.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Text("Recent runs", style = MaterialTheme.typography.labelMedium)
        recent.forEach { e ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(e.commandLabel.take(40) + ". " + (e.finalState?.lowercase()?.replace('_', ' ') ?: "May still be running"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (e.finalState == null && !busy) WireButton("Follow it", onClick = {
                    run.scope.launch {
                        val provider = if (e.targetId == RunTarget.Termux.targetId) container.termuxExecutionProvider else container.localExecutionProvider
                        val handle = provider.reconnect(ReconnectTokenHandle(e.reconnectToken))
                        if (handle == null) { error = "That run can no longer be found."; return@launch }
                        run.clear(); gate = null; run.title = e.commandLabel.take(60)
                        status = handle.state.name.lowercase().replace('_', ' ') + (handle.stateReason?.let { ". $it" } ?: "")
                        if (handle.state != ExecutionState.TARGET_STATE_UNKNOWN || e.targetId == RunTarget.Termux.targetId) run.follow(Launch.Started(handle, provider), if (e.targetId == RunTarget.Termux.targetId) RunTarget.Termux else RunTarget.Local, e.commandLabel, container.projectRunner.filesOf(e.handleId))
                    }
                })
            }
            val files by remember(e.handleId, busy) { container.projectRunner.filesOf(e.handleId) ?: kotlinx.coroutines.flow.MutableStateFlow(WriteBackState.NotApplicable) }.collectAsState()
            if (!busy) files.said()?.let { Hint(it) }
        }
    }
}

/** How a run ended. One that lacked a program says so, with the line that brings it, since the code was never reached. */
@Composable
private fun OutcomeBox(o: RunOutcome) = WireBox {
    val gone = o.missing
    Text(
        when { o.succeeded -> "It worked"; o.exitState == dev.fonebrew.contracts.execution.ExecutionExitState.TARGET_STATE_UNKNOWN -> "It isn't known how it ended. Look there before you run it again"; gone != null -> "It couldn't run"; else -> "It did not work: " + o.exitState.name.lowercase().replace('_', ' ') },
        style = MaterialTheme.typography.bodyMedium,
    )
    if (gone != null) SelectionContainer { Text(gone.words, style = MaterialTheme.typography.bodyMedium) }
    Text(o.targetLabel + (o.durationMs?.let { ", ${it / 1000.0} s" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
