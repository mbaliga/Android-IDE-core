package dev.fonebrew.ui.loops

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.fonebrew.domain.loop.GraphRunResult
import dev.fonebrew.domain.loop.GraphStep
import dev.fonebrew.domain.loop.KeyLeaves
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.RunView
import dev.fonebrew.domain.drift.DriftSign
import dev.fonebrew.domain.loop.ToolUse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job

/** What a loop can stop to ask in the middle of a run. */
sealed interface LoopQuestion {
    /** It looks as if it has left its course: let it go on? */
    data class Course(val sign: DriftSign) : LoopQuestion
    /** This phone chose a cloud model for steps that name none, and the person wants to be asked first. */
    data class Cloud(val model: String, val steps: List<String>, val why: String) : LoopQuestion
    /** A step that reaches further than a model: may it? */
    data class Step(val use: ToolUse) : LoopQuestion
    /** What a step gave back looks like it holds a key, and a cloud model is next to read it: may it? */
    data class Key(val found: KeyLeaves) : LoopQuestion
}

/**
 * The loop that is running, or the last one that ran. It lives with the app and not with the Loops room,
 * so a run goes on when the room closes and is still there to look at on the way back. One at a time:
 * two runs would share one model and both would crawl.
 */
class LoopRunState {
    /** Whose run this is: the saved loop's id, or the draft's own token. */
    var owner by mutableStateOf<String?>(null)
    var name by mutableStateOf("")
    var running by mutableStateOf(false)
    var result by mutableStateOf<GraphRunResult?>(null)
    var ranNodeIds by mutableStateOf<Set<String>>(emptySet())
    var error by mutableStateOf<String?>(null)
    var steps by mutableStateOf<List<GraphStep>>(emptyList())
    var view by mutableStateOf(RunView.IDLE)
    var budget by mutableStateOf<LoopBudget?>(null)
    var note by mutableStateOf<String?>(null)
    /** What the run is waiting to hear before it goes on. */
    var question by mutableStateOf<LoopQuestion?>(null)
        private set
    private var answer: CompletableDeferred<Boolean>? = null
    var job: Job? = null

    /** Holds the run on [q] until the person answers. */
    internal suspend fun ask(q: LoopQuestion): Boolean {
        val d = CompletableDeferred<Boolean>()
        answer = d; question = q
        return try { d.await() } finally { answer = null; question = null }
    }

    fun answer(yes: Boolean) { answer?.complete(yes) }
    fun stop() { job?.cancel() }

    /** Makes room for another loop's own run. A run still going is never thrown away. */
    fun clear() {
        if (running) return
        owner = null; name = ""; result = null; ranNodeIds = emptySet(); error = null
        steps = emptyList(); view = RunView.IDLE; budget = null; note = null
    }
}
