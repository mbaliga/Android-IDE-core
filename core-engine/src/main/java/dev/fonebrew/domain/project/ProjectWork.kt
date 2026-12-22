package dev.fonebrew.domain.project

import dev.fonebrew.domain.agent.AgentPaths
import dev.fonebrew.domain.agent.AgentWorkspace
import dev.fonebrew.domain.agent.BuiltinTools
import dev.fonebrew.domain.agent.Fetch
import dev.fonebrew.domain.agent.ParamSpec
import dev.fonebrew.domain.agent.SideEffect
import dev.fonebrew.domain.agent.ToolRegistry
import dev.fonebrew.domain.agent.ToolResult
import dev.fonebrew.domain.agent.ToolSpec
import dev.fonebrew.domain.agent.Wrote
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.drift.ActKind
import dev.fonebrew.domain.execution.CommandOutcome
import dev.fonebrew.domain.execution.CommandPort
import dev.fonebrew.domain.execution.LaunchSource
import dev.fonebrew.domain.gitcore.GitException
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.client.GitClientException
import kotlinx.coroutines.CancellationException

/**
 * What the person lets one run of the agent do without being asked again, chosen when they start it.
 * Anything not named here is asked for each time; pushing, pulling and any other command always are.
 */
data class WorkOrders(
    val editsAllowed: Boolean = false,
    /** Exactly this command, exactly there; the agent can't change either. Null: it has no test command. */
    val testCommand: String? = null,
    /** `phone` or `termux`. */
    val testTarget: String = "phone",
    val testsAllowed: Boolean = false,
    val commitsAllowed: Boolean = false,
    val waitSeconds: Int = 300,
) {
    /** The tools these orders answer for, by name. */
    val allowedTools: Set<String> get() = buildSet {
        if (editsAllowed) { add(ProjectWork.WRITE); add(ProjectWork.REPLACE); add(ProjectWork.DELETE) }
        if (testsAllowed && testCommand != null) add(ProjectWork.TEST)
        if (commitsAllowed) add(ProjectWork.COMMIT)
    }
}

/**
 * One run of the agent on the files of a project: it changes them, runs the tests, and commits. Every
 * write goes the way the editor's own saves go ([ProjectEditApplier]), so a file that changed underneath
 * is never overwritten, and an open file shows the change. The run keeps each file as it found it, which
 * is what the review afterwards shows and what [undo] puts back.
 */
class ProjectWork(
    private val projectId: String,
    private val projectPath: String,
    private val view: AgentWorkspace,
    private val applier: ProjectEditApplier,
    private val git: ProjectGit,
    private val commands: CommandPort,
    private val identity: () -> Identity?,
    private val orders: WorkOrders,
    /** Files that already had the person's own unsaved-to-Git changes when the run began. */
    private val notMine: Set<String> = emptySet(),
    /** Whether the editor holds words for this file that aren't saved yet. */
    private val unsaved: (path: String) -> Boolean = { false },
) {
    private val asFound = LinkedHashMap<String, String?>()
    private val now = HashMap<String, String?>()
    private val uncommitted = LinkedHashSet<String>()
    private val _commits = ArrayList<String>()
    private var _lastTestPassed: Boolean? = null

    val commits: List<String> get() = _commits
    /** Null until the tests have run; false again as soon as something changes after a pass. */
    val lastTestPassed: Boolean? get() = _lastTestPassed

    /** Everything this run changed, against how it found each file. */
    fun changes(): ChangeSet = ChangeSet(asFound.map { (p, old) -> FileChange(p, old.orEmpty(), now[p].orEmpty()) })

    /**
     * Leaves only [kept] of what the run changed, and puts the rest back as the run found it. Commits stay,
     * because history is only added to; what is put back shows as a change waiting to be committed.
     */
    fun keep(kept: ChangeSet): List<ProjectEditApplier.Result> {
        val want = kept.effective.associate { it.path to it.newText }
        val back = asFound.keys.map { p -> FileChange(p, now[p].orEmpty(), if (p in want) want.getValue(p) else asFound[p].orEmpty()) }
        return applier.apply(ChangeSet(back)).also { done ->
            for (r in done) if (r is ProjectEditApplier.Result.Applied) now[r.path] = (if (r.path in want) want.getValue(r.path) else asFound[r.path])?.ifEmpty { null }
        }
    }

    fun undo(): List<ProjectEditApplier.Result> = keep(ChangeSet(emptyList()))

    fun registry(): ToolRegistry = BuiltinTools.readingRegistry(view)
        .register(write()).register(replace()).register(delete()).register(test()).register(command()).register(commit())
        .also { ProjectGitTools.registerSharing(it, git, projectPath, identity) }

    private fun write() = ToolSpec(
        WRITE, SideEffect.WRITE_LOCAL, "write the COMPLETE new content of one file (new or existing)",
        listOf(ParamSpec("path")), takesBody = true, kind = ActKind.EDIT,
    ) { a ->
        at(a.text("path")) { p ->
            val body = a.body.orEmpty()
            if (body.isBlank()) return@at ToolResult.error("$WRITE: content is empty; use $DELETE to remove a file")
            when (val f = view.fetch(p)) {
                is Fetch.Refused -> ToolResult.error(f.reason)
                is Fetch.Missing -> put(p, null, BuiltinTools.normalizeEnding("", body))
                is Fetch.Text -> put(p, f.text, BuiltinTools.normalizeEnding(f.text, body))
            }
        }
    }

    private fun replace() = ToolSpec(
        REPLACE, SideEffect.WRITE_LOCAL,
        "swap one exact piece of a file: the body is the old text, a line with only $SPLIT, then the new text; the old text must be there exactly once",
        listOf(ParamSpec("path")), takesBody = true, kind = ActKind.EDIT,
    ) { a ->
        at(a.text("path")) { p ->
            val lines = a.body.orEmpty().split('\n')
            val cut = lines.indexOfFirst { it.trim() == SPLIT }
            if (cut <= 0) return@at ToolResult.error("$REPLACE: write the old text, a line with only $SPLIT, then the new text")
            val old = lines.subList(0, cut).joinToString("\n"); val new = lines.subList(cut + 1, lines.size).joinToString("\n")
            when (val f = view.fetch(p)) {
                is Fetch.Refused -> ToolResult.error(f.reason)
                is Fetch.Missing -> ToolResult.error("no such file: $p")
                is Fetch.Text -> {
                    val at = f.text.indexOf(old)
                    when {
                        at < 0 -> ToolResult.error("$REPLACE: that text isn't in $p; read the file again and copy it exactly")
                        f.text.indexOf(old, at + 1) >= 0 -> ToolResult.error("$REPLACE: that text is in $p more than once; include more lines around it")
                        else -> put(p, f.text, f.text.replaceRange(at, at + old.length, new))
                    }
                }
            }
        }
    }

    private fun delete() = ToolSpec(DELETE, SideEffect.WRITE_LOCAL, "delete one file", listOf(ParamSpec("path")), kind = ActKind.EDIT) { a ->
        at(a.text("path")) { p ->
            when (val f = view.fetch(p)) {
                is Fetch.Missing -> ToolResult.error("no such file: $p")
                is Fetch.Refused -> ToolResult.error("${f.reason}; it can't be put back later, so it isn't deleted")
                is Fetch.Text -> put(p, f.text, null)
            }
        }
    }

    private fun put(path: String, old: String?, new: String?): ToolResult {
        if (new == old) return ToolResult.error("$path already has exactly this content; nothing changed")
        if (path !in asFound && asFound.size >= view.budgets.maxProposedFiles) return ToolResult.error("too many changed files (cap ${view.budgets.maxProposedFiles})")
        if (unsaved(path)) return ToolResult.error("$path is open in the editor with words that aren't saved; the user has to save or drop them first")
        if (old == "" || new == "") return ToolResult.error("$path would be an empty file on one side, which can't be shown as a change")
        return when (val r = applier.apply(ChangeSet(listOf(FileChange(path, old.orEmpty(), new.orEmpty())))).single()) {
            is ProjectEditApplier.Result.Applied -> {
                if (path !in asFound) asFound[path] = old
                now[path] = new; uncommitted += path; _lastTestPassed = null
                view.wrote(path, new)
                val s = dev.fonebrew.domain.diff.LineDiff.stat(old.orEmpty(), new.orEmpty())
                ToolResult.ok("${if (old == null) "created" else if (new == null) "deleted" else "changed"} $path (+${s.added} -${s.removed})", wrote = Wrote(path, old, new))
            }
            is ProjectEditApplier.Result.Stale -> { view.readAgain(); ToolResult.error("$path changed since you read it; nothing was written. Read it again.") }
            is ProjectEditApplier.Result.Failed -> ToolResult.error("$path: ${r.reason}")
        }
    }

    private fun test() = ToolSpec(
        TEST, SideEffect.WRITE_LOCAL,
        orders.testCommand?.let { "run the project's tests, which is always: ${it.take(200)}" } ?: "run the project's tests (the user hasn't said how; use $COMMAND)",
        kind = ActKind.TEST,
    ) { _ ->
        val cmd = orders.testCommand ?: return@ToolSpec ToolResult.error("no test command is set for this run; use $COMMAND, or finish and say how the tests are run")
        val o = run(cmd, orders.testTarget, orders.waitSeconds)
        if (o.kind == CommandOutcome.Kind.SUCCEEDED || o.kind == CommandOutcome.Kind.FAILED) _lastTestPassed = o.ok
        when (o.kind) {
            CommandOutcome.Kind.SUCCEEDED -> ToolResult.ok("the tests passed", o.text)
            CommandOutcome.Kind.FAILED -> ToolResult(false, "the tests failed", o.text)
            else -> ToolResult.error("the tests did not run: ${o.text}")
        }
    }

    private fun command() = ToolSpec(
        COMMAND, SideEffect.WRITE_LOCAL, "run another shell command in the project; the command is the body, optional wait in seconds",
        listOf(ParamSpec("wait", dev.fonebrew.domain.agent.ParamType.INT, required = false)), takesBody = true, kind = ActKind.COMMAND,
    ) { a ->
        val cmd = a.body.orEmpty().trim()
        if (cmd.isEmpty()) return@ToolSpec ToolResult.error("$COMMAND: empty command")
        if (cmd.length > 4096) return@ToolSpec ToolResult.error("$COMMAND: command too long")
        val o = run(cmd, orders.testTarget, (a.int("wait") ?: 120).coerceIn(1, 600))
        ToolResult(o.ok, (if (o.ok) "ran" else o.kind.name.lowercase().replace('_', ' ')) + ": ${cmd.take(60)}", o.text)
    }

    /** A command can change any file, so what was read before is read again. */
    private suspend fun run(cmd: String, target: String, wait: Int): CommandOutcome =
        commands.run(LaunchSource.AGENT, cmd, target, projectId, wait).also { view.readAgain() }

    private fun commit() = ToolSpec(
        COMMIT, SideEffect.WRITE_LOCAL, "commit the files you changed in this run, with the message in the body", takesBody = true, kind = ActKind.COMMIT,
    ) { a ->
        val msg = a.body.orEmpty().trim()
        val who = identity()
        val mixed = uncommitted.filter { it in notMine }
        when {
            msg.isEmpty() -> ToolResult.error("$COMMIT: empty message")
            uncommitted.isEmpty() -> ToolResult.error("$COMMIT: you haven't changed anything since the last commit")
            who == null -> ToolResult.error("$COMMIT: no name and email are set for commits; the user has to set them first")
            mixed.isNotEmpty() -> ToolResult.error("$COMMIT: ${mixed.joinToString()} already had the user's own uncommitted changes; leave the commit to them")
            _lastTestPassed == false -> ToolResult.error("$COMMIT: the last test run failed; fix that first")
            orders.testCommand != null && _lastTestPassed == null -> ToolResult.error("$COMMIT: the files changed since the tests last passed; run $TEST first")
            else -> try {
                git.stage(projectPath, uncommitted.toList())
                val id = git.commit(projectPath, msg, who)
                val n = uncommitted.size
                _commits += id; uncommitted.clear()
                ToolResult.ok("committed ${id.take(10)} with $n file${if (n == 1) "" else "s"}", committed = id)
            } catch (e: CancellationException) { throw e
            } catch (e: GitClientException) { ToolResult.error(e.failure.explanation)
            } catch (e: GitException) { ToolResult.error(e.message ?: "git error") }
        }
    }

    private inline fun at(raw: String, f: (String) -> ToolResult): ToolResult = when (val r = AgentPaths.confine(raw, false)) {
        is AgentPaths.Result.Rejected -> ToolResult.error(r.reason)
        is AgentPaths.Result.Ok -> f(r.path)
    }

    companion object {
        const val WRITE = "write_file"
        const val REPLACE = "replace_in_file"
        const val DELETE = "delete_file"
        const val TEST = "run_tests"
        const val COMMAND = "run_command"
        const val COMMIT = "commit"
        const val SPLIT = "======="

        /** A branch name for a run: what was asked, cut to something a person can read in a list. */
        fun branchName(objective: String, taken: Collection<String>): String {
            val words = objective.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }
            val base = "agent/" + words.take(6).joinToString("-").take(40).trim('-').ifEmpty { "work" }
            if (base !in taken) return base
            return (2..999).map { "$base-$it" }.first { it !in taken }
        }

        /** Whether the last commits on [status] leave the project clean enough for a run to work on its own branch. */
        fun dirtyFiles(status: ProjectStatus): Set<String> = status.files.filter { it.staged != null || it.unstaged != null }.map { it.path }.toSet()
    }
}
