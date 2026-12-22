package dev.fonebrew.data

import dev.fonebrew.domain.agent.AgentBudgets
import dev.fonebrew.domain.agent.AgentObserver
import dev.fonebrew.domain.agent.AgentStep
import dev.fonebrew.domain.agent.CancelToken
import dev.fonebrew.domain.agent.ContextPick
import dev.fonebrew.domain.agent.RunTotals
import dev.fonebrew.domain.agent.StepLogPresenter
import dev.fonebrew.domain.diff.ChangeSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The agent's run and what came of it, kept for as long as the app lives and not for as long as its tab
 * is open: leaving Develop used to end the run and throw the proposal away. The tab only shows this.
 *
 * Nothing is written from here. A proposal waits until the owner has reviewed it on the tab.
 */
class AgentWork(
    private val scope: CoroutineScope,
    private val run: suspend (Ask, CancelToken, AgentObserver) -> Result<AgentRepoRunner.Proposal>,
    private val jobs: BackgroundJobs,
    private val review: AgentReviewHolder,
    /** Asks Android to leave the app running while the agent works, and lets go afterwards. */
    private val keepAlive: (Boolean) -> Unit = {},
) {
    data class Ask(val objective: String, val picks: List<ContextPick>, val modelId: String, val onDevice: Boolean, val budgets: AgentBudgets)

    data class State(
        val ask: Ask? = null,
        val busy: Boolean = false,
        val status: String? = null,
        val steps: List<AgentStep> = emptyList(),
        val totals: RunTotals = RunTotals(),
        val proposal: AgentRepoRunner.Proposal? = null,
        val approved: ChangeSet? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var cancel: CancelToken? = null
    private var job: Job? = null

    /** Starts [ask], unless one is already working: the first keeps its place. */
    fun start(ask: Ask): Boolean {
        if (_state.value.busy) return false
        val token = CancelToken()
        cancel = token
        _state.value = State(ask = ask, busy = true, status = "Starting")
        review.started(ask.onDevice)
        val jobId = jobs.start("Agent: ${ask.objective.take(40)}${if (ask.objective.length > 40) "…" else ""}", "agent")
        keepAlive(true)
        job = scope.launch {
            try {
                run(ask, token, object : AgentObserver {
                    override fun onStepStart(number: Int) { _state.update { it.copy(status = "Step $number") } }
                    override fun onStep(step: AgentStep, totals: RunTotals) { _state.update { it.copy(steps = it.steps + step, totals = totals) } }
                }).fold(
                    { p ->
                        // Offered before the job ends, so whoever hears of the end can say what is waiting.
                        review.offer(p, ask.onDevice)
                        val how = p.log?.outcome?.let(StepLogPresenter::stop) ?: "Done"
                        val n = p.changeSet.effective.size
                        _state.update { it.copy(proposal = p, status = "$how. ${if (n == 1) "1 change" else "$n changes"} proposed") }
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
        _state.update { it.copy(status = why) }
        jobs.finish(jobId, failed = true)
    }

    /** Lets the step in hand finish, then stops: a half-read file is never proposed from. */
    fun stop() {
        cancel?.cancel()
        _state.update { it.copy(status = "Stopping after this step") }
    }

    fun approve(changes: ChangeSet) = _state.update { it.copy(approved = changes) }

    fun say(status: String) = _state.update { it.copy(status = status) }

    /** Puts away a finished run: published, or the repository it was made from is no longer the one chosen. */
    fun clear() {
        if (_state.value.busy) return
        _state.value = State()
        review.clear()
    }
}
