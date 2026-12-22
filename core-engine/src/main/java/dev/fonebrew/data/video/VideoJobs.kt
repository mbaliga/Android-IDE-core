// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.video

import dev.fonebrew.data.BackgroundJobs
import dev.fonebrew.domain.video.VideoApi
import dev.fonebrew.domain.video.VideoAsk
import dev.fonebrew.domain.video.VideoJob
import dev.fonebrew.domain.video.VideoMaker
import dev.fonebrew.domain.video.VideoNet
import dev.fonebrew.domain.video.VideoProviderKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The videos being made and the ones that are here. A chat's message only names a job ([KEY_JOB]) and
 * never changes; the video itself is `<job>.mp4` in [dir], so what the chat shows follows from what is
 * there. A list of the open jobs is kept beside them, so closing the app loses nothing the provider has.
 */
class VideoJobs(
    val dir: File,
    private val scope: CoroutineScope,
    private val keyOf: (providerId: String) -> String?,
    private val netFor: (into: File) -> VideoNet,
    private val background: BackgroundJobs? = null,
    /** Keeps the app alive while there is something to wait for. */
    private val holdOpen: (Boolean) -> Unit = {},
    private val maker: (VideoNet) -> VideoMaker = { VideoMaker(it) },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val book = File(dir, "jobs.json")
    private val _jobs = MutableStateFlow(load())
    val jobs: StateFlow<Map<String, VideoJob>> = _jobs.asStateFlow()
    private val running = ConcurrentHashMap<String, Job>()

    /** The finished video, or null while there is none. */
    fun file(id: String): File? = File(dir, "${safe(id)}.mp4").takeIf { it.isFile }

    /** Starts one and returns its id, which the chat's message keeps. */
    fun start(provider: VideoProviderConfig, ask: VideoAsk): String {
        val job = VideoJob(UUID.randomUUID().toString(), provider.id, provider.kind, ask.prompt, ask.seconds, startedAt = clock())
        put(job)
        run(job, ask)
        return job.id
    }

    /** Carries on with what was being made when the app last closed. Asks nobody for anything new. */
    fun carryOn() = _jobs.value.values.filter { it.open }.forEach { run(it, null) }

    /** Asks the provider again about one that got lost on the way. Costs nothing: it is already made or not. */
    fun lookAgain(id: String) {
        val job = _jobs.value[id]?.takeIf { !it.open && it.remoteId != null } ?: return
        run(job.copy(state = VideoJob.State.MAKING, problem = null).also(::put), null)
    }

    /** Stops waiting, and asks the provider to stop where it can. What was started may still be charged. */
    fun stop(id: String) {
        val job = _jobs.value[id]?.takeIf { it.open } ?: return
        running.remove(id)?.cancel()
        put(job.copy(state = VideoJob.State.FAILED, problem = "You stopped it. ${job.kind.label} may still charge for it."))
        val key = keyOf(job.providerId) ?: return
        val ask = job.remoteId?.let { VideoApi.stop(job.kind, key, it) } ?: return
        scope.launch { runCatching { netFor(dir).call(ask) } }
    }

    private fun run(job: VideoJob, ask: VideoAsk?) {
        if (running[job.id]?.isActive == true) return
        val key = keyOf(job.providerId)
        if (key == null) { put(job.copy(state = VideoJob.State.FAILED, problem = "The key for ${job.kind.label} isn't here any more. Add it in Settings, Models.")); return }
        val shown = background?.start("Video from ${job.kind.label}", "video")
        val work = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var failed = true
            var stopped = false
            try {
                failed = maker(netFor(File(dir, "${safe(job.id)}.mp4"))).make(job, key, ask) { put(it) }.state != VideoJob.State.DONE
            } catch (e: CancellationException) {
                stopped = true
                throw e
            } catch (e: Exception) {
                put((_jobs.value[job.id] ?: job).copy(state = VideoJob.State.FAILED, problem = "The video wasn't made."))
            } finally {
                shown?.let { if (stopped) background?.drop(it) else background?.finish(it, failed) }
                coroutineContext[Job]?.let { running.remove(job.id, it) }
                if (running.isEmpty()) holdOpen(false)
            }
        }
        running[job.id] = work
        holdOpen(true)
        work.start()
    }

    private fun put(job: VideoJob) {
        val before = _jobs.value[job.id]
        _jobs.update { it + (job.id to job) }
        // Progress alone isn't worth a write.
        if (before?.state != job.state || before.remoteId != job.remoteId) save()
    }

    @Synchronized private fun save() {
        dir.mkdirs()
        // Finished ones are their files. The ones that failed are kept for what they say, the newest hundred.
        val keep = _jobs.value.values.filter { it.state != VideoJob.State.DONE }.sortedByDescending { it.startedAt }.take(100)
        val part = File(dir, "jobs.json.part")
        part.writeText(VideoJob.write(keep))
        if (!part.renameTo(book)) { book.delete(); part.renameTo(book) }
    }

    private fun load(): Map<String, VideoJob> = runCatching { VideoJob.read(book.readText()) }.getOrDefault(emptyList()).associateBy { it.id }

    companion object {
        /** On the chat's message: which job, and whose. */
        const val KEY_JOB = "video.job"
        const val KEY_PROVIDER = "video.provider"
        const val KEY_SECONDS = "video.seconds"

        fun metadata(id: String, kind: VideoProviderKind, seconds: Int) = mapOf(KEY_JOB to id, KEY_PROVIDER to kind.name, KEY_SECONDS to "$seconds")

        /** An id comes back out of a chat, which may have come from another phone, so it is only ever a file name. */
        internal fun safe(id: String): String = id.takeIf { Regex("[A-Za-z0-9-]{1,64}").matches(it) } ?: "unknown"
    }
}
