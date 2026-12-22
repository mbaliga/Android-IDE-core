package dev.fonebrew.ui.loops

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.fonebrew.domain.loop.GraphRunResult
import dev.fonebrew.domain.loop.GraphStep
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.RunView
import kotlinx.coroutines.Job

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
    var job: Job? = null

    fun stop() { job?.cancel() }

    /** Makes room for another loop's own run. A run still going is never thrown away. */
    fun clear() {
        if (running) return
        owner = null; name = ""; result = null; ranNodeIds = emptySet(); error = null
        steps = emptyList(); view = RunView.IDLE; budget = null; note = null
    }
}
