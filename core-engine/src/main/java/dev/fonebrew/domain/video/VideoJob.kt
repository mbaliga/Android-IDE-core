// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.video

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/** One video being made, or how that ended. Kept on the phone so it carries on after the app is closed. */
data class VideoJob(
    val id: String,
    val providerId: String,
    val kind: VideoProviderKind,
    val prompt: String,
    val seconds: Int,
    val state: State = State.SENDING,
    /** The provider's own id for it, once it has one. */
    val remoteId: String? = null,
    val progress: Float? = null,
    val problem: String? = null,
    val startedAt: Long = 0,
) {
    enum class State { SENDING, MAKING, SAVING, DONE, FAILED }

    val open: Boolean get() = state != State.DONE && state != State.FAILED

    /** What the chat shows while there is no video to play. */
    fun words(): String = when (state) {
        State.SENDING -> "Asking ${kind.label} for the video"
        State.MAKING -> "${kind.label} is making the video. You can carry on, or leave the app"
        State.SAVING -> "Bringing the video here"
        State.DONE -> "The video is here"
        State.FAILED -> problem ?: "The video wasn't made."
    }

    companion object {
        fun write(jobs: List<VideoJob>): String = JSONArray().apply {
            for (j in jobs) put(
                JSONObject().put("id", j.id).put("providerId", j.providerId).put("kind", j.kind.name).put("prompt", j.prompt).put("seconds", j.seconds)
                    .put("state", j.state.name).put("remoteId", j.remoteId ?: JSONObject.NULL).put("problem", j.problem ?: JSONObject.NULL).put("startedAt", j.startedAt),
            )
        }.toString()

        fun read(text: String): List<VideoJob> {
            val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { o ->
                runCatching {
                    VideoJob(
                        o.getString("id"), o.getString("providerId"), VideoProviderKind.valueOf(o.getString("kind")), o.getString("prompt"), o.getInt("seconds"),
                        State.valueOf(o.getString("state")), if (o.isNull("remoteId")) null else o.getString("remoteId"),
                        problem = if (o.isNull("problem")) null else o.getString("problem"), startedAt = o.optLong("startedAt"),
                    )
                }.getOrNull()
            }
        }
    }
}

/** The network, as the maker sees it. */
interface VideoNet {
    class Answer(val code: Int, val body: String)

    /** Throws [java.io.IOException] when there is no answer. */
    suspend fun call(request: VideoHttp): Answer

    /** Streams the file somewhere safe and returns once it is whole and looks like a video. */
    suspend fun fetch(url: String, headers: Map<String, String>)

    suspend fun keep(bytes: ByteArray)
}

/**
 * Takes one video from asking to having it. The first request costs money, so it is sent exactly once and
 * never repeated by itself; after that, a lost connection only means asking again how it is going.
 */
class VideoMaker(
    private val net: VideoNet,
    private val base: (VideoProviderKind) -> String = { it.baseUrl },
    private val everyMs: Long = 6_000,
    private val clock: () -> Long = System::currentTimeMillis,
    private val giveUpAfterMs: Long = 45 * 60_000,
) {
    /** [ask] is null when carrying on with one the provider already has. Every change goes to [say]. */
    suspend fun make(start: VideoJob, key: String, ask: VideoAsk?, say: (VideoJob) -> Unit): VideoJob {
        var job = start
        fun now(next: VideoJob): VideoJob { job = next; say(next); return next }
        try {
            val began = clock()
            var step: VideoStep = if (job.remoteId != null) VideoStep.Waiting(job.remoteId!!) else {
                if (ask == null) return now(job.failed("Fonebrew was closed before ${job.kind.label} answered. It may still have charged you, so look there before you try again."))
                val a = try {
                    net.call(VideoApi.create(job.kind, key, ask, base(job.kind)))
                } catch (e: java.io.IOException) {
                    return now(job.failed("The connection dropped before ${job.kind.label} answered. It may still have charged you, so look there before you try again."))
                }
                if (a.code !in 200..299) return now(job.failed(VideoApi.refusal(job.kind, a.code, a.body)))
                VideoApi.read(job.kind, a.body, base = base(job.kind))
            }
            var missed = 0
            while (true) {
                when (val s = step) {
                    is VideoStep.Failed -> return now(job.failed(s.reason))
                    is VideoStep.Ready -> {
                        now(job.copy(state = VideoJob.State.SAVING, progress = null))
                        when (val f = s.file) {
                            is VideoFile.Here -> net.keep(f.bytes)
                            is VideoFile.At -> net.fetch(f.url, if (f.withKey) VideoApi.headers(job.kind, key) else emptyMap())
                        }
                        return now(job.copy(state = VideoJob.State.DONE))
                    }
                    is VideoStep.Waiting -> {
                        now(job.copy(state = VideoJob.State.MAKING, remoteId = s.remoteId, progress = s.progress))
                        if (clock() - began > giveUpAfterMs) return now(job.failed("${job.kind.label} still hadn't finished after ${giveUpAfterMs / 60_000} minutes. It may still be there in your account."))
                        delay(everyMs)
                        val a = try { net.call(VideoApi.check(job.kind, key, s.remoteId, base(job.kind))) } catch (e: java.io.IOException) { null }
                        step = when {
                            a == null || a.code in 500..599 || a.code == 429 -> {
                                if (++missed > MISSES) return now(job.failed("${job.kind.label} can't be reached. Tap Look again when you're back online."))
                                s
                            }
                            a.code !in 200..299 -> return now(job.failed(VideoApi.refusal(job.kind, a.code, a.body)))
                            else -> { missed = 0; VideoApi.read(job.kind, a.body, s.remoteId, base(job.kind)) }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return now(job.failed(if (e is java.io.IOException) "The video didn't come through. Tap Look again to fetch it." else e.message ?: "The video wasn't made."))
        }
    }

    private fun VideoJob.failed(why: String) = copy(state = VideoJob.State.FAILED, problem = why, progress = null)

    private companion object { const val MISSES = 20 }
}
