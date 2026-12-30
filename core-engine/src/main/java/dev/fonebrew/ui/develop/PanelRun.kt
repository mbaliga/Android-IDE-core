// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.contracts.execution.ExecutionState
import dev.fonebrew.domain.execution.Launch
import dev.fonebrew.domain.execution.MissingTool
import dev.fonebrew.domain.execution.RunOutcome
import dev.fonebrew.domain.execution.RunOutcomes
import dev.fonebrew.domain.execution.RunTarget
import dev.fonebrew.domain.execution.WriteBackState
import dev.fonebrew.domain.net.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch

/**
 * The one run that the Run panel started, for as long as the app lives. The page only shows it: whoever leaves
 * and comes back finds what it said, whether it is still going, and Stop.
 */
class PanelRun(val scope: CoroutineScope, private val hold: (Boolean) -> Unit) {
    var busy by mutableStateOf(false)
    /** What runs or ran, and where. */
    var title by mutableStateOf<String?>(null)
    var output by mutableStateOf("")
    var status by mutableStateOf<String?>(null)
    var outcome by mutableStateOf<RunOutcome?>(null)
    var error by mutableStateOf<String?>(null)
    var writeBack by mutableStateOf<WriteBackState?>(null)
    var live by mutableStateOf<Launch.Started?>(null)
    var leftOut by mutableStateOf<String?>(null)
    /** Nobody hears from it any more, and it may never say how it ended. */
    var unsure by mutableStateOf(false)
        private set
    /** What somebody typed for a place to run and a project, by those two. Nothing that is only guessed goes over it. */
    val typed = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private var following: Job? = null
    private var files: Job? = null

    /** Lets go of a run that can't be heard any more. It may still be going where it is. */
    fun letGo() { following?.cancel() }

    fun clear() { files?.cancel(); files = null; output = ""; outcome = null; error = null; writeBack = null; status = null; leftOut = null }

    /** Takes in what [l] says until it is over. */
    suspend fun follow(l: Launch.Started, t: RunTarget?, command: String, wb: StateFlow<WriteBackState>?, missing: (String) -> MissingTool? = { null }) {
        live = l; busy = true; unsure = false; following = currentCoroutineContext()[Job]
        // They come back after the run has ended, so this goes on until it is known what became of them.
        files?.cancel()
        files = wb?.let { scope.launch { it.transformWhile { s -> emit(s); s == WriteBackState.Pending }.collect { s -> writeBack = s } } }
        // The connection to another machine is this app's, and with the app gone nobody hears the rest.
        // One on this phone ends with it.
        val far = t is RunTarget.Ssh || t is RunTarget.Local
        if (far) hold(true)
        try {
            l.events().collect { event ->
                when (event) {
                    is ExecutionEvent.OutputChunk -> output = (output + event.text).takeLast(60_000)
                    is ExecutionEvent.StateChanged -> { unsure = event.newState == ExecutionState.TARGET_STATE_UNKNOWN; status = event.newState.name.lowercase().replace('_', ' ') + (event.reason?.let { ". $it" } ?: "") }
                    is ExecutionEvent.ReceiptReady -> outcome = RunOutcomes.from(event.receipt, t ?: RunTarget.Local, command, missing)
                    is ExecutionEvent.HeartbeatReceived -> {}
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = "Fonebrew lost sight of the run, so it may still be going. " + Trouble.of(e, "Look at the machine it runs on.") } finally {
            if (far) hold(false)
            busy = false; live = null; unsure = false; following = null
        }
    }
}
