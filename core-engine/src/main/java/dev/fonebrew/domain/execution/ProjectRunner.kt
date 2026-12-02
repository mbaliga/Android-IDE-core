package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.runtime.termux.WorkspaceMirror
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What a run needs to know about the project it runs in. [directory] is the real path on this phone (app-private). */
class ProjectRef(val label: String, val directory: String, val workspace: ProjectWorkspace)

/** What happened to the files after a Termux run. */
sealed interface WriteBackState {
    /** No files travel for this target (this phone runs in the project directory itself). */
    object NotApplicable : WriteBackState
    object Pending : WriteBackState
    /** The run did not end in a way that makes its files worth bringing back (failed, cancelled, unknown). */
    data class Skipped(val why: String) : WriteBackState
    data class Done(val report: WorkspaceMirror.WriteBackReport) : WriteBackState
    data class Failed(val why: String) : WriteBackState
}

sealed interface ProjectLaunch {
    data class Started(val started: Launch.Started, val writeBack: StateFlow<WriteBackState>) : ProjectLaunch
    data class Refused(val why: Preflight) : ProjectLaunch
    data class Unavailable(val reason: String) : ProjectLaunch
}

/**
 * "Run this command in this project" for the on-phone targets, through [GuardedLauncher] only.
 *  - **This phone**: the command runs in the project's own directory (same app, same files) — no copy.
 *  - **Termux**: authority is checked FIRST (nothing is copied for a run that would be refused), then the
 *    project is mirrored into a fresh per-run scratch directory, the command runs there, and on success the
 *    changes come back conflict-aware ([WorkspaceMirror.writeBack]); the scratch is discarded unless there
 *    were conflicts or the run's outcome is unknown (a possibly-still-running command keeps its files). A
 *    lease is refreshed while the run is alive so cleanup can never delete a live run's directory.
 * SSH and CI targets do not use project files from this phone.
 */
class ProjectRunner(
    private val launcher: suspend (LaunchRequest, Confirmation?) -> Launch,
    private val preflight: suspend (LaunchRequest) -> Preflight,
    private val mirror: WorkspaceMirror?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val leaseEveryMs: Long = 60_000,
    private val writeBackPolicy: WorkspaceMirror.WriteBackPolicy = WorkspaceMirror.WriteBackPolicy(),
) {
    suspend fun run(project: ProjectRef, source: LaunchSource, target: RunTarget, command: String, args: List<String> = emptyList(), env: Map<String, String> = emptyMap(), wallClockSeconds: Long? = null, confirmation: Confirmation? = null): ProjectLaunch {
        val base = LaunchRequest(source, target, command, args, null, env, wallClockSeconds, projectLabel = project.label)
        return when (target) {
            RunTarget.Local -> fromLaunch(launcher(base.copy(workDir = project.directory), confirmation), NO_FILES)
            RunTarget.Termux -> runInTermux(project, base, confirmation)
            else -> ProjectLaunch.Unavailable("${target.label} does not use the files on this phone; pick This phone or Termux to run in the project.")
        }
    }

    private suspend fun runInTermux(project: ProjectRef, base: LaunchRequest, confirmation: Confirmation?): ProjectLaunch {
        val m = mirror ?: return ProjectLaunch.Unavailable("Termux file transfer is not available.")
        // 1. authority first: a run that would be refused must not copy anything
        when (val p = preflight(base)) {
            Preflight.Allowed -> Unit
            is Preflight.NeedsConfirmation -> if (confirmation?.promptRef != p.promptRef) return ProjectLaunch.Refused(p)
            is Preflight.NeedsGrant -> return ProjectLaunch.Refused(p)
        }
        // 2. mirror
        val mirrored = try { m.upload(project.workspace) } catch (e: WorkspaceMirror.MirrorException) { return ProjectLaunch.Unavailable(e.message ?: "could not copy the project to Termux") }
        // 3. launch (authority is evaluated again here; the preflight above is not a permit)
        val state = MutableStateFlow<WriteBackState>(WriteBackState.Pending)
        // a per-project directory that outlives the run, for toolchain state (virtualenv, cargo target, npm prefix)
        val withEnv = base.copy(workDir = mirrored.scratchDir, env = base.env + ("FONEBREW_ENV" to m.envDir(project.workspace.projectId)))
        return when (val l = launcher(withEnv, confirmation)) {
            is Launch.Started -> {
                scope.launch { supervise(project, m, mirrored, l, state) }
                ProjectLaunch.Started(l, state.asStateFlow())
            }
            is Launch.Refused -> { m.discard(mirrored.runId); ProjectLaunch.Refused(l.why) }
            is Launch.Unavailable -> { m.discard(mirrored.runId); ProjectLaunch.Unavailable(l.reason) }
        }
    }

    private suspend fun supervise(project: ProjectRef, m: WorkspaceMirror, mirrored: WorkspaceMirror.Mirrored, l: Launch.Started, state: MutableStateFlow<WriteBackState>) {
        val lease: Job = scope.launch { while (true) { delay(leaseEveryMs); runCatching { m.touchLease(mirrored.runId) } } }
        var receipt: dev.fonebrew.contracts.execution.ExecutionReceipt? = null
        try { l.events().collect { if (it is ExecutionEvent.ReceiptReady) receipt = it.receipt } } finally { lease.cancel() }
        val exit = receipt?.exitState
        when (exit) {
            ExecutionExitState.SUCCEEDED_UNVERIFIED, ExecutionExitState.SUCCEEDED -> {
                state.value = try {
                    val report = m.writeBack(project.workspace, mirrored, writeBackPolicy)
                    if (report.conflicts.isEmpty()) m.discard(mirrored.runId)
                    WriteBackState.Done(report)
                } catch (e: WorkspaceMirror.MirrorException) { WriteBackState.Failed(e.message ?: "could not copy the results back") }
            }
            ExecutionExitState.TARGET_STATE_UNKNOWN, null -> state.value = WriteBackState.Skipped("the outcome is unknown; Termux's copy of the files was kept")
            else -> { state.value = WriteBackState.Skipped("the command did not succeed, so its files were not copied back"); runCatching { m.discard(mirrored.runId) } }
        }
    }

    private fun fromLaunch(l: Launch, wb: WriteBackState): ProjectLaunch = when (l) {
        is Launch.Started -> ProjectLaunch.Started(l, MutableStateFlow(wb).asStateFlow())
        is Launch.Refused -> ProjectLaunch.Refused(l.why)
        is Launch.Unavailable -> ProjectLaunch.Unavailable(l.reason)
    }

    private companion object { val NO_FILES: WriteBackState = WriteBackState.NotApplicable }
}
