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
import dev.fonebrew.FonebrewApp
import dev.fonebrew.contracts.execution.CancelMode
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.contracts.execution.ReconnectTokenHandle
import dev.fonebrew.domain.execution.Confirmation
import dev.fonebrew.domain.execution.Launch
import dev.fonebrew.domain.execution.LaunchRequest
import dev.fonebrew.domain.execution.LaunchSource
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
import kotlinx.coroutines.launch

/**
 * Develop -> Audit -> **Run**: run your own product's build/test command for real, on a
 * configured target, through the Execution Contract + Authority engine (WP-4/WP-5's first real
 * consumer — see [dev.fonebrew.data.execution.RunSessionDriver]). Lives inside the Audit tab
 * rather than a fifth top-level tab: the free-core Develop surface is deliberately exactly
 * Hardware/Files/Terminal/Audit (see [DevelopRoom]'s own doc comment), and Audit is already the
 * "run a check for real" surface — its existing per-item **Run** buttons fire a chat prompt
 * ([AuditChecklist.promptFor]); this panel is the one place in Audit where "Run" instead means
 * *actually execute a command on a real target and record what happened*, which is why it keeps
 * its own distinct label ("Run command") rather than colliding with those buttons' wording.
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
    val termuxInstalled = remember { container.termuxTransport.isInstalled() }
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

    var command by remember(target?.targetId) {
        mutableStateOf(when (target) { is RunTarget.Ci -> RunCommandPresets.DEFAULT_CI_WORKFLOW; null -> ""; else -> RunCommandPresets.DEFAULT_SHELL_COMMAND })
    }
    // Detection only pre-fills the editable field; it never runs anything.
    LaunchedEffect(target?.targetId, project?.id) {
        if (target == null || target is RunTarget.Ci) return@LaunchedEffect
        if (project != null) {
            val names = runCatching { container.projectWorkspace(project).list("").map { it.name } }.getOrDefault(emptyList())
            RunCommandPresets.detect(names)?.let { command = it }
            return@LaunchedEffect
        }
        val host = container.gitHostStore.hosts.value.firstOrNull() ?: return@LaunchedEffect
        val token = container.gitHostStore.token(host.id) ?: return@LaunchedEffect
        container.gitBrowse.list(host, token, "").onSuccess { entries -> RunCommandPresets.detect(entries.map { it.name })?.let { command = it } }
    }

    var gate by remember { mutableStateOf<Preflight?>(null) }
    var busy by remember { mutableStateOf(false) }
    var output by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<RunOutcome?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var writeBack by remember { mutableStateOf<WriteBackState?>(null) }
    var live by remember { mutableStateOf<Launch.Started?>(null) }

    fun request(t: RunTarget) = LaunchRequest(LaunchSource.RUN_PANEL, t, command.trim(), projectLabel = project?.name, wallClockSeconds = 1800)

    /** Collects a started run's events into the screen (also used to REATTACH to a run after leaving the app). */
    suspend fun follow(l: Launch.Started, t: RunTarget?, wb: kotlinx.coroutines.flow.StateFlow<WriteBackState>?) {
        live = l; busy = true
        val wbJob = wb?.let { scope.launch { it.collect { s -> writeBack = s } } }
        try {
            l.events().collect { event ->
                when (event) {
                    is ExecutionEvent.OutputChunk -> output = (output + event.text).takeLast(60_000)
                    is ExecutionEvent.StateChanged -> { status = event.newState.name.lowercase().replace('_', ' ') + (event.reason?.let { " - $it" } ?: ""); }
                    is ExecutionEvent.ReceiptReady -> outcome = RunOutcomes.from(event.receipt, t ?: RunTarget.Local, command)
                    is ExecutionEvent.HeartbeatReceived -> {}
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = "lost the run's event stream: ${e.message}" }
        wbJob?.cancel()
        busy = false; live = null
    }

    fun launch(t: RunTarget, confirmation: Confirmation?) {
        busy = true; output = ""; outcome = null; error = null; gate = null; writeBack = null; status = null
        scope.launch {
            val req = request(t)
            val r: ProjectLaunch = if (usesProject && project != null) {
                container.projectRunner.run(ProjectRef(project.name, container.projectRegistry.directoryOf(project).absolutePath, container.projectWorkspace(project)), LaunchSource.RUN_PANEL, t, req.command, wallClockSeconds = req.wallClockSeconds, confirmation = confirmation)
            } else when (val l = driver.launch(req, confirmation)) {
                is Launch.Started -> ProjectLaunch.Started(l, kotlinx.coroutines.flow.MutableStateFlow(WriteBackState.NotApplicable))
                is Launch.Refused -> ProjectLaunch.Refused(l.why)
                is Launch.Unavailable -> ProjectLaunch.Unavailable(l.reason)
            }
            when (r) {
                is ProjectLaunch.Started -> follow(r.started, t, r.writeBack)
                is ProjectLaunch.Refused -> { gate = r.why; busy = false }
                is ProjectLaunch.Unavailable -> {
                    error = r.reason + (if (t is RunTarget.Ci) " - add a token for this host in Settings → Global → Git & coding." else "")
                    busy = false
                }
            }
        }
    }

    fun begin() {
        val t = target ?: return
        if (command.isBlank()) return
        busy = true; error = null
        scope.launch {
            when (val g = driver.preflight(request(t))) {
                Preflight.Allowed -> launch(t, null)
                else -> { gate = g; busy = false }
            }
        }
    }

    Text("Run command", style = MaterialTheme.typography.titleSmall)
    Hint(
        "Run your project's build/test command for real - not a chat prompt. Every run goes through this app's authority " +
            "check at the moment it starts: a remote host or CI target always needs a fresh confirm; this phone and Termux run " +
            "straight through once you've allowed them once. Runs on this phone or in Termux use the project's files.",
    )
    Spacer(Modifier.height(8.dp))
    Text("Where", style = MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        targets.forEach { t -> WireButton(t.label, selected = t.targetId == selectedTargetId, enabled = !busy, onClick = { selectedTargetId = t.targetId }) }
    }
    if (!termuxInstalled) Hint("Termux is not installed, so only this phone's shell (toybox) is available locally. Install Termux for compilers and interpreters.")
    target?.let { Spacer(Modifier.height(4.dp)); ProvenanceBadge(it.provenance) }
    if (usesProject) {
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WireButton("Allow the agent here", onClick = { target?.let { driver.grant(it, LaunchSource.AGENT); status = "The agent may now ask to run commands on ${it.label} (it still asks you before each one)." } })
            WireButton("Allow Loops here", onClick = { target?.let { driver.grant(it, LaunchSource.LOOP); status = "Loops with a Run command step may now run on ${it.label} once you confirm the run." } })
        }
        Hint("The agent and Loops are separate from you: your own permission never covers them.")
        Spacer(Modifier.height(6.dp))
        Text("Project", style = MaterialTheme.typography.labelMedium)
        if (projects.isEmpty()) Hint("No project yet - clone one under Develop → Project, then run commands in it.")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            projects.forEach { p -> WireButton(p.name, selected = p.id == projectId, enabled = !busy, onClick = { projectId = p.id }) }
        }
        if (target is RunTarget.Termux) Hint("The project is copied into a private scratch folder in Termux for each run; on success, new and changed files come back - never over a file you edited meanwhile.")
    }
    Spacer(Modifier.height(8.dp))
    com.asystemofcells.hyle.cells.HyleField(command, { command = it }, label = if (target is RunTarget.Ci) "Workflow file (e.g. ci.yml)" else "Command", modifier = Modifier.fillMaxWidth())
    if (target is RunTarget.Ci) {
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WireButton("CI: ci.yml", selected = command == RunCommandPresets.DEFAULT_CI_WORKFLOW, enabled = !busy, onClick = { command = RunCommandPresets.DEFAULT_CI_WORKFLOW })
            WireButton("Self-build (phone + watch)", selected = command == dev.fonebrew.domain.builds.SelfBuild.WORKFLOW, enabled = !busy, onClick = { command = dev.fonebrew.domain.builds.SelfBuild.WORKFLOW })
        }
        if (command == dev.fonebrew.domain.builds.SelfBuild.WORKFLOW) Hint("Builds, tests and signs this app on the host's CI at the latest commit of ${(target as RunTarget.Ci).host.branch}. It never publishes. Results appear under Builds → Self-build once the run finishes.")
    }
    Spacer(Modifier.height(4.dp))
    RecipesSection(termuxReady = target is RunTarget.Termux, onRunStep = { command = it }, onMessage = { status = it })
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WireButton(if (busy) "Running…" else "Run", enabled = !busy && target != null && command.isNotBlank() && (!usesProject || project != null), onClick = { begin() })
        if (busy && live != null) WireButton("■ Stop", onClick = {
            val l = live ?: return@WireButton
            scope.launch {
                val c = l.provider.cancel(l.handle, CancelMode.COOPERATIVE)
                status = (c.knownStoppedDescription ?: "stop requested") + " (" + c.resultingState.name.lowercase().replace('_', ' ') + ")"
            }
        })
    }
    status?.let { Hint(it) }

    when (val g = gate) {
        null, Preflight.Allowed -> {}
        is Preflight.NeedsGrant -> {
            Spacer(Modifier.height(8.dp))
            WireBox {
                Text("Allow ${target?.label} to run commands?", style = MaterialTheme.typography.bodyMedium)
                Hint("No authority reaches this target yet (${g.reasonCode.lowercase().replace('_', ' ')}). Allowing scopes only this one target and this one capability - never a blanket grant.")
                Spacer(Modifier.height(6.dp))
                WireButton("Allow", onClick = {
                    val t = target ?: return@WireButton
                    driver.grant(t)
                    gate = null
                    begin()      // re-asks authority for real; a confirmation-required target will then show its own prompt
                })
            }
        }
        is Preflight.NeedsConfirmation -> {
            Spacer(Modifier.height(8.dp))
            WireBox {
                Text("Confirm: run on ${target?.label}?", style = MaterialTheme.typography.bodyMedium)
                Hint("This target is watched (${g.promptRef}) - confirm each run, on purpose, every time.")
                Spacer(Modifier.height(6.dp))
                WireButton("Confirm & run", onClick = { target?.let { launch(it, Confirmation(g.promptRef)) } })
            }
        }
    }

    error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    outcome?.let { o ->
        Spacer(Modifier.height(8.dp))
        WireBox {
            Text((if (o.succeeded) "✓ " else "✗ ") + o.exitState.name.lowercase().replace('_', ' '), style = MaterialTheme.typography.bodyMedium)
            Text(o.targetLabel + (o.durationMs?.let { " · ${it / 1000.0}s" } ?: "") + " · receipt ${o.receiptId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    writeBack?.let { wb ->
        Spacer(Modifier.height(6.dp))
        Hint(when (wb) {
            WriteBackState.NotApplicable -> ""
            WriteBackState.Pending -> "Files: waiting for the run to finish before copying results back."
            is WriteBackState.Skipped -> "Files: ${wb.why}."
            is WriteBackState.Failed -> "Files: could not be copied back - ${wb.why}."
            is WriteBackState.Done -> "Files: ${wb.report.updated.size} updated, ${wb.report.created.size} new" +
                (if (wb.report.conflicts.isNotEmpty()) ", ${wb.report.conflicts.size} NOT written because you changed them meanwhile (${wb.report.conflicts.take(3).joinToString()})" else "") +
                (if (wb.report.skipped.isNotEmpty()) ", ${wb.report.skipped.size} skipped" else "") + "."
        }.ifBlank { "" })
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
                Text((e.finalState?.lowercase()?.replace('_', ' ') ?: "may still be running") + " · " + e.commandLabel.take(40), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (e.finalState == null && !busy) WireButton("Reattach", onClick = {
                    scope.launch {
                        val provider = if (e.targetId == RunTarget.Termux.targetId) container.termuxExecutionProvider else container.localExecutionProvider
                        val handle = provider.reconnect(ReconnectTokenHandle(e.reconnectToken))
                        if (handle == null) { error = "That run can no longer be found."; return@launch }
                        output = ""; outcome = null; error = null; gate = null
                        status = handle.state.name.lowercase().replace('_', ' ') + (handle.stateReason?.let { " - $it" } ?: "")
                        if (handle.state != ExecutionState.TARGET_STATE_UNKNOWN || e.targetId == RunTarget.Termux.targetId) follow(Launch.Started(handle, provider), null, null)
                    }
                })
            }
        }
    }
}
