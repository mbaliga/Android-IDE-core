package dev.fonebrew.data

import dev.fonebrew.data.project.LastRun
import dev.fonebrew.data.project.LastRunFile
import dev.fonebrew.data.project.ProjectRecord
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentMode
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.agent.ConsentGate
import dev.fonebrew.domain.agent.ConsentPolicy
import dev.fonebrew.domain.agent.ConsentRequest
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.StepLogPresenter
import dev.fonebrew.domain.agent.StopReason
import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.drift.CourseGate
import dev.fonebrew.domain.drift.CourseWatch
import dev.fonebrew.domain.drift.DriftSign
import dev.fonebrew.domain.drift.OnTaskJudge
import dev.fonebrew.domain.drift.RunWatcher
import dev.fonebrew.domain.execution.CommandOutcome
import dev.fonebrew.domain.execution.CommandPort
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.project.DraftJournal
import dev.fonebrew.domain.project.ProjectAgentRepo
import dev.fonebrew.domain.project.ProjectEditApplier
import dev.fonebrew.domain.project.ProjectGit
import dev.fonebrew.domain.project.ProjectWork
import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.RunChanges
import dev.fonebrew.domain.project.WorkOrders
import dev.fonebrew.inference.InferenceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The agent working on a project on this phone: it changes files, runs the tests, fixes what fails and
 * commits. It lives as long as the app does, so leaving the screen doesn't end it, and it waits for the
 * person whenever it needs a yes.
 */
class ProjectAgentWork(
    private val scope: CoroutineScope,
    private val runner: AgentRepoRunner,
    private val git: ProjectGit,
    private val pathOf: (ProjectRecord) -> String,
    private val workspaceOf: (ProjectRecord) -> ProjectWorkspace,
    private val journalOf: (ProjectRecord) -> DraftJournal,
    private val commands: () -> CommandPort,
    private val identity: () -> Identity?,
    /** Lets the agent start commands on `phone` or `termux`, because the person said so on the way in. */
    private val allowCommands: (target: String) -> Unit,
    private val judge: suspend (ModelSpec, InferenceEngine) -> OnTaskJudge?,
    private val jobs: BackgroundJobs,
    private val chooser: Chooser? = null,
    private val keepAlive: (Boolean) -> Unit = {},
    /** Where the last run is kept, and how to find its project again. Null keeps it in memory only. */
    private val lastRun: LastRunFile? = null,
    private val projectOf: (String) -> ProjectRecord? = { null },
) {
    data class Ask(
        val project: ProjectRecord,
        val objective: String,
        val modelId: String,
        val onDevice: Boolean,
        val orders: WorkOrders,
        val ownBranch: Boolean,
        val budgets: AgentBudgets,
        val askJudge: Boolean = false,
        /** Goes on from what the last run left, on the branch it was on. */
        val goesOn: Boolean = false,
    )

    /** What the person has to answer before the run goes on. */
    sealed interface Question {
        data class Allow(val request: ConsentRequest) : Question
        data class GoOn(val sign: DriftSign) : Question
    }

    data class Outcome(
        val changes: ChangeSet,
        val commits: List<String>,
        /** Null when the tests never ran, or something changed after they did. */
        val testsPassed: Boolean?,
        val stop: StopReason?,
        val words: String,
        val summary: String?,
        val recordId: String?,
        val undone: Boolean = false,
        /** The app was closed in the middle of it. */
        val cutOff: Boolean = false,
        /** Changed by a command, with nothing to show or put back. */
        val unseen: List<String> = emptyList(),
        val pulled: Boolean = false,
        /** The person has chosen what stays, so nothing is lost by putting the run away. */
        val settled: Boolean = false,
    ) {
        val waits: Boolean get() = !settled && !undone && !changes.isEmpty
    }

    data class State(
        val ask: Ask? = null,
        val busy: Boolean = false,
        val status: String? = null,
        val branch: String? = null,
        /** The person's own branch that [branch] was made from, or null when the work is on that one itself. */
        val home: String? = null,
        /** How the model was come to, when this phone chose it. */
        val chosen: String? = null,
        val steps: List<AgentStep> = emptyList(),
        val totals: RunTotals = RunTotals(),
        val question: Question? = null,
        val outcome: Outcome? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var cancel: CancelToken? = null
    private var job: Job? = null
    private var answer: CompletableDeferred<Boolean>? = null
    private var work: ProjectWork? = null
    private var changes = RunChanges(saved = ::save)

    init {
        if (lastRun != null) scope.launch {
            val r = withContext(Dispatchers.IO) { lastRun.read(::save) } ?: return@launch
            if (_state.value.ask != null) return@launch
            val project = projectOf(r.projectId) ?: return@launch lastRun.clear()
            changes = r.changes
            val ask = Ask(
                project, r.objective, r.modelId, r.onDevice, r.orders, ownBranch = false,
                AgentBudgets(maxSteps = r.maxSteps, maxContextBytes = MAX_CONTEXT_BYTES, maxSpendMinor = r.maxSpendMinor), r.askJudge,
            )
            val words = r.ended?.words ?: "Fonebrew was closed before it finished. What it had changed is still here."
            _state.value = State(
                ask = ask, status = words, branch = r.branch, home = r.home,
                outcome = Outcome(
                    changes.all(), changes.commits, changes.lastTestPassed, r.ended?.stop?.let { s -> StopReason.entries.firstOrNull { it.name == s } },
                    words, r.ended?.summary, r.ended?.recordId, cutOff = r.ended == null, unseen = changes.unseen.toList(), pulled = changes.pulled,
                ),
            )
        }
    }

    /** Writes the run down as it stands: Android may close the app without a word. */
    private fun save(c: RunChanges) {
        if (c !== changes) return
        val s = _state.value
        val ask = s.ask ?: return
        // It never got to work: there is nothing to look at and nothing to go on with.
        if (!s.busy && s.outcome == null) { runCatching { lastRun?.clear() }; return }
        runCatching {
            lastRun?.write(
                LastRun(
                    ask.project.id, ask.objective, ask.modelId, ask.onDevice, ask.orders, ask.budgets.maxSteps, ask.budgets.maxSpendMinor, ask.askJudge, s.branch, c,
                    s.outcome?.takeIf { !s.busy && !it.cutOff }?.let { LastRun.Ended(it.words, it.stop?.name, it.summary, it.recordId) }, s.home,
                ),
            )
        }
    }

    /** Starts [ask] unless a run is already going. */
    fun start(ask: Ask): Boolean {
        if (_state.value.busy) return false
        val token = CancelToken(); cancel = token; work = null
        val stood = _state.value.branch
        val home = _state.value.home
        if (!ask.goesOn) changes = RunChanges(saved = ::save)
        _state.value = State(ask = ask, busy = true, status = "Starting")
        val short = ask.objective.lineSequence().first().take(40)
        val jobId = jobs.start("Agent on ${ask.project.name}: $short", "agent-project")
        keepAlive(true)
        job = scope.launch {
            var failed = true
            try {
                failed = !go(ask, token, jobId, stood, home)
            } catch (e: CancellationException) {
                _state.update { it.copy(status = "Stopped") }
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(status = "It stopped. " + dev.fonebrew.domain.net.Trouble.of(e, "Try again.")) }
            } finally {
                _state.update { s -> s.copy(busy = false, question = null, outcome = s.outcome ?: leftOver(s.status.orEmpty())) }
                save(changes)
                cancel = null; answer = null
                keepAlive(false)
                jobs.finish(jobId, failed)
            }
        }
        return true
    }

    /** A run that broke off has nothing to say for itself, but what it changed is still there to look at. */
    private fun leftOver(words: String): Outcome? =
        if (changes.asFound.isEmpty() && changes.commits.isEmpty()) null
        else Outcome(changes.all(), changes.commits, changes.lastTestPassed, null, words, null, null, unseen = changes.unseen.toList(), pulled = changes.pulled)

    private suspend fun go(asked: Ask, token: CancelToken, jobId: String, stood: String?, home: String?): Boolean {
        var choice: dev.fonebrew.domain.record.RunEvent.Choice? = null
        val ask = if (asked.modelId != Chooser.MODEL_ID) asked else {
            _state.update { it.copy(status = "Choosing a model") }
            val v = checkNotNull(chooser).choose(dev.fonebrew.domain.choose.ToAnswer("Work on a coding project, changing files and running tests until it is done. The task: ${asked.objective}"))
            val spec = checkNotNull(chooser.spec(v)) { v.why }
            choice = v.toChoice("the model for the run")
            _state.update { it.copy(chosen = v.line) }
            if (!spec.isOnDevice && chooser.choices.value.askFirst) {
                val name = spec.displayName.removePrefix("☁").trim()
                val yes = wait(Question.Allow(ConsentRequest(CLOUD_MODEL, dev.fonebrew.domain.agent.SideEffect.NETWORK, "", null, dev.fonebrew.domain.agent.Asking(name, "${v.why.trimEnd('.')}. It runs in the cloud and gets your task and the files the agent reads."))), jobId)
                if (!yes) {
                    val here = checkNotNull(chooser.standIn()) { "There is no model on this phone to do it instead. Choose a model yourself." }
                    _state.update { it.copy(chosen = "You kept it on this phone, so ${here.displayName} does it.") }
                    return go(asked.copy(modelId = here.id, onDevice = true, budgets = asked.budgets.copy(maxSpendMinor = null)), token, jobId, stood, home)
                }
            }
            asked.copy(modelId = spec.id, onDevice = spec.isOnDevice, budgets = if (spec.isOnDevice) asked.budgets.copy(maxSpendMinor = null) else asked.budgets)
        }
        _state.update { it.copy(ask = ask) }
        val path = pathOf(ask.project)
        val before = git.status(path)
        check(before.operation == null) { "A merge is unfinished in this project. Finish or cancel it first." }
        check(before.files.none { it.staged != null }) { "You have changes ready to commit. Commit them or take them back first, so they don't end up in the agent's commit." }
        if (ask.goesOn) check(stood == null || before.branch == stood) { "That work is on $stood. Switch to it under Branches first." }
        val branch = if (ask.ownBranch && !ask.goesOn) ProjectWork.branchName(ask.objective, git.branches(path).local).also { git.createBranch(path, it) } else before.branch
        _state.update { it.copy(branch = branch, home = if (ask.goesOn) home else before.branch.takeIf { b -> b != branch }) }
        save(changes)
        if (ask.orders.testsAllowed && ask.orders.testCommand != null) allowCommands(ask.orders.testTarget)

        val files = workspaceOf(ask.project)
        // What the last run left uncommitted is its own to commit, unless the person has changed it since.
        val own = withContext(Dispatchers.IO) { changes.uncommitted.filterTo(HashSet()) { p -> textOf(files, p) == changes.now[p] } }
        val result = runner.runAgentOn(
            onIo(ProjectAgentRepo(files)), ask.objective, emptyList(), ask.modelId, ask.budgets, token,
            object : AgentObserver {
                override fun onStepStart(number: Int) { _state.update { it.copy(status = "Step $number") } }
                override fun onStep(step: AgentStep, totals: RunTotals) { _state.update { it.copy(steps = it.steps + step, totals = totals) } }
            },
            gate = ConsentGate { request ->
                // A yes to a command on this phone is also the yes the launcher looks for.
                wait(Question.Allow(request), jobId).also { yes -> if (yes && (request.tool == ProjectWork.COMMAND || request.tool == ProjectWork.TEST)) allowCommands(ask.orders.testTarget) }
            },
            subject = AgentRepoRunner.Subject(ask.project.name, branch),
            choice = choice,
            mode = AgentMode.WORK,
            policy = ConsentPolicy(allowedForRun = ask.orders.allowedTools),
            course = { spec, engine ->
                CourseWatch(
                    RunWatcher(objective = ask.objective), CourseGate { sign -> wait(Question.GoOn(sign), jobId) },
                    if (ask.askJudge) judge(spec, engine) else null,
                )
            },
            opening = { work?.opening(ask.objective) ?: dev.fonebrew.domain.agent.Opening.NONE },
        ) { view ->
            val drafts = journalOf(ask.project)
            ProjectWork(
                ask.project.id, path, view, ProjectEditApplier(files, drafts, saveOpenBuffers = true), git, commandsUntil(token), identity, ask.orders,
                notMine = ProjectWork.dirtyFiles(before) - own, unsaved = { drafts.get(it) != null }, done = changes,
                traces = dev.fonebrew.domain.project.CommandTraces(git, path, files), branch = branch,
            ).also { work = it }.registry()
        }
        val w = work
        return result.fold(
            { p ->
                val out = p.log?.outcome
                val words = out?.let { StepLogPresenter.stop(it) } ?: "Done"
                _state.update {
                    it.copy(status = words, outcome = Outcome(w?.changes() ?: ChangeSet(emptyList()), w?.commits.orEmpty(), w?.lastTestPassed, out?.stop, words, out?.summary, p.recordId, unseen = changes.unseen.toList(), pulled = changes.pulled))
                }
                out?.stop == StopReason.FINISHED
            },
            { e ->
                val words = "It stopped. " + dev.fonebrew.domain.net.Trouble.of(e, "Try again.")
                _state.update { it.copy(status = words, outcome = leftOver(words)) }
                false
            },
        )
    }

    /** Stop means now, also in the middle of a command that would go on for half an hour. */
    private fun commandsUntil(token: CancelToken) = CommandPort { source, command, target, project, waitSeconds ->
        var out: CommandOutcome? = null
        token.untilStopped { out = commands().run(source, command, target, project, waitSeconds) }
        out ?: CommandOutcome(CommandOutcome.Kind.CANCELLED, "stopped by the person")
    }

    private suspend fun wait(q: Question, jobId: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        answer = d
        _state.update { it.copy(question = q) }
        jobs.waiting(jobId, true)
        return try { lettingGo(keepAlive) { d.await() } } finally {
            answer = null
            jobs.waiting(jobId, false)
            _state.update { it.copy(question = null) }
        }
    }

    fun answer(yes: Boolean) { answer?.complete(yes) }

    /** Whether a run is going on this project, whose branch and files are then not to be moved under it. */
    fun worksOn(projectId: String): Boolean = _state.value.let { it.busy && it.ask?.project?.id == projectId }

    /** Lets the step in hand finish, then stops. What it changed so far stays, and can be put back. */
    fun stop() {
        cancel?.cancel()
        answer?.complete(false)
        _state.update { it.copy(status = "Stopping after this step") }
    }

    /** Leaves only [kept] of what the run changed. Commits stay in the history. */
    suspend fun keep(kept: ChangeSet): List<ProjectEditApplier.Result> {
        val project = _state.value.ask?.project ?: return emptyList()
        val done = withContext(Dispatchers.IO) { changes.keep(kept, ProjectEditApplier(workspaceOf(project), journalOf(project), saveOpenBuffers = true)) }
        val left = done.filter { it !is ProjectEditApplier.Result.Applied }
        _state.update { s ->
            s.copy(
                status = if (left.isEmpty()) (if (done.isEmpty()) "Everything it changed stays." else "Put back ${done.size} file${if (done.size == 1) "" else "s"}.") else left.firstNotNullOfOrNull { it as? ProjectEditApplier.Result.Failed }?.let { "${it.path} was left alone: ${it.reason}." } ?: "Some files changed since, so they were left alone.",
                outcome = s.outcome?.copy(changes = changes.all(), undone = changes.all().isEmpty, settled = left.isEmpty()),
            )
        }
        return done
    }

    /** Puts the last run away: it can't be put back after this. */
    fun clear() {
        if (_state.value.busy) return
        work = null; changes = RunChanges(saved = ::save); _state.value = State()
        lastRun?.clear()
    }

    /** [projectId] was deleted, and with it whatever this has of it. */
    fun forget(projectId: String) { if (_state.value.ask?.project?.id == projectId) clear() }

    /** The same work again from where it stopped. */
    fun goOn(): Boolean = _state.value.ask?.let { start(it.copy(goesOn = true)) } ?: false

    private fun textOf(files: ProjectWorkspace, path: String): String? = runCatching {
        (dev.fonebrew.domain.editor.buffer.TextBuffer.open(files.read(path).bytes) as? dev.fonebrew.domain.editor.buffer.OpenResult.Opened)?.buffer?.toString()
    }.getOrNull()

    /** Reading a tree and a file is disk work; the run itself is on the main thread, as the app's other runs are. */
    private fun onIo(repo: dev.fonebrew.domain.agent.AgentRepo) = object : dev.fonebrew.domain.agent.AgentRepo {
        override suspend fun list(path: String) = withContext(Dispatchers.IO) { repo.list(path) }
        override suspend fun read(path: String) = withContext(Dispatchers.IO) { repo.read(path) }
    }

    companion object {
        /** Not a tool: the question before a model in the cloud that this phone picked is used. */
        const val CLOUD_MODEL = "cloud_model"
        const val MAX_CONTEXT_BYTES = 2_000_000
    }
}
