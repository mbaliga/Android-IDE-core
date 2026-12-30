package dev.fonebrew.data

import dev.fonebrew.data.project.Suggestion
import dev.fonebrew.data.project.SuggestionFile
import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.agent.ContextPick
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.StepLogPresenter
import dev.fonebrew.domain.diff.ChangeSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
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
 * The agent's run and what came of it, kept for as long as the app lives and not for as long as its tab
 * is open: leaving Develop used to end the run and throw the proposal away. The tab only shows this.
 *
 * Nothing is written from here. A proposal waits until the owner has dealt with it, and [kept] has it on
 * disk that long, because Android may close the app at any moment.
 */
class AgentWork(
    private val scope: CoroutineScope,
    private val run: suspend (Ask, CancelToken, AgentObserver) -> Result<AgentRepoRunner.Proposal>,
    private val jobs: BackgroundJobs,
    private val review: AgentReviewHolder,
    /** Asks Android to leave the app running while the agent works, and lets go afterwards. */
    private val keepAlive: (Boolean) -> Unit = {},
    /** Where the proposal waits. Null keeps it in memory only. */
    private val kept: SuggestionFile? = null,
    /** What [BackgroundJobs] calls it, and how its line there begins. */
    private val kind: String = "agent",
    private val title: String = "Agent",
    /** Something was still waiting from before the app was closed. */
    private val restored: (Ask) -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** [from] is where the files are read, and so the only place the changes may go: a Git host or a project. */
    data class Ask(val objective: String, val picks: List<ContextPick>, val modelId: String, val onDevice: Boolean, val budgets: AgentBudgets, val from: String? = null)

    data class State(
        val ask: Ask? = null,
        val busy: Boolean = false,
        val status: String? = null,
        val steps: List<AgentStep> = emptyList(),
        val totals: RunTotals = RunTotals(),
        val proposal: AgentRepoRunner.Proposal? = null,
        val approved: ChangeSet? = null,
        /** What became of each file the person said yes to. */
        val said: List<String> = emptyList(),
        /** The changes have gone where they were sent, so they no longer wait for anybody. */
        val sent: Boolean = false,
    ) {
        /** There are changes here that nobody has dealt with yet. */
        val waiting: Boolean get() = !busy && !sent && proposal?.changeSet?.isEmpty == false
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var cancel: CancelToken? = null
    private var job: Job? = null

    init {
        if (kept != null) scope.launch {
            val s = withContext(io) { kept.read() } ?: return@launch
            if (_state.value.ask != null) return@launch
            val ask = Ask(s.objective, emptyList(), s.modelId, s.onDevice, AgentBudgets(), s.from)
            restored(ask)
            val made = s.made
            if (made == null) {
                _state.value = State(ask = ask, status = "Fonebrew was closed before it finished, so there is nothing to look at. Nothing was changed.")
                withContext(io) { kept.clear() }
                return@launch
            }
            val p = AgentRepoRunner.Proposal(made.changes, made.filesRead, made.words, made.log, made.recordId)
            _state.value = State(ask = ask, proposal = p, status = "${counted(p)} from before Fonebrew was closed ${if (p.changeSet.effective.size == 1) "waits" else "wait"} here for you.")
            review.offer(p, s.onDevice, made.at)
        }
    }

    private fun counted(p: AgentRepoRunner.Proposal): String = p.changeSet.effective.size.let { if (it == 1) "1 change" else "$it changes" }

    /** Never fails the work: a proposal that can't be put on disk still waits in memory. */
    private fun keep(ask: Ask, p: AgentRepoRunner.Proposal?) {
        runCatching {
            kept?.write(
                Suggestion(
                    ask.from, ask.objective, ask.modelId, ask.onDevice,
                    p?.let { Suggestion.Made(it.changeSet, it.filesRead, it.rawModelOutput, it.log, it.recordId, clock()) },
                ),
            )
        }
    }

    /** Starts [ask], unless one is already working: the first keeps its place. */
    fun start(ask: Ask): Boolean {
        if (_state.value.busy) return false
        val token = CancelToken()
        cancel = token
        _state.value = State(ask = ask, busy = true, status = "Starting")
        review.started(ask.onDevice)
        val jobId = jobs.start("$title: ${ask.objective.take(40)}${if (ask.objective.length > 40) "…" else ""}", kind)
        keepAlive(true)
        job = scope.launch {
            try {
                if (kept != null) withContext(io) { keep(ask, null) }
                run(ask, token, object : AgentObserver {
                    override fun onStepStart(number: Int) { _state.update { it.copy(status = "Step $number") } }
                    override fun onStep(step: AgentStep, totals: RunTotals) { _state.update { it.copy(steps = it.steps + step, totals = totals) } }
                }).fold(
                    { p ->
                        if (kept != null) withContext(io) { if (p.changeSet.isEmpty) kept.clear() else keep(ask, p) }
                        // Offered before the job ends, so whoever hears of the end can say what is waiting.
                        review.offer(p, ask.onDevice)
                        val how = p.log?.outcome?.let(StepLogPresenter::stop) ?: "Done"
                        _state.update { it.copy(proposal = p, status = "$how. ${counted(p)} proposed") }
                        jobs.finish(jobId)
                    },
                    { e -> failed(jobId, "It stopped: ${e.message}") },
                )
            } catch (e: CancellationException) {
                failed(jobId, "Stopped")
                throw e
            } catch (e: Throwable) {
                failed(jobId, "It stopped: ${e.message}")
            } finally {
                _state.update { it.copy(busy = false) }
                cancel = null
                keepAlive(false)
            }
        }
        return true
    }

    private fun failed(jobId: String, why: String) {
        review.finished()
        kept?.clear()
        _state.update { it.copy(status = why) }
        jobs.finish(jobId, failed = true)
    }

    /** Lets the step in hand finish, then stops: a half-read file is never proposed from. */
    fun stop() {
        cancel?.cancel()
        _state.update { it.copy(status = "Stopping after this step") }
    }

    fun approve(changes: ChangeSet) = _state.update { it.copy(approved = changes) }

    /** The person went back before anything was sent: all of it waits again. */
    fun unapprove() = _state.update { it.copy(approved = null) }

    /** What was approved is where it was sent. It can still be looked at, but it waits for nobody. */
    fun sent() {
        _state.update { it.copy(sent = true) }
        review.clear()
        kept?.clear()
    }

    /** Some of what was approved is where it was sent. Only [left] goes on waiting, with the yes it has. */
    fun sentPart(left: ChangeSet) {
        val s = _state.value
        val p = s.proposal?.copy(changeSet = left) ?: return
        _state.value = s.copy(proposal = p, approved = left, status = "What wasn't sent still waits here.")
        s.ask?.let { keep(it, p); review.offer(p, it.onDevice, clock()) }
    }

    /** What was approved has been written, apart from [left], which goes on waiting. [said] tells how each file fared. */
    fun wrote(left: ChangeSet, said: List<String>) {
        val s = _state.value
        val p = s.proposal?.copy(changeSet = left)?.takeIf { !left.isEmpty }
        _state.value = s.copy(proposal = p, said = said, status = if (p == null) null else "What wasn't written still waits here.")
        if (p == null || s.ask == null) { review.clear(); kept?.clear() } else { keep(s.ask, p); review.offer(p, s.ask.onDevice, clock()) }
    }

    fun say(status: String) = _state.update { it.copy(status = status) }

    /** What it was working on is gone, so the run ends at once and nothing of it stays. */
    fun forget() {
        job?.cancel()
        kept?.clear()
    }

    /** Puts away a finished run and what it proposed, on the person's word. */
    fun clear() {
        if (_state.value.busy) return
        _state.value = State()
        review.clear()
        kept?.clear()
    }
}
