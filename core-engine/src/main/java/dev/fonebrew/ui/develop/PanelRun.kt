// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.develop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.fonebrew.contracts.execution.ExecutionEvent
import dev.fonebrew.domain.execution.Launch
import dev.fonebrew.domain.execution.MissingTool
import dev.fonebrew.domain.execution.RunOutcome
import dev.fonebrew.domain.execution.RunOutcomes
import dev.fonebrew.domain.execution.RunTarget
import dev.fonebrew.domain.execution.WriteBackState
import dev.fonebrew.domain.net.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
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

    fun clear() { output = ""; outcome = null; error = null; writeBack = null; status = null; leftOut = null }

    /** Takes in what [l] says until it is over. */
    suspend fun follow(l: Launch.Started, t: RunTarget?, command: String, wb: StateFlow<WriteBackState>?, missing: (String) -> MissingTool? = { null }) {
        live = l; busy = true
        val files = wb?.let { scope.launch { it.collect { s -> writeBack = s } } }
        // The connection to another machine is this app's, and with the app gone nobody hears the rest.
        val far = t is RunTarget.Ssh
        if (far) hold(true)
        try {
            l.events().collect { event ->
                when (event) {
                    is ExecutionEvent.OutputChunk -> output = (output + event.text).takeLast(60_000)
                    is ExecutionEvent.StateChanged -> { status = event.newState.name.lowercase().replace('_', ' ') + (event.reason?.let { ". $it" } ?: "") }
                    is ExecutionEvent.ReceiptReady -> outcome = RunOutcomes.from(event.receipt, t ?: RunTarget.Local, command, missing)
                    is ExecutionEvent.HeartbeatReceived -> {}
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = "Fonebrew lost sight of the run, so it may still be going. " + Trouble.of(e, "Look at the machine it runs on.") } finally {
            files?.cancel()
            if (far) hold(false)
            busy = false; live = null
        }
    }
}
