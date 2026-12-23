// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.data.Chooser
import dev.fonebrew.data.ProjectAgentWork
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentModelDefault
import dev.fonebrew.domain.audit.AuditChecklist
import dev.fonebrew.domain.audit.AuditStatus
import dev.fonebrew.domain.builds.CiTrigger
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.gitcore.flattenTree
import dev.fonebrew.domain.gitcore.headCommitId
import dev.fonebrew.domain.project.DocumentSession
import dev.fonebrew.domain.project.PracticeProject
import dev.fonebrew.domain.project.ProjectFinder
import dev.fonebrew.domain.project.ProjectStarters
import dev.fonebrew.domain.project.ProjectWork
import dev.fonebrew.domain.project.ResolveChoice
import dev.fonebrew.domain.project.SaveOutcome
import dev.fonebrew.domain.project.WorkOrders
import dev.fonebrew.ui.develop.project.FileSpot
import dev.fonebrew.ui.develop.project.ProjectController
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

class UiFile(val path: String, val name: String, val folder: Boolean, val size: String)
class UiChange(val path: String, val word: String, val staged: Boolean)
class UiPainted(val start: Int, val end: Int, val kind: String)
class UiOpenFile(val path: String, val text: String, val readOnly: Boolean, val note: String?, val recovered: Boolean, val refused: String?)
class UiClash(val path: String, val regions: Int)
class UiFileDiff(val path: String, val word: String, val added: Int, val removed: Int, val lines: List<UiDiffLine>, val kept: Boolean)
class DevelopState(
    val projects: List<UiRow>, val openId: String?, val name: String, val branch: String, val sync: String?, val busy: String?, val message: String?, val folder: String, val files: List<UiFile>,
    val changes: List<UiChange>, val branches: List<UiRow>, val clashes: List<UiClash>, val merging: Boolean, val file: String?, val hasRemote: Boolean, val undoDelete: String?, val named: Boolean,
)
class AgentState(
    val mine: Boolean, val busy: Boolean, val goal: String, val status: String?, val steps: List<UiRunStep>, val question: UiRunQuestion?, val done: Boolean, val words: String?, val facts: List<String>, val diffs: List<UiFileDiff>,
    val models: List<UiModel>, val canChoose: Boolean, val works: Boolean, val withoutAsking: Boolean, val ownBranch: Boolean, val judge: Boolean, val limit: String, val noLimit: Boolean, val elsewhere: String?,
)
class UiCheck(val id: String, val title: String, val detail: String, val status: String, val marked: String?)
class ChecksState(val project: String?, val checks: List<UiCheck>, val line: String)
class UiCiRun(val id: String, val title: String, val detail: String, val state: String, val address: String)
class CiState(val hostId: String?, val workflows: List<UiRow>, val runs: List<UiCiRun>, val note: String?, val busy: Boolean)

/** Projects on this phone, over https Git: files, changes, the agent, and what the Git host builds and tests. */
class DevelopRoom internal constructor(private val f: Fonebrew) {
    private val c = f.container; private val desk: ProjectController = c.projectDesk; private val work = c.projectAgentWork
    private class Repo(val status: dev.fonebrew.domain.project.ProjectStatus?, val branches: dev.fonebrew.domain.project.BranchList?, val clashes: dev.fonebrew.domain.project.ConflictSnapshot?)
    private class Say(val busy: String?, val message: String?, val progress: String?, val deleted: String?)
    private val repo = combine(desk.status, desk.branches, desk.conflicts) { a, b, d -> Repo(a, b, d) }
    private val says = combine(desk.busy, desk.message, desk.progress, desk.justDeleted) { a, b, d, e -> Say(a, b, d, e?.first) }
    private val where = combine(desk.selected, desk.place, desk.filesChanged) { a, b, _ -> a to b }

    val state: Feed<DevelopState> = combine(desk.projects, where, repo, says) { all, (open, place), r, s ->
        val st = r.status; val folder = place?.folder.orEmpty()
        DevelopState(
            all.map { UiRow(it.id, it.name, it.remoteUrl?.removePrefix("https://")?.removeSuffix(".git") ?: "On this device only") }, open?.id, open?.name.orEmpty(), st?.branch ?: "",
            st?.let { x -> listOfNotNull(if (x.ahead > 0) "${x.ahead} to push" else null, if (x.behind > 0) "${x.behind} to pull" else null).joinToString(", ").ifEmpty { null } },
            s.busy?.let { b -> s.progress?.let { "$b, $it" } ?: b }, s.message, folder, if (open == null) emptyList() else list(folder),
            st?.files.orEmpty().filter { it.staged != null || it.unstaged != null }.map { x -> UiChange(x.path, word((x.unstaged ?: x.staged)!!.name), x.staged != null) },
            r.branches?.let { b -> b.local.map { UiRow(it, it, "On this device", on = it == b.current) } + b.remote.filter { it.substringAfter('/') !in b.local }.map { UiRow(it, it, "On the host") } }.orEmpty(),
            r.clashes?.files.orEmpty().map { UiClash(it.file.path, it.regions.size) }, st?.operation != null, place?.file, open?.remoteUrl != null, s.deleted, desk.identity != null,
        )
    }.feed(f.scope, DevelopState(emptyList(), null, "", "", null, null, null, "", emptyList(), emptyList(), emptyList(), emptyList(), false, null, false, null, false))
    private fun word(change: String) = when (change) { "ADDED", "UNTRACKED" -> "New"; "MODIFIED" -> "Changed"; "DELETED" -> "Deleted"; "RENAMED" -> "Renamed"; "CONFLICTED" -> "Clashes"; else -> change.lowercase().replaceFirstChar { it.uppercase() } }
    private fun list(folder: String): List<UiFile> = runCatching { desk.workspace?.list(folder).orEmpty().sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).map { UiFile(it.path, it.name, it.isDirectory, if (it.isDirectory) "" else if (it.size < 1024) "${it.size} B" else if (it.size < 1_048_576) "${it.size / 1024} KB" else "${it.size / 1_048_576} MB") } }.getOrDefault(emptyList())

    // Projects
    val starters: List<UiRow> = ProjectStarters.ALL.map { UiRow(it.id, it.title, it.line) }
    private val fixtures by lazy { ProjectStarters(Assets(f.context)) }
    fun open(id: String) { c.projectRegistry.find(id)?.let { desk.open(it) } }
    fun close() = desk.close()
    fun clone(address: String) { if (address.trim().startsWith("https://")) desk.clone(address, null) else f.say("Fonebrew on iPhone uses https addresses for Git.") }
    fun start(name: String, starter: String) = desk.createNew(name, { fixtures.files(starter, it) })
    fun practise() = desk.createNew(PracticeProject.NAME, { PracticeProject.files.mapValues { (_, t) -> t.encodeToByteArray() } })
    fun delete(id: String) { c.projectRegistry.find(id)?.let(desk::delete) }
    fun clearMessage() = desk.clearMessage()
    fun cancel() = desk.cancel()

    // Files
    fun goTo(folder: String) = desk.showFolder(folder)
    fun up() = desk.showFolder(state.now.folder.substringBeforeLast('/', ""))
    fun addFile(name: String) = desk.newFile(state.now.folder, name)
    fun addFolder(name: String) = desk.newFolder(state.now.folder, name)
    fun rename(path: String, name: String) = desk.rename(path, name)
    fun trash(path: String) = desk.trash(path, tooBig = { f.say(it) }, done = { })
    fun undoTrash() { desk.justDeleted.value?.let { desk.putBack(it.second) } }
    private var finder: Pair<String, ProjectFinder>? = null; private var finding: Job? = null
    fun find(words: String, then: (List<UiRow>) -> Unit) {
        finding?.cancel(); val p = desk.selected.value ?: return; if (words.isBlank()) return then(emptyList())
        finding = f.go {
            delay(200)
            val fi = finder?.takeIf { it.first == p.id }?.second ?: ProjectFinder(c.projectRegistry.directoryOf(p)).also { finder = p.id to it }
            withContext(Dispatchers.Default) { fi.refresh() }
            val names = withContext(Dispatchers.Default) { fi.byName(words, System.currentTimeMillis()) }.map { UiRow("${it.path}:0", it.path.substringAfterLast('/'), it.path) }
            then(names)
            fi.byWords(words).collect { r -> then(names + r.files.take(60).flatMap { x -> x.matches.take(4).map { m -> UiRow("${x.path}:${m.line}", m.lineText.trim().take(140), "${x.path}, line ${m.line}") } }) }
        }
    }
    fun openFile(path: String, line: Int = 0) = desk.openFile(FileSpot(path, line, 0, 0))
    private fun session(): DocumentSession? = (desk.currentFile()?.opened as? DocumentSession.Companion.Opened.Ok)?.session
    fun file(): UiOpenFile? {
        val o = desk.currentFile() ?: return null
        return when (val x = o.opened) {
            is DocumentSession.Companion.Opened.Ok -> UiOpenFile(o.spot.path, x.session.text, x.session.readOnly, if (x.session.encodingIsGuess) "Read as ${x.session.encodingLabel}, which is a guess" else null, o.recovered != null, null)
            else -> UiOpenFile(o.spot.path, "", true, null, false, "This file isn't text that can be shown here.")
        }
    }
    fun type(text: String) { session()?.setText(text, System.currentTimeMillis()) }
    fun undo(): String? = session()?.let { it.undo(); it.text }
    fun redo(): String? = session()?.let { it.redo(); it.text }
    fun takeRecovered() { desk.currentFile()?.let { o -> o.recovered?.let { d -> session()?.adoptDraft(d) }; o.recovered = null } }
    fun dropRecovered() { desk.currentFile()?.recovered = null }
    /** Saves the open file. Answers null when it is saved, and otherwise what to do about it. */
    fun saveFile(over: Boolean): String? = when (val r = session()?.let { if (over) it.saveOverExternal() else it.save() }) {
        null -> "No file is open."; is SaveOutcome.Saved -> { desk.refresh(); null }
        is SaveOutcome.Conflict -> "It changed on disk since you opened it."; SaveOutcome.ReadOnly -> "This file can't be changed here."
        is SaveOutcome.Unrepresentable -> "It holds a character its encoding can't write: ${r.detail}"; is SaveOutcome.Failed -> r.message
    }
    val unsaved: Boolean get() = desk.currentFile()?.unsaved == true
    fun keepWords() { desk.currentFile()?.keep(System.currentTimeMillis()) }
    fun closeFile() = desk.closeFile()
    fun paint(path: String, text: String): List<UiPainted> {
        val lang = dev.fonebrew.domain.editor.lex.Languages.forFileName(path.substringAfterLast('/'))
        return dev.fonebrew.domain.editor.lex.Colouring.of(text, lang)?.runs.orEmpty().map { UiPainted(it.start, it.end, it.category.name) }
    }

    // Changes and branches
    fun stage(path: String, on: Boolean) = if (on) desk.stage(listOf(path)) else desk.unstage(listOf(path))
    fun stageAll() = desk.stage(state.now.changes.filter { !it.staged }.map { it.path })
    fun discard(path: String) = desk.discard(listOf(path))
    fun commit(message: String) = desk.commit(message)
    fun push() = desk.push()
    fun pushTo(address: String) = desk.sendTo(address)
    fun pull() = desk.pull()
    fun fetch() = desk.fetch()
    fun switchTo(branch: String) = desk.checkout(if (branch in desk.branches.value?.local.orEmpty()) branch else branch.substringAfter('/'))
    fun addBranch(name: String) = desk.createBranch(name)
    fun settle(path: String, mine: Boolean) = desk.resolveFile(path, if (mine) ResolveChoice.OURS else ResolveChoice.THEIRS)
    fun finishMerge() = desk.continueMerge(null)
    fun leaveMerge() = desk.abortMerge(false)
    /** What a changed file looked like before, against now. */
    fun diff(path: String, then: (UiFileDiff) -> Unit) {
        val p = desk.selected.value ?: return
        f.go {
            val now = runCatching { desk.workspace?.read(path)?.bytes?.decodeToString() }.getOrNull().orEmpty()
            val was = withContext(Dispatchers.Default) { runCatching { textAtHead(desk.path(p), path) }.getOrNull() }.orEmpty()
            then(diffOf(FileChange(path, was, now), true))
        }
    }
    private fun diffOf(x: FileChange, kept: Boolean) = UiFileDiff(x.path, when (x.op.name) { "CREATE" -> "New"; "DELETE" -> "Deleted"; else -> "Changed" }, x.stat.added, x.stat.removed, Blocks.diff(x.unifiedDiff().trimEnd('\n')), kept)

    // The agent
    private val left = MutableStateFlow<Set<String>>(emptySet())
    val agent: Feed<AgentState> = combine(work.state, c.agentChoices.state, desk.selected, left, c.localModelStore.models) { s, ch, open, out, _ ->
        val mine = s.ask?.project?.id == open?.id && s.ask != null; val o = s.outcome.takeIf { mine }
        AgentState(
            mine, s.busy, s.ask?.objective.orEmpty(), listOfNotNull(s.status, s.branch?.let { "on $it" }, s.chosen).joinToString(" ").ifEmpty { null },
            s.steps.map { x -> UiRunStep("${x.number}", x.calls.joinToString(", ") { "${toolWord(it.tool)} ${it.argsSummary}".trim() }.ifEmpty { "Thinking" }, x.calls.lastOrNull()?.status?.label ?: "", "", x.note ?: x.calls.joinToString("\n") { it.summary }, 0) },
            s.question?.let(::question), o != null, o?.let { it.summary?.takeIf { w -> w.isNotBlank() } ?: it.words },
            o?.let { listOf(if (it.changes.effective.isEmpty()) "No files are different from before." else "${count(it.changes.effective.size, "file")} changed", if (it.testsPassed == true) "The tests passed on what is there now" else "The tests haven't run here. Push the branch and let your Git host run them.", if (it.commits.isEmpty()) "Nothing is committed" else "Committed ${it.commits.joinToString { x -> x.take(10) }}" + (s.branch?.let { b -> " on $b" } ?: "")) }.orEmpty(),
            o?.changes?.effective.orEmpty().map { diffOf(it, it.path !in out) }, f.models.runnable(), c.chooser.ready(), ch.works, ch.withoutAsking, ch.ownBranch, ch.askJudge, MoneyText.of(ch.spendLimitMinor), ch.noSpendLimit,
            s.ask?.project?.name?.takeIf { s.busy && !mine },
        )
    }.feed(f.scope, AgentState(false, false, "", null, emptyList(), null, false, null, emptyList(), emptyList(), emptyList(), false, true, false, true, false, "", false, null))
    private fun toolWord(t: String) = when (t) { "list_dir" -> "Looked in"; "read_file" -> "Read"; "search" -> "Searched for"; ProjectWork.WRITE -> "Wrote"; ProjectWork.REPLACE -> "Changed"; ProjectWork.DELETE -> "Deleted"; ProjectWork.COMMIT -> "Committed"; else -> t.replace('_', ' ') }
    private fun question(q: ProjectAgentWork.Question): UiRunQuestion = when (q) {
        is ProjectAgentWork.Question.GoOn -> UiRunQuestion(q.sign.kind.label, q.sign.detail, "Let it go on", "Stop here", null)
        is ProjectAgentWork.Question.Allow -> UiRunQuestion(when (q.request.tool) {
            ProjectWork.WRITE, ProjectWork.REPLACE -> "May it change this file?"; ProjectWork.DELETE -> "May it delete this file?"; ProjectWork.COMMIT -> "May it commit?"
            "git_push" -> "May it push to your Git host?"; "git_pull" -> "May it pull from your Git host?"; else -> "May it use ${q.request.tool.replace('_', ' ')}?"
        }, q.request.argsSummary.substringBefore(", body"), "Allow", "Refuse", q.request.detail)
    }
    val defaultModel: String? get() = AgentModelDefault.defaultModelId(c.modelRegistry.allSpecs().filter { c.engineProvider.isRunnable(it) })
    val practiceGoal: String get() = PracticeProject.OBJECTIVE
    val isPractice: Boolean get() = desk.selected.value?.name == PracticeProject.NAME
    fun setAgent(withoutAsking: Boolean, ownBranch: Boolean, judge: Boolean, limit: String, noLimit: Boolean) = c.agentChoices.set(c.agentChoices.state.value.copy(works = true, withoutAsking = withoutAsking, ownBranch = ownBranch, askJudge = judge, spendLimitMinor = MoneyText.toMinor(limit), noSpendLimit = noLimit))
    /** Puts the agent to work on the open project. Answers what is missing, or null once it has begun. */
    fun work(goal: String, modelId: String, steps: Int): String? {
        val p: ProjectRecord = desk.selected.value ?: return "Open a project first."
        if (goal.isBlank()) return "Say what it should do."
        if (desk.identity == null) return "Set your name and email in Settings, Git first. Each commit carries them."
        val chooses = modelId == Chooser.MODEL_ID; val spec = c.modelRegistry.byId(modelId); if (spec == null && !chooses) return "Pick a model."
        val cloud = if (chooses) c.chooser.seats().filter { it.cloud }.mapNotNull { c.modelRegistry.byId(it.modelId) } else listOfNotNull(spec?.takeIf { !it.isOnDevice })
        val ch = c.agentChoices.state.value
        if (!ch.settled(cloud.isNotEmpty(), cloud.all(c::isPriced))) return "Set the most it may spend in the cloud, or say there is no limit."
        left.value = emptySet()
        val ok = work.start(ProjectAgentWork.Ask(p, goal.trim(), modelId, cloud.isEmpty(), WorkOrders(ch.withoutAsking, null, "phone", false, ch.withoutAsking), ch.ownBranch, AgentBudgets(maxSteps = steps.coerceIn(4, AgentBudgets.HARD_MAX_STEPS), maxContextBytes = 2_000_000, maxSpendMinor = if (cloud.isEmpty()) null else ch.spendLimitMinor), askJudge = ch.askJudge))
        return if (ok) null else "The agent takes one project at a time."
    }
    fun answerAgent(yes: Boolean) = work.answer(yes)
    fun stopAgent() = work.stop()
    fun keepFile(path: String, on: Boolean) { left.value = if (on) left.value - path else left.value + path }
    /** Keeps the files that are on, and puts the others back as they were. */
    fun keepChanges() { val o = work.state.value.outcome ?: return; f.go { work.keep(ChangeSet(o.changes.effective.filter { it.path !in left.value })); desk.refresh() } }
    fun clearAgent() { work.clear(); desk.refresh() }

    // What the Git host builds and tests
    private val ci = MutableStateFlow(CiState(null, emptyList(), emptyList(), null, false))
    val builds: Feed<CiState> = Feed(f.scope, ci)
    fun look(hostId: String) {
        val h = c.gitHostStore.hosts.value.firstOrNull { it.id == hostId } ?: return; val token = c.gitHostStore.token(hostId) ?: return f.say("Add a token first.")
        ci.value = CiState(hostId, ci.value.workflows.takeIf { ci.value.hostId == hostId }.orEmpty(), ci.value.runs.takeIf { ci.value.hostId == hostId }.orEmpty(), null, true)
        f.go { ci.value = try { read(h, token, null) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { CiState(hostId, emptyList(), emptyList(), "${h.displayName} couldn't be reached.", false) } }
    }
    private suspend fun read(h: GitHost, token: String, note: String?): CiState {
        val w = CiTrigger.fixedWorkflows(h.kind) ?: c.gitTransport.execute(CiTrigger.listWorkflows(h, token)).let { if (it.code in 200..299) CiTrigger.parseWorkflows(it.body) else emptyList() }
        val r = c.gitTransport.execute(CiTrigger.listRuns(h, token)).let { if (it.code in 200..299) CiTrigger.parseRuns(it.body, h.kind) else emptyList() }
        return CiState(h.id, w.map { UiRow(it.id, it.name, null) }, r.take(20).map { x ->
            UiCiRun(x.id.toString(), x.name, listOf(x.headBranch, x.createdAt.take(16).replace('T', ' ')).filter { it.isNotBlank() }.joinToString("  ·  "), when { x.conclusion == "success" -> "Passed"; x.conclusion != null && x.conclusion != "" -> "Failed"; x.status == "in_progress" -> "Running"; else -> "Waiting" }, x.htmlUrl)
        }, note ?: if (w.isEmpty() && r.isEmpty()) "Nothing is set up to build or test there yet." else null, false)
    }
    /** Starts a workflow on the host. It runs on the host's machines, never on this device. */
    fun run(workflow: String) {
        val h = c.gitHostStore.hosts.value.firstOrNull { it.id == ci.value.hostId } ?: return; val token = c.gitHostStore.token(h.id) ?: return
        f.go {
            val w = CiTrigger.fixedWorkflows(h.kind) ?: CiTrigger.parseWorkflows(c.gitTransport.execute(CiTrigger.listWorkflows(h, token)).body)
            val it = w.firstOrNull { x -> x.id == workflow } ?: return@go
            val r = c.gitTransport.execute(CiTrigger.dispatch(h, it.id, h.branch, token)); delay(2_000)
            ci.value = read(h, token, if (r.code in 200..299) "Started on ${h.branch}." else if (h.kind == GitHostKind.GITHUB || h.kind == GitHostKind.GITEA) "It didn't start (${r.code}). The workflow needs an on: workflow_dispatch: line." else "It didn't start (${r.code}).")
        }
    }

    // Checks
    val checks: Feed<ChecksState> = combine(c.auditBook, desk.selected) { book, p ->
        val list = book.checksFor(p?.id); val n = AuditChecklist.summary(list); val done = n.passed + n.failed + n.skipped
        ChecksState(p?.name, list.map { x -> UiCheck(x.id, x.title, x.description, when (x.status) { AuditStatus.PENDING -> "Not looked at"; AuditStatus.RUNNING -> "Asked"; AuditStatus.PASSED -> "Passed"; AuditStatus.FAILED -> "Failed"; AuditStatus.SKIPPED -> "Skipped" }, book.markOf(p?.id, x.id)?.let { ago(it.atMs) }) }, if (done == 0) "${n.total} to go" else "$done of ${n.total}" + if (n.failed > 0) ", ${n.failed} failed" else "")
    }.feed(f.scope, ChecksState(null, emptyList(), ""))
    fun mark(id: String, status: String) { val p = desk.selected.value?.id; c.auditBook.value = c.auditBook.value.mark(p, id, AuditStatus.valueOf(status), System.currentTimeMillis()) }
    /** Puts a check to the model, in a new chat. */
    fun askCheck(id: String) { val p = desk.selected.value; val x = c.auditBook.value.checksFor(p?.id).firstOrNull { it.id == id } ?: return; mark(id, "RUNNING"); f.chat.startNewChat(); f.chat.send(if (p != null) AuditChecklist.promptFor(x, p.name) else AuditChecklist.promptFor(x)) }
}

/** The example projects a new one can begin with, out of the app's own folder. */
private class Assets(private val context: android.content.Context) : dev.fonebrew.domain.runtime.recipes.FixtureSource {
    override fun files(fixture: String): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        fun walk(dir: String, rel: String) {
            for (name in context.assets.list(dir).orEmpty()) {
                val child = "$dir/$name"; val r = if (rel.isEmpty()) name else "$rel/$name"
                if (context.assets.list(child).orEmpty().isNotEmpty()) walk(child, r) else out[r] = context.assets.open(child).use { it.readBytes() }
            }
        }
        walk("recipes/$fixture", ""); return out
    }
}

private fun textAtHead(project: String, path: String): String? =
    dev.fonebrew.domain.gitcore.Repository.open(dev.fonebrew.domain.gitcore.JvmFileSystem(), project, clock = { 0L }, tzMinutes = 0).use { r ->
        val head = r.headCommitId() ?: return null
        r.db.flattenTree(r.db.readCommit(head).tree)[path]?.let { r.db.readRaw(it.id)?.data?.decodeToString() }
    }
