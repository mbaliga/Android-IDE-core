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
    data class Started(
        val started: Launch.Started, val writeBack: StateFlow<WriteBackState>,
        /** What a run that failed says it could not find, asked once it has ended: see [MissingTool]. */
        val missing: (output: String) -> MissingTool? = { null },
    ) : ProjectLaunch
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
            RunTarget.Local -> fromLaunch(launcher(base.copy(workDir = project.directory), confirmation), NO_FILES) { MissingTool.find(command, it, onPhone = true) }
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
        // 2. mirror; a run that was abandoned a day ago and more gives back its room, and what it had installed
        runCatching { m.collectGarbage(ABANDONED_MINUTES) }
        val mirrored = try { m.upload(project.workspace) } catch (e: WorkspaceMirror.MirrorException) { return ProjectLaunch.Unavailable(e.message ?: "The project couldn't be copied to Termux.") }
        // 3. launch (authority is evaluated again here; the preflight above is not a permit)
        val state = MutableStateFlow<WriteBackState>(WriteBackState.Pending)
        // a per-project directory that outlives the run, for toolchain state (virtualenv, cargo target, npm prefix)
        val withEnv = base.copy(workDir = mirrored.scratchDir, env = base.env + ("FONEBREW_ENV" to m.envDir(project.workspace.projectId)))
        return when (val l = launcher(withEnv, confirmation)) {
            is Launch.Started -> {
                scope.launch { supervise(project, m, mirrored, l, state) }
                ProjectLaunch.Started(l, state.asStateFlow()) { output ->
                    val packageJson = if ("package.json" in mirrored.files) try { project.workspace.read("package.json", 1L shl 20).bytes.decodeToString() } catch (_: dev.fonebrew.domain.project.WorkspaceException) { null } else null
                    MissingTool.find(base.command, output, onPhone = false, packageJson, hasNodeModules = "node_modules" in mirrored.brought)
                }
            }
            is Launch.Refused -> { m.keepInstalled(mirrored.runId); m.discard(mirrored.runId); ProjectLaunch.Refused(l.why) }
            is Launch.Unavailable -> { m.keepInstalled(mirrored.runId); m.discard(mirrored.runId); ProjectLaunch.Unavailable(l.reason) }
        }
    }

    private suspend fun supervise(project: ProjectRef, m: WorkspaceMirror, mirrored: WorkspaceMirror.Mirrored, l: Launch.Started, state: MutableStateFlow<WriteBackState>) {
        val lease: Job = scope.launch { while (true) { delay(leaseEveryMs); runCatching { m.touchLease(mirrored.runId) } } }
        var receipt: dev.fonebrew.contracts.execution.ExecutionReceipt? = null
        try { l.events().collect { if (it is ExecutionEvent.ReceiptReady) receipt = it.receipt } } finally { lease.cancel() }
        val exit = receipt?.exitState
        // The command has ended, so what it installed can wait for the next run. While that isn't known it stays where it is.
        if (exit != null && exit != ExecutionExitState.TARGET_STATE_UNKNOWN) runCatching { m.keepInstalled(mirrored.runId) }
        when (exit) {
            ExecutionExitState.SUCCEEDED_UNVERIFIED, ExecutionExitState.SUCCEEDED -> {
                state.value = try {
                    val report = m.writeBack(project.workspace, mirrored, writeBackPolicy)
                    if (report.conflicts.isEmpty()) m.discard(mirrored.runId)
                    WriteBackState.Done(report)
                } catch (e: WorkspaceMirror.MirrorException) { WriteBackState.Failed(e.message ?: "The results couldn't be copied back.") }
            }
            ExecutionExitState.TARGET_STATE_UNKNOWN, null -> state.value = WriteBackState.Skipped("the outcome is unknown; Termux's copy of the files was kept")
            else -> { state.value = WriteBackState.Skipped("the command did not succeed, so its files were not copied back"); runCatching { m.discard(mirrored.runId) } }
        }
    }

    private fun fromLaunch(l: Launch, wb: WriteBackState, missing: (String) -> MissingTool?): ProjectLaunch = when (l) {
        is Launch.Started -> ProjectLaunch.Started(l, MutableStateFlow(wb).asStateFlow(), missing)
        is Launch.Refused -> ProjectLaunch.Refused(l.why)
        is Launch.Unavailable -> ProjectLaunch.Unavailable(l.reason)
    }

    private companion object {
        val NO_FILES: WriteBackState = WriteBackState.NotApplicable
        const val ABANDONED_MINUTES = 24 * 60
    }
}
