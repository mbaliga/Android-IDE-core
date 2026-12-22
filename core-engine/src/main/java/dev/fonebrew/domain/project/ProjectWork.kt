package dev.fonebrew.domain.project

import dev.fonebrew.domain.agent.AgentPaths
import dev.fonebrew.domain.agent.AgentWorkspace
import dev.fonebrew.domain.agent.BuiltinTools
import dev.fonebrew.domain.agent.Fetch
import dev.fonebrew.domain.agent.Opening
import dev.fonebrew.domain.agent.ParamSpec
import dev.fonebrew.domain.agent.RawCall
import dev.fonebrew.domain.agent.RepoEntry
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.agent.SideEffect
import dev.fonebrew.domain.agent.ToolRegistry
import dev.fonebrew.domain.agent.ToolResult
import dev.fonebrew.domain.agent.ToolSpec
import dev.fonebrew.domain.agent.Wrote
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.drift.ActKind
import dev.fonebrew.domain.drift.TestStrength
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

    /**
     * What the run starts from, so that a small model needn't find its way around first: the names of the
     * files, what is in the ones that fit (those the person named, then the shortest), and how the tests
     * stand. The session runs these as it runs any other call, with the same permissions.
     */
    suspend fun opening(objective: String): Opening {
        val room = (view.budgets.maxPromptChars / 3).coerceAtMost(OPENING_CHARS)
        val files = ArrayList<RepoEntry>()
        val dirs = ArrayDeque(listOf(""))
        while (dirs.isNotEmpty() && files.size < OPENING_FILES) {
            val here = (view.listDir(dirs.removeFirst()) as? RepoOutcome.Ok)?.value ?: continue
            here.sortedBy { it.name.lowercase() }.forEach { if (!it.isDir) files += it else if (!it.name.startsWith(".")) dirs += it.path }
        }
        val shown = files.take(OPENING_FILES)
        val names = shown.joinToString("\n") { it.path } + if (files.size > shown.size || dirs.isNotEmpty()) "\n(there are more; use list_dir)" else ""
        val lower = objective.lowercase()
        asked = lower
        val calls = ArrayList<RawCall>()
        var left = room - names.length
        for (f in shown.sortedWith(compareByDescending<RepoEntry> { it.name.lowercase() in lower }.thenBy { it.size ?: Long.MAX_VALUE })) {
            if ((f.size ?: 0) > left) continue
            val text = (view.fetch(f.path) as? Fetch.Text)?.text ?: continue
            if (text.isBlank() || text.length > left) continue
            left -= text.length + 160
            calls += RawCall(calls.size, "read_file", mapOf("path" to f.path), null)
        }
        if (orders.testCommand != null) calls += RawCall(calls.size, TEST, emptyMap(), null)
        return Opening(names, calls)
    }

    private val saidOnce = HashSet<String>()

    /** What this run had made of the files each time the tests failed, only to see the same thing coming back. */
    private val failedWith = HashSet<Int>()
    private var lastFailure = ""
    private var asked = ""

    /** Said once, because the model may have a reason; after that it may end the run. */
    private fun halfDone(): String? = when {
        uncommitted.isNotEmpty() && _lastTestPassed == false -> "The tests still fail, so this isn't done. Fix the cause and run the tests again, or finish again to stop here."
        uncommitted.isNotEmpty() && orders.testCommand != null && _lastTestPassed == null -> "You changed files and haven't run the tests since. Run them first, or finish again to stop here."
        uncommitted.isNotEmpty() && orders.commitsAllowed && uncommitted.none { it in notMine } -> "Your changes aren't committed yet. Commit them first, or finish again to leave them."
        asFound.isEmpty() && _lastTestPassed == false -> "Nothing has been changed and the tests fail. Fix the cause first, or finish again to stop here."
        else -> null
    }?.takeIf(saidOnce::add)

    fun registry(): ToolRegistry = BuiltinTools.readingRegistry(view, ::halfDone)
        .register(write()).register(replace()).register(delete()).register(test()).register(command()).register(commit())
        .also { ProjectGitTools.registerSharing(it, git, projectPath, identity) }

    private fun write() = ToolSpec(
        WRITE, SideEffect.WRITE_LOCAL, "write one file, new or existing, with every line it should have",
        listOf(ParamSpec("path")), takesBody = true, kind = ActKind.EDIT, sample = "path: hello.sh\n---\nname=\$1\necho \"hello \$name\"",
    ) { a ->
        at(a.text("path")) { p ->
            val f = view.fetch(p)
            val body = unfenced(p, a.body.orEmpty(), (f as? Fetch.Text)?.text)
            if (body.isBlank()) return@at ToolResult.error("$WRITE: content is empty; use $DELETE to remove a file")
            when (f) {
                is Fetch.Refused -> ToolResult.error(f.reason)
                is Fetch.Missing -> put(p, null, BuiltinTools.normalizeEnding("", body))
                is Fetch.Text -> put(p, f.text, BuiltinTools.normalizeEnding(f.text, body))
            }
        }
    }

    private fun replace() = ToolSpec(
        REPLACE, SideEffect.WRITE_LOCAL,
        "swap one exact piece of a file: the body is the old text, a line with only $SPLIT, then the new text; the old text must be there exactly once",
        listOf(ParamSpec("path")), takesBody = true, kind = ActKind.EDIT, bodySplit = SPLIT,
        sample = "path: hello.sh\n---\necho \"hello \$name\"\n$SPLIT\necho \"good morning \$name\"",
    ) { a ->
        at(a.text("path")) { p ->
            val lines = a.body.orEmpty().split('\n')
            val f = view.fetch(p)
            val cut = halves(lines, (f as? Fetch.Text)?.text)
            if (cut <= 0) return@at wrongWay("$REPLACE: write the old text, a line with only $SPLIT, then the new text", (f as? Fetch.Text)?.text)
            var old = lines.subList(0, cut).joinToString("\n"); val new = lines.subList(cut + 1, lines.size).joinToString("\n")
            // Some write the old text, ---, and the old text once more before the split. The first is then what is meant.
            val twice = lines.subList(0, cut).indexOfFirst { it.trim() == "---" }
            if (twice > 0 && f is Fetch.Text && old !in f.text) lines.subList(0, twice).joinToString("\n").trimEnd().let { if (it.isNotBlank() && it in f.text) old = it }
            when (f) {
                is Fetch.Refused -> ToolResult.error(f.reason)
                is Fetch.Missing -> ToolResult.error("no such file: $p")
                is Fetch.Text -> {
                    val at = f.text.indexOf(old)
                    when {
                        at < 0 -> when (val near = LooseReplace.apply(f.text, old, new)) {
                            null -> notThere(p, f.text)
                            else -> put(p, f.text, near)
                        }
                        f.text.indexOf(old, at + 1) >= 0 -> wrongWay("$REPLACE: that text is in $p more than once; include more lines around it", f.text)
                        else -> put(p, f.text, f.text.replaceRange(at, at + old.length, new))
                    }
                }
            }
        }
    }

    private fun notThere(path: String, text: String): ToolResult {
        val why = "$REPLACE: that text isn't in $path; copy it exactly as it stands in the file"
        return if (text.length <= SMALL_FILE) wrongWay(why, text, "$why. The file is:\n$text") else ToolResult.error(why, "$why. Read the file again first.")
    }

    /** A small model that misses once tends to miss the same way again. A short file is easier for it to write out whole. */
    private fun wrongWay(why: String, text: String?, data: String = why): ToolResult =
        if (text == null || text.length > SMALL_FILE) ToolResult.error(why, data)
        else ToolResult.error(why, data, next = "Use $WRITE for this file instead, with every line it should have.", instead = WRITE)

    /** Where the old text ends. Some models write the --- they have just used once more, and then it is only taken as meant when what stands above it is really in the file. */
    private fun halves(lines: List<String>, text: String?): Int {
        val split = lines.indexOfFirst { it.trim() == SPLIT }
        if (split >= 0 || text == null) return split
        return lines.indices.firstOrNull { i ->
            i > 0 && lines[i].trim() == "---" && lines.subList(0, i).joinToString("\n").let { it.isNotBlank() && (it in text || LooseReplace.apply(text, it, "x") != null) }
        } ?: -1
    }

    /**
     * Some models put a file in a Markdown fence, or close it with the --- that opened it. In a file that isn't
     * Markdown or YAML neither is ever meant, unless the file ended that way before.
     */
    private fun unfenced(path: String, body: String, before: String?): String {
        val name = path.lowercase()
        var lines = body.trim('\n').split('\n')
        if (!name.endsWith(".md") && lines.size >= 3 && lines.first().startsWith("```") && lines.last().trim() == "```") lines = lines.subList(1, lines.size - 1)
        if (lines.size >= 2 && lines.last().trim() == "---" && TRIPLE_DASH_FILES.none(name::endsWith) && before?.trimEnd()?.endsWith("---") != true) lines = lines.dropLast(1)
        return if (lines.size == body.trim('\n').split('\n').size) body else lines.joinToString("\n")
    }

    private fun delete() = ToolSpec(DELETE, SideEffect.WRITE_LOCAL, "delete one file", listOf(ParamSpec("path")), kind = ActKind.EDIT, sample = "path: notes.txt") { a ->
        at(a.text("path")) { p ->
            when (val f = view.fetch(p)) {
                is Fetch.Missing -> ToolResult.error("no such file: $p")
                is Fetch.Refused -> ToolResult.error("${f.reason}; it can't be put back later, so it isn't deleted")
                is Fetch.Text -> put(p, f.text, null)
            }
        }
    }

    private fun put(path: String, old: String?, new: String?): ToolResult {
        if (new == old) return stillThere("$path already has exactly this content; nothing changed")
        if (path !in asFound && asFound.size >= view.budgets.maxProposedFiles) return ToolResult.error("too many changed files (cap ${view.budgets.maxProposedFiles})")
        if (old != null && _lastTestPassed == false && TestStrength.isTest(path) && path.substringAfterLast('/').lowercase() !in asked && TestStrength.lost(old, new.orEmpty()) > 0 && saidOnce.add("expects $path"))
            return ToolResult.error("$path says what the code should do, and this would change what it expects; nothing was written", next = "Fix the code, not the test. If the test itself is wrong, make the same change again and the user will be asked.")
        if (unsaved(path)) return ToolResult.error("$path is open in the editor with words that aren't saved; the user has to save or drop them first")
        if (old == "" || new == "") return ToolResult.error("$path would be an empty file on one side, which can't be shown as a change")
        return when (val r = applier.apply(ChangeSet(listOf(FileChange(path, old.orEmpty(), new.orEmpty())))).single()) {
            is ProjectEditApplier.Result.Applied -> {
                if (path !in asFound) asFound[path] = old
                now[path] = new; uncommitted += path; _lastTestPassed = null
                view.wrote(path, new)
                val s = dev.fonebrew.domain.diff.LineDiff.stat(old.orEmpty(), new.orEmpty())
                val did = "${if (old == null) "created" else if (new == null) "deleted" else "changed"} $path (+${s.added} -${s.removed})"
                ToolResult.ok(
                    did, if (new == null) did else "$did. It now reads:\n${around(old.orEmpty(), new)}", wrote = Wrote(path, old, new),
                    next = when {
                        now.hashCode() in failedWith -> "You had $path exactly like this before, and the tests failed with it. Change something else as well before you run them."
                        orders.testCommand != null -> "Run the tests now."
                        else -> null
                    },
                    again = now.hashCode() in failedWith,
                )
            }
            is ProjectEditApplier.Result.Stale -> { view.readAgain(); ToolResult.error("$path changed since you read it; nothing was written. Read it again.") }
            is ProjectEditApplier.Result.Failed -> ToolResult.error("$path: ${r.reason}")
        }
    }

    /** Said to a model that is going round in a circle, with what the tests said last so that it has something new to go by. */
    private fun stillThere(why: String): ToolResult = ToolResult.error(
        why, if (_lastTestPassed == false && lastFailure.isNotBlank()) "$why. The tests still fail, and they say:\n${lastFailure.takeLast(LAST_WORDS)}" else why,
        next = if (_lastTestPassed == false) "That idea doesn't fix it. Look for a different cause and write something different." else null, again = true,
    )

    /** The part of [new] that differs from [old], with a few lines on either side. */
    private fun around(old: String, new: String): String {
        val a = old.split('\n'); val b = new.split('\n')
        if (b.size <= WHOLE_FILE_LINES) return new
        val top = a.zip(b).takeWhile { (x, y) -> x == y }.size
        val tail = a.asReversed().zip(b.asReversed()).takeWhile { (x, y) -> x == y }.size
        val from = (top - 3).coerceAtLeast(0); val to = (b.size - tail + 3).coerceIn(from + 1, b.size)
        val cut = b.subList(from, minOf(to, from + WHOLE_FILE_LINES))
        return "(from line ${from + 1})\n" + cut.joinToString("\n")
    }

    private fun test() = ToolSpec(
        TEST, SideEffect.WRITE_LOCAL,
        orders.testCommand?.let { "run the project's tests, which is always: ${it.take(200)}" } ?: "run the project's tests (the user hasn't said how; use $COMMAND)",
        kind = ActKind.TEST, askAgain = { runners() != runnersAllowed },
    ) { _ ->
        val cmd = orders.testCommand ?: return@ToolSpec ToolResult.error("no test command is set for this run; use $COMMAND, or finish and say how the tests are run")
        runnersAllowed = runners()
        val o = run(cmd, orders.testTarget, orders.waitSeconds)
        if (o.kind == CommandOutcome.Kind.SUCCEEDED || o.kind == CommandOutcome.Kind.FAILED) _lastTestPassed = o.ok
        if (o.kind == CommandOutcome.Kind.FAILED) { lastFailure = o.text; if (now.isNotEmpty()) failedWith += now.hashCode() }
        when (o.kind) {
            CommandOutcome.Kind.SUCCEEDED -> ToolResult.ok(
                "the tests passed", o.text.ifBlank { "the tests passed" },
                next = if (uncommitted.isNotEmpty()) "The tests pass. Commit now." else if (_commits.isNotEmpty()) "The tests pass and your work is committed. Finish now." else null,
            )
            CommandOutcome.Kind.FAILED -> ToolResult(false, "the tests failed", o.text.ifBlank { "the tests failed and said nothing" }, next = "The tests fail. Work out the cause from what they say and from the code, then change the code.")
            else -> ToolResult.error("the tests did not run: ${o.text}")
        }
    }

    /** The files that decide what "run the tests" does, and that this run has changed: a yes to the tests was given before it did. */
    private fun runners(): Map<String, String?> = now.filterKeys { p ->
        val name = p.substringAfterLast('/')
        name in RUNNER_FILES || orders.testCommand.orEmpty().split(Regex("[^A-Za-z0-9_./-]+")).any { it.removePrefix("./") == p }
    }.filter { (p, text) -> text != asFound[p] }

    private var runnersAllowed: Map<String, String?> = emptyMap()

    private fun command() = ToolSpec(
        COMMAND, SideEffect.WRITE_LOCAL, "run another shell command in the project; the command is the body, optional wait in seconds",
        listOf(ParamSpec("wait", dev.fonebrew.domain.agent.ParamType.INT, required = false)), takesBody = true, kind = ActKind.COMMAND, sample = "---\nls -l",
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
        COMMIT, SideEffect.WRITE_LOCAL, "commit the files you changed in this run, with the message in the body", takesBody = true, kind = ActKind.COMMIT, sample = "---\nSay what the change does",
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
                val others = git.status(projectPath).files.filter { it.staged != null && it.path !in uncommitted }.map { it.path }
                if (others.isNotEmpty()) return@ToolSpec ToolResult.error("$COMMIT: the user has put other files up for a commit (${others.take(3).joinToString()}); leave the commit to them")
                git.stage(projectPath, uncommitted.toList())
                val id = git.commit(projectPath, msg, who)
                val n = uncommitted.size
                _commits += id; uncommitted.clear()
                ToolResult.ok("committed ${id.take(10)} with $n file${if (n == 1) "" else "s"}", committed = id, next = "That is committed. If nothing is left to do, finish now.")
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
        /** What a test runner reads before it runs anything. */
        private val RUNNER_FILES = setOf(
            "conftest.py", "pytest.ini", "tox.ini", "setup.cfg", "setup.py", "pyproject.toml", "package.json", "Makefile", "makefile", "build.rs",
            "Cargo.toml", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts", "gradlew", "pom.xml",
        )
        private const val OPENING_FILES = 60
        private const val OPENING_CHARS = 16_000
        private const val SMALL_FILE = 4_000
        private const val WHOLE_FILE_LINES = 40
        private const val LAST_WORDS = 1_200
        private val TRIPLE_DASH_FILES = listOf(".md", ".yml", ".yaml", ".markdown", ".rst", ".txt")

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
