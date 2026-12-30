package dev.fonebrew.domain.project

import dev.fonebrew.domain.agent.Asking
import dev.fonebrew.domain.agent.ParamSpec
import dev.fonebrew.domain.agent.RepoEntry
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.agent.AgentRepo
import dev.fonebrew.domain.agent.SideEffect
import dev.fonebrew.domain.agent.ToolRegistry
import dev.fonebrew.domain.agent.ToolResult
import dev.fonebrew.domain.agent.ToolSpec
import dev.fonebrew.domain.diff.ChangeOp
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.editor.buffer.OpenResult
import dev.fonebrew.domain.editor.buffer.TextBuffer
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.client.GitClientException

/**
 * The agent's door onto a LOCAL project: the same [ProjectWorkspace] the editor writes through and
 * the same [ProjectGit] the Git screen calls, so a human edit and an agent edit meet identical
 * guards (path containment, compare-and-set, `.git` protection, consent per call).
 */

/** Read-only repo view for the multi-step agent, over the project workspace. `.git` is never listed. */
class ProjectAgentRepo(private val ws: ProjectWorkspace) : AgentRepo {
    override suspend fun list(path: String): RepoOutcome<List<RepoEntry>> = try {
        RepoOutcome.Ok(ws.list(path).map { RepoEntry(it.name, it.path, it.isDirectory, if (it.isDirectory) null else it.size) })
    } catch (e: WorkspaceException) {
        if (e.kind == WorkspaceErrorKind.NOT_FOUND) RepoOutcome.Missing else RepoOutcome.Failed(e.message ?: "cannot list")
    }

    override suspend fun read(path: String): RepoOutcome<String> = try {
        val f = ws.read(path)
        when (val o = TextBuffer.open(f.bytes)) {
            is OpenResult.Refused -> RepoOutcome.Failed("not a text file (${o.reason})")
            is OpenResult.Opened -> RepoOutcome.Ok(o.buffer.toString())
        }
    } catch (e: WorkspaceException) {
        if (e.kind == WorkspaceErrorKind.NOT_FOUND) RepoOutcome.Missing else RepoOutcome.Failed(e.message ?: "cannot read")
    }
}

/**
 * Applies a REVIEWED change set (what [dev.fonebrew.ui.ide.ReviewSheet] approved) to the project.
 * Every modify goes through [DocumentSession] — the open buffer if the editor has that file open
 * (so the user sees the edit appear as an undoable change), else a fresh session — and a change is
 * applied only if the file still equals what the agent read (`oldText`); anything else is reported
 * per file as stale, never guessed at. Creates refuse to clobber; deletes check the content first.
 */
class ProjectEditApplier(
    private val ws: ProjectWorkspace,
    private val journal: DraftJournal,
    /** The editor's already-open session for [path], if any. */
    private val openSession: (path: String) -> DocumentSession? = { null },
    /** `true` = save immediately; `false` = leave the edit in the open buffer as an unsaved change. */
    private val saveOpenBuffers: Boolean = false,
) {
    sealed interface Result {
        data class Applied(val path: String, val savedToDisk: Boolean) : Result
        data class Stale(val path: String) : Result
        data class Failed(val path: String, val reason: String) : Result
    }

    fun apply(changes: ChangeSet): List<Result> = changes.effective.map { fc -> applyOne(fc.path, fc.op, fc.oldText, fc.newText) }

    private fun applyOne(rawPath: String, op: ChangeOp, oldText: String, newText: String): Result {
        val path = try { WorkspacePaths.normalize(rawPath) } catch (e: WorkspaceException) { return Result.Failed(rawPath, e.message ?: "bad path") }
        return try {
            when (op) {
                ChangeOp.CREATE -> when (ws.write(path, newText.toByteArray(Charsets.UTF_8), createOnly = true)) {
                    is WsWrite.Saved -> Result.Applied(path, true)
                    is WsWrite.Conflict -> Result.Stale(path)
                }
                ChangeOp.DELETE -> {
                    val cur = ws.read(path)
                    val text = (TextBuffer.open(cur.bytes) as? OpenResult.Opened)?.buffer?.toString()
                    if (text != oldText) Result.Stale(path) else if (journal.get(path).let { it != null && it.text != text }) Result.Failed(path, UNSAVED) else { ws.delete(path); Result.Applied(path, true) }
                }
                ChangeOp.MODIFY -> {
                    val open = openSession(path)
                    if (open != null) {
                        when (open.applyApproved(oldText, newText)) {
                            ApplyResult.Applied -> if (saveOpenBuffers) saved(path, open.save()) else Result.Applied(path, false)
                            ApplyResult.Stale -> Result.Stale(path)
                            is ApplyResult.Refused -> Result.Failed(path, "the editor rejected the change")
                        }
                    } else {
                        when (val o = DocumentSession.open(ws, path, journal)) {
                            is DocumentSession.Companion.Opened.Refused -> Result.Failed(path, o.detail)
                            // Saving would let go of the words kept for this file.
                            is DocumentSession.Companion.Opened.Ok -> if (o.recovered != null) Result.Failed(path, UNSAVED) else when (o.session.applyApproved(oldText, newText)) {
                                ApplyResult.Applied -> saved(path, o.session.save())
                                ApplyResult.Stale -> Result.Stale(path)
                                is ApplyResult.Refused -> Result.Failed(path, "the editor rejected the change")
                            }
                        }
                    }
                }
            }
        } catch (e: WorkspaceException) {
            if (e.kind == WorkspaceErrorKind.NOT_FOUND) Result.Stale(path) else Result.Failed(path, e.message ?: "failed")
        }
    }

    private fun saved(path: String, o: SaveOutcome): Result = when (o) {
        is SaveOutcome.Saved -> Result.Applied(path, true)
        is SaveOutcome.Conflict -> Result.Stale(path)
        SaveOutcome.ReadOnly -> Result.Failed(path, "file is read-only (too large to edit)")
        is SaveOutcome.Unrepresentable -> Result.Failed(path, "the file's encoding cannot represent the new text")
        is SaveOutcome.Failed -> Result.Failed(path, o.message)
    }

    private companion object { const val UNSAVED = "it has words you haven't saved. Open it, and save them or let them go" }
}

/**
 * Git tools for the agent, registered into the SAME [ToolRegistry] the read/propose tools use, so the
 * loop's per-class consent policy governs them: status is READ_LOCAL (auto), staging/committing are
 * WRITE_LOCAL (asks per call), pull/push are NETWORK (asks per call). Deliberately NOT offered:
 * discard, force push, abort/reset, branch deletion — destructive operations stay human-only.
 */
/**
 * `run_command` for the agent. It is a WRITE_LOCAL tool, so the agent loop asks the person before every
 * call (the per-call consent gate); on top of that the guarded launcher asks the authority engine as the
 * AGENT principal, which only passes if the user has separately allowed the agent on that target.
 */
object ProjectRunTools {
    fun register(registry: ToolRegistry, commands: dev.fonebrew.domain.execution.CommandPort): ToolRegistry = registry.register(
        ToolSpec(
            "run_command", SideEffect.WRITE_LOCAL,
            "run a shell command in the project (target 'phone' = this phone's shell, 'termux' = the user's Termux); the command line is the body, optional wait in seconds",
            params = listOf(ParamSpec("target", required = false), ParamSpec("project", required = false), ParamSpec("wait", dev.fonebrew.domain.agent.ParamType.INT, required = false)),
            takesBody = true, kind = dev.fonebrew.domain.drift.ActKind.COMMAND,
        ) { a ->
            val cmd = a.body.orEmpty().trim()
            if (cmd.isEmpty()) return@ToolSpec ToolResult.error("run_command: empty command")
            if (cmd.length > 4096) return@ToolSpec ToolResult.error("run_command: command too long")
            val o = commands.run(dev.fonebrew.domain.execution.LaunchSource.AGENT, cmd, a.text("target").ifBlank { "phone" }, a.text("project").ifBlank { null }, (a.int("wait") ?: 120).coerceIn(1, 600))
            if (o.ok) ToolResult.ok("ran: ${cmd.take(60)}", o.text) else o.kind.name.lowercase().replace('_', ' ').let { ToolResult.error("$it: ${o.text}", "$it:\n${o.text}") }
        },
    )
}

object ProjectGitTools {
    fun register(registry: ToolRegistry, git: ProjectGit, projectPath: String, identity: () -> Identity?): ToolRegistry {
        registerStage(registry, git, projectPath, identity)
        return registerSharing(registry, git, projectPath, identity)
    }

    /** Seeing where the branch stands, and exchanging it with its remote; every exchange is asked for. */
    fun registerSharing(registry: ToolRegistry, git: ProjectGit, projectPath: String, identity: () -> Identity?, onPulled: () -> Unit = {}): ToolRegistry {
        registry.register(ToolSpec("git_status", SideEffect.READ_LOCAL, "show the branch, ahead/behind, changed files and any unfinished merge") { _ ->
            guard { val s = git.status(projectPath); ToolResult.ok("branch ${s.branch ?: "(detached)"}, ${s.files.size} changed", render(s)) }
        })
        registry.register(ToolSpec("git_pull", SideEffect.NETWORK, "fetch and bring the current branch up to date (merges if diverged)", asking = {
            val o = git.outgoing(projectPath)
            Asking("From ${o.address}\ninto ${o.branch}", "It fetches what is new there and joins it with the files here.")
        }) { _ ->
            if (identity() == null) ToolResult.error("git_pull: no name and email are set for commits, and joining two branches makes one; the user has to set them first") else guard {
                val r = git.pull(projectPath, identity = identity())
                val left = if (r is PullResult.Conflicts) emptyMap() else git.innerFollow(projectPath)
                onPulled()
                val inside = left.entries.joinToString("") { (p, why) -> "\nThe project inside, $p, is not at the version this one asks for: $why" }
                when (r) {
                    PullResult.UpToDate -> ToolResult.ok("already up to date$inside")
                    is PullResult.FastForwarded -> ToolResult.ok("fast-forwarded to ${r.head.take(10)}$inside")
                    is PullResult.Merged -> ToolResult.ok("merged cleanly as ${r.head.take(10)}$inside")
                    is PullResult.Conflicts -> ToolResult.error("merge stopped with conflicts in: ${r.paths.joinToString(", ")}. The user must resolve them; do not retry.")
                }
            }
        })
        registry.register(ToolSpec("git_push", SideEffect.NETWORK, "push the current branch to its remote (never forced)", asking = {
            git.outgoing(projectPath).let { Asking(it.inFull(), if (it.isNew) "The branch isn't there yet, so this makes it." else null) }
        }) { _ ->
            guard { git.push(projectPath); ToolResult.ok("pushed") }
        })
        return registry
    }

    private fun registerStage(registry: ToolRegistry, git: ProjectGit, projectPath: String, identity: () -> Identity?) {
        registry.register(ToolSpec(
            "git_stage", SideEffect.WRITE_LOCAL, "stage files for the next commit (paths, one per line in the body)",
            takesBody = true,
        ) { a ->
            val paths = a.body.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (paths.isEmpty()) ToolResult.error("git_stage: no paths given")
            else if (paths.size > 200) ToolResult.error("git_stage: at most 200 paths per call")
            else paths.firstNotNullOfOrNull { p -> runCatching { WorkspacePaths.normalize(p) }.exceptionOrNull()?.let { "bad path '$p': ${it.message}" } }
                ?.let { ToolResult.error(it) }
                ?: guard { git.stage(projectPath, paths.map { WorkspacePaths.normalize(it) }); ToolResult.ok("staged ${paths.size} path(s)") }
        })
        registry.register(ToolSpec("git_commit", SideEffect.WRITE_LOCAL, "commit what is staged with the message in the body", takesBody = true) { a ->
            val msg = a.body.orEmpty().trim()
            val who = identity()
            when {
                msg.isEmpty() -> ToolResult.error("git_commit: empty message")
                who == null -> ToolResult.error("git_commit: no author identity is set; the user must set one first")
                else -> guard { ToolResult.ok("committed " + git.commit(projectPath, msg, who).take(10)) }
            }
        })
    }

    private fun render(s: ProjectStatus): String = buildString {
        append("branch: ").append(s.branch ?: "(detached)")
        s.upstream?.let { append(" -> ").append(it).append(" (ahead ").append(s.ahead).append(", behind ").append(s.behind).append(')') }
        append('\n')
        s.operation?.let { append("UNFINISHED ").append(it.kind).append(": unresolved ").append(it.unresolved.joinToString(", ")).append('\n') }
        if (s.files.isEmpty()) append("(clean)") else s.files.take(100).forEach {
            // git status --porcelain style: untracked is "??", otherwise staged then unstaged column
            if (it.unstaged == dev.fonebrew.domain.gitcore.Change.UNTRACKED) append("?? ")
            else append(it.staged?.code ?: ' ').append(it.unstaged?.code ?: ' ').append(' ')
            append(it.path).append('\n')
        }
    }

    private suspend fun guard(body: suspend () -> ToolResult): ToolResult = try {
        body()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: GitClientException) {
        ToolResult.error(e.failure.explanation)
    } catch (e: dev.fonebrew.domain.gitcore.GitException) {
        ToolResult.error(e.message ?: "git error")
    }
}
