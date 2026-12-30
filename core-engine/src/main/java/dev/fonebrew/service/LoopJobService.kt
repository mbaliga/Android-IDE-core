// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.service

import android.app.job.JobParameters
import android.app.job.JobService
import dev.fonebrew.FonebrewApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where Android wakes [dev.fonebrew.data.loop.LoopsByThemselves] when a loop is due. */
class LoopJobService : JobService() {
    private var watching: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val container = (application as? FonebrewApp)?.containerOrNull ?: return false
        val work = container.workScope.launch { container.loopsByThemselves.look() }
        // Android gives a job a few minutes. A run that waits for the person doesn't need them: it stays as
        // long as the app does, and a notification says that it waits.
        watching = container.workScope.launch {
            val asks = launch {
                container.backgroundJobs.jobs.first { all -> all.any { it.kind == "loop" && it.waiting } }
                jobFinished(params, false)
                // This wake is over, and [look] with it only once the person has answered. The other loops keep their times.
                container.loopsByThemselves.cutShort()
            }
            work.join()
            if (asks.isActive) { asks.cancel(); jobFinished(params, false) }
        }
        return true
    }

    /**
     * Android wants the phone back. The run goes on if it may show that it is working, and ends with the app if not.
     * The next turn is set here, because nothing after this is sure to happen.
     */
    override fun onStopJob(params: JobParameters): Boolean {
        watching?.cancel()
        (application as? FonebrewApp)?.containerOrNull?.loopsByThemselves?.cutShort()
        return false
    }
}
