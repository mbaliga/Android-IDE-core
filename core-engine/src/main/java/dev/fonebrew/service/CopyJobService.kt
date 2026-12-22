package dev.fonebrew.service

import android.app.job.JobParameters
import android.app.job.JobService
import dev.fonebrew.FonebrewApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where Android wakes [dev.fonebrew.data.backup.CopiesByItself] to see whether a copy is due. */
class CopyJobService : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val container = (application as? FonebrewApp)?.containerOrNull ?: return false
        work = container.workScope.launch {
            container.copiesByItself.save()
            jobFinished(params, false)
        }
        return true
    }

    /** Android wants the phone back. The half-written copy is cleared away and the next look tries again. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }
}
