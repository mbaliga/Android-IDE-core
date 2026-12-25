// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.service

import android.app.job.JobParameters
import android.app.job.JobService
import dev.fonebrew.FonebrewApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where Android wakes the small jobs a person turned on: sending chats to their Git host, and tidying up while the phone charges. */
class QuietJobService : JobService() {
    private val work = HashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val container = (application as? FonebrewApp)?.containerOrNull ?: return false
        work[params.jobId] = container.workScope.launch {
            when (params.jobId) {
                JobIds.GIT -> container.gitCopiesByItself.save()
                JobIds.TIDY -> container.organiser.whileItCharges()
            }
            jobFinished(params, false)
        }
        return true
    }

    /** Android wants the phone back. Both carry on from where they were at the next look. */
    override fun onStopJob(params: JobParameters): Boolean {
        work.remove(params.jobId)?.cancel()
        return false
    }
}
