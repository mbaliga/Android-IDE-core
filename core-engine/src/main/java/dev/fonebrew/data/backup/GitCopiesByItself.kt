// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.backup

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import dev.fonebrew.domain.backup.CopiesKept
import dev.fonebrew.domain.backup.CopyEvery
import dev.fonebrew.domain.backup.CopySchedule
import dev.fonebrew.service.JobIds
import dev.fonebrew.service.QuietJobService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Sends chats and loops to one Git host once a day or once a week. Off until a person turns it on for that
 * host, and off again the moment the host is taken out. It only adds what isn't there yet, the same as the
 * button does, so a day it misses costs nothing.
 */
class GitCopiesByItself(
    context: Context,
    /** Sends to the host with this id. The failure says why, in words for the person. */
    private val send: suspend (hostId: String) -> Result<Unit>,
    /** Has Android look in every few hours, or stop doing so. */
    private val wake: (on: Boolean) -> Unit = { on -> wakeUp(context.applicationContext, on) },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.applicationContext.getSharedPreferences("git_copies_by_itself", Context.MODE_PRIVATE)
    // The same record the folder copies keep; here the "folder" is the host.
    private val _kept = MutableStateFlow(
        CopiesKept(
            CopyEvery.entries.firstOrNull { it.name == prefs.getString("every", null) }, prefs.getString("host", "").orEmpty(), prefs.getString("name", "").orEmpty(),
            prefs.getLong("lastAt", 0), prefs.getLong("failedAt", 0), prefs.getString("failure", null),
        ),
    )
    val kept: StateFlow<CopiesKept> = _kept
    private val turn = Mutex()

    /** [every] null turns it off. One host at a time: naming another moves it there. */
    fun set(hostId: String, name: String, every: CopyEvery?) {
        val before = _kept.value
        if (every == null) { if (before.folder == hostId) keep(CopiesKept()); schedule(); return }
        keep(if (before.folder == hostId) before.copy(every = every, folderName = name) else CopiesKept(every, hostId, name))
        schedule()
    }

    fun hostGone(hostId: String) = set(hostId, "", null)

    fun schedule() = wake(_kept.value.every != null)

    /** Sends if it is time, or [now] whatever the time. */
    suspend fun save(now: Boolean = false) = turn.withLock {
        val k = _kept.value
        if (k.every == null || !(now || CopySchedule.due(k, clock()))) return@withLock
        val r = try { send(k.folder) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
        // Turned off or moved while it was sending: what came of it is about somewhere else now.
        if (_kept.value.folder != k.folder) return@withLock
        keep(r.fold({ _kept.value.copy(lastAt = clock(), failedAt = 0, failure = null) }, { CopySchedule.failed(_kept.value, (it.message ?: "it couldn't be reached").trimEnd('.') + ".", clock()) }))
    }

    private fun keep(k: CopiesKept) {
        _kept.value = k
        prefs.edit().putString("every", k.every?.name).putString("host", k.folder).putString("name", k.folderName)
            .putLong("lastAt", k.lastAt).putLong("failedAt", k.failedAt).putString("failure", k.failure).apply()
    }

    private companion object {
        const val LOOK_EVERY_MS = 6L * 60 * 60 * 1000

        fun wakeUp(app: Context, on: Boolean) {
            val jobs = app.getSystemService(JobScheduler::class.java) ?: return
            if (!on) { jobs.cancel(JobIds.GIT); return }
            if (jobs.getPendingJob(JobIds.GIT) != null) return
            jobs.schedule(
                JobInfo.Builder(JobIds.GIT, ComponentName(app, QuietJobService::class.java))
                    .setPeriodic(LOOK_EVERY_MS).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).build(),
            )
        }
    }
}
