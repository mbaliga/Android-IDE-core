package dev.fonebrew.domain.execution

import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionExitState
import dev.fonebrew.contracts.execution.ExecutionState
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
    /** The run did not end in a way that makes its files worth bringing back (failed, cancelled, unknown). [left] are the files it had changed; null when that isn't known. */
    data class Skipped(val why: String, val left: List<String>? = null) : WriteBackState
    /** [kept] is where Termux still has what didn't come back. */
    data class Done(val report: WorkspaceMirror.WriteBackReport, val kept: String? = null) : WriteBackState
    data class Failed(val why: String) : WriteBackState

    /** What became of the files, for whoever asked for the run: a person, the agent or a loop. Null when there is nothing to tell. */
    fun said(): String? = when (this) {
        NotApplicable -> null
        Pending -> "The files it changed are still being copied back from Termux."
        is Failed -> "What it changed was not brought back. ${why.trimEnd('.')}."
        is Skipped -> when {
            left == null -> "What it changed, if anything, was not brought back, because $why."
            left.isEmpty() -> null
            else -> "What it changed was not brought back, because $why: ${some(left)}."
        }
        is Done -> listOfNotNull(
            listOfNotNull(some("Changed", report.updated), some("New", report.created), some("Deleted", report.deleted)).joinToString(" ").ifEmpty { null },
            report.conflicts.takeIf { it.isNotEmpty() }?.let { "Not brought back, because they were changed here while it ran: ${some(it)}." },
            report.skipped.takeIf { it.isNotEmpty() }?.let { all ->
                all.groupBy { reason(it.reason) }.map { (why, files) -> "Not brought back, because $why: ${some(files.map { it.path })}." }.joinToString(" ")
            },
            kept?.let { "Termux keeps its copy for a day, in $it." },
        ).joinToString(" ").ifEmpty { null }
    }

    private fun some(word: String, files: List<String>) = if (files.isEmpty()) null else "$word: ${some(files)}."
    private fun some(files: List<String>) = files.take(MOST).joinToString(", ") + if (files.size > MOST) " and ${files.size - MOST} more" else ""
    private fun reason(r: String) = when {
        r == WorkspaceMirror.NOT_DELETED -> "deleting them here waits until everything new can come back"
        "per-file limit" in r -> "each is too large"
        "total size" in r -> "together they are too large"
        else -> "they couldn't be copied (${r.removePrefix("failed: ").replace('_', ' ')})"
    }

    private companion object { const val MOST = 12 }
}

sealed interface ProjectLaunch {
    data class Started(
        val started: Launch.Started, val writeBack: StateFlow<WriteBackState>,
        /** What a run that failed says it could not find, asked once it has ended: see [MissingTool]. */
        val missing: (output: String) -> MissingTool? = { null },
        /** What of the project the command didn't have, in words; null when it had it all. */
        val leftOut: String? = null,
    ) : ProjectLaunch
    data class Refused(val why: Preflight) : ProjectLaunch
    data class Unavailable(val reason: String) : ProjectLaunch
}

/**
 * "Run this command in this project" for the on-phone targets, through [GuardedLauncher] only.
 *  - **This phone**: the command runs in the project's own directory (same app, same files) — no copy.
 *  - **Termux**: authority is checked FIRST (nothing is copied for a run that would be refused), then the
 *    project is mirrored into a fresh per-run scratch directory, the command runs there, and on success the
 *    changes, what it deleted included, come back conflict-aware ([WorkspaceMirror.writeBack]); the scratch is discarded unless there
 *    were conflicts or the run's outcome is unknown (a possibly-still-running command keeps its files). A
 *    lease is refreshed while the run is alive so cleanup can never delete a live run's directory.
 * Android may close the app while a run goes on. The run is then in [away], and [takeUp] brings its files back.
 * SSH and CI targets do not use project files from this phone.
 */
class ProjectRunner(
    private val launcher: suspend (LaunchRequest, Confirmation?) -> Launch,
    private val preflight: suspend (LaunchRequest) -> Preflight,
    private val mirror: WorkspaceMirror?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val leaseEveryMs: Long = 60_000,
    /** A command here deletes for good as well, and a person allowed this one, so what it deleted goes here too. */
    private val writeBackPolicy: WorkspaceMirror.WriteBackPolicy = WorkspaceMirror.WriteBackPolicy(applyDeletes = true),
    private val away: AwayRuns = AwayRuns.None,
    /** Keeps the app from being closed while the named run goes on and its files travel. */
    private val hold: (handleId: String, on: Boolean) -> Unit = { _, _ -> },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val files = java.util.concurrent.ConcurrentHashMap<String, MutableStateFlow<WriteBackState>>()

    /** What becomes of the files of a Termux run started, or taken up again, since the app opened. */
    fun filesOf(handleId: String): StateFlow<WriteBackState>? = files[handleId]?.asStateFlow()

    /**
     * Goes on with the runs whose files were still away when the app was closed. [endedAs] is how a run ended, null
     * while that isn't known; [reconnect] finds one that may still be going.
     */
    suspend fun takeUp(projectOf: (projectId: String) -> ProjectRef?, endedAs: (handleId: String) -> ExecutionExitState?, reconnect: suspend (token: String) -> Launch.Started?) {
        val m = mirror ?: return
        for (run in away.all()) {
            val project = projectOf(run.projectId)
            // Termux has let go of its copy after a day.
            if (project == null || now() - run.startedAtMs > ABANDONED_MINUTES * 60_000L) { away.remove(run.handleId); continue }
            val state = MutableStateFlow<WriteBackState>(WriteBackState.Pending)
            if (files.putIfAbsent(run.handleId, state) != null) continue // it is being looked after already
            val ended = endedAs(run.handleId)
            if (ended != null) scope.launch { settle(project, m, run.mirrored, run.handleId, ended, state) }
            else {
                val l = reconnect(run.token)
                if (l == null) settle(project, m, run.mirrored, run.handleId, null, state) else scope.launch { supervise(project, m, run.mirrored, l, state) }
            }
        }
    }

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
        val mirrored = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { m.upload(project.workspace) } } catch (e: WorkspaceMirror.MirrorException) { return ProjectLaunch.Unavailable(e.message ?: "The project couldn't be copied to Termux.") }
        // 3. launch (authority is evaluated again here; the preflight above is not a permit)
        val state = MutableStateFlow<WriteBackState>(WriteBackState.Pending)
        // a per-project directory that outlives the run, for toolchain state (virtualenv, cargo target, npm prefix)
        val withEnv = base.copy(workDir = mirrored.scratchDir, env = base.env + ("FONEBREW_ENV" to m.envDir(project.workspace.projectId)))
        return when (val l = launcher(withEnv, confirmation)) {
            is Launch.Started -> {
                val id = l.handle.handleId
                files[id] = state
                l.handle.reconnectToken?.let { t -> runCatching { away.put(AwayRun(id, t.token, project.workspace.projectId, base.command, now(), mirrored)) } }
                hold(id, true)
                scope.launch { try { supervise(project, m, mirrored, l, state) } finally { hold(id, false) } }
                ProjectLaunch.Started(l, state.asStateFlow(), { output ->
                    val packageJson = if ("package.json" in mirrored.files) try { project.workspace.read("package.json", 1L shl 20).bytes.decodeToString() } catch (_: dev.fonebrew.domain.project.WorkspaceException) { null } else null
                    MissingTool.find(base.command, output, onPhone = false, packageJson, hasNodeModules = "node_modules" in mirrored.brought)
                }, leftOut(mirrored))
            }
            is Launch.Refused -> { m.keepInstalled(mirrored.runId); m.discard(mirrored.runId); ProjectLaunch.Refused(l.why) }
            is Launch.Unavailable -> { m.keepInstalled(mirrored.runId); m.discard(mirrored.runId); ProjectLaunch.Unavailable(l.reason) }
        }
    }

    private fun leftOut(m: WorkspaceMirror.Mirrored): String? = m.skipped.filter { "excluded directory" !in it.reason }.takeIf { it.isNotEmpty() }?.let { all ->
        "Termux didn't have ${all.take(6).joinToString { it.path }}${if (all.size > 6) " and ${all.size - 6} more" else ""}: links and files over 8 MB aren't copied there."
    }

    private suspend fun supervise(project: ProjectRef, m: WorkspaceMirror, mirrored: WorkspaceMirror.Mirrored, l: Launch.Started, state: MutableStateFlow<WriteBackState>) {
        val lease: Job = scope.launch { while (true) { delay(leaseEveryMs); runCatching { m.touchLease(mirrored.runId) } } }
        var receipt: dev.fonebrew.contracts.execution.ExecutionReceipt? = null
        try {
            l.events().collect {
                if (it is ExecutionEvent.ReceiptReady) receipt = it.receipt
                // Termux doesn't answer. That can last for ever, and nothing travels meanwhile.
                if (it is ExecutionEvent.StateChanged && it.newState == ExecutionState.TARGET_STATE_UNKNOWN) hold(l.handle.handleId, false)
            }
        } finally { lease.cancel() }
        settle(project, m, mirrored, l.handle.handleId, receipt?.exitState, state)
    }

    /** The run has ended: its files come back, or it is said why they don't. */
    private suspend fun settle(project: ProjectRef, m: WorkspaceMirror, mirrored: WorkspaceMirror.Mirrored, handleId: String, exit: ExecutionExitState?, state: MutableStateFlow<WriteBackState>) {
        var over = true
        // The command has ended, so what it installed can wait for the next run. While that isn't known it stays where it is.
        if (exit != null && exit != ExecutionExitState.TARGET_STATE_UNKNOWN) runCatching { m.keepInstalled(mirrored.runId) }
        when (exit) {
            ExecutionExitState.SUCCEEDED_UNVERIFIED, ExecutionExitState.SUCCEEDED -> {
                state.value = try {
                    val report = m.writeBack(project.workspace, mirrored, writeBackPolicy)
                    val whole = report.conflicts.isEmpty() && report.skipped.isEmpty()
                    if (whole) m.discard(mirrored.runId)
                    WriteBackState.Done(report, if (whole) null else mirrored.scratchDir)
                } catch (e: WorkspaceMirror.MirrorException) {
                    over = false // Termux keeps its copy for a day, and the next start of the app tries again
                    WriteBackState.Failed((e.message ?: "The results couldn't be copied back.").trimEnd('.') + ". Fonebrew tries again the next time it starts")
                }
            }
            ExecutionExitState.TARGET_STATE_UNKNOWN, null -> state.value = WriteBackState.Skipped("how it ended isn't known, so Termux keeps its copy of the files")
            else -> {
                val left = try { m.changed(mirrored) } catch (_: WorkspaceMirror.MirrorException) { null }
                state.value = WriteBackState.Skipped(if (exit == ExecutionExitState.CANCELLED) "the command was stopped" else "the command did not succeed", left)
                runCatching { m.discard(mirrored.runId) }
            }
        }
        if (over) away.remove(handleId)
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
