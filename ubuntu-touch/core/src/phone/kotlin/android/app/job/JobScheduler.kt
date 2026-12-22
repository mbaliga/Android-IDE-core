// SPDX-License-Identifier: GPL-3.0-or-later
package android.app.job

import android.content.ComponentName
import java.util.Timer
import java.util.TimerTask

class JobInfo private constructor(val wait: Long) {
    class Builder(id: Int, component: ComponentName) {
        private var wait = 0L
        fun setMinimumLatency(ms: Long) = apply { wait = ms }
        fun setOverrideDeadline(ms: Long) = this
        fun build() = JobInfo(wait)
    }
}

/**
 * Android wakes a closed app for its loops; Ubuntu Touch pauses it and wakes nothing. So this is a clock
 * inside the app: it goes off while the app is open, and at once after a pause for what fell due in it.
 */
object JobScheduler {
    /** What a wake does. Set when the core starts. */
    var wake: () -> Unit = {}
    private val timer = Timer("loop-clock", true)
    private var next: TimerTask? = null

    @Synchronized fun schedule(job: JobInfo) {
        next?.cancel()
        // Looked at every half minute as well, because a timer doesn't count the time a paused app missed.
        val at = System.currentTimeMillis() + job.wait
        next = object : TimerTask() { override fun run() { if (System.currentTimeMillis() >= at) { cancel(); wake() } } }
            .also { timer.schedule(it, minOf(job.wait, 30_000L), 30_000L) }
    }
    @Synchronized fun cancel(id: Int) { next?.cancel(); next = null }
}
