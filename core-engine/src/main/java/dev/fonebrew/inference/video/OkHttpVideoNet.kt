// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference.video

import dev.fonebrew.domain.video.VideoApi
import dev.fonebrew.domain.video.VideoHttp
import dev.fonebrew.domain.video.VideoNet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Reaches a video provider the person added, and fetches the finished file to [into]. A file server it
 * points to gets no key. The file is written beside its place and only takes it once it is whole and
 * starts like a video.
 */
class OkHttpVideoNet(private val into: File, private val http: OkHttpClient = CLIENT) : VideoNet {

    override suspend fun call(request: VideoHttp): VideoNet.Answer {
        val b = Request.Builder().url(request.url)
        request.headers.forEach { (k, v) -> b.header(k, v) }
        b.method(request.method, request.body?.toRequestBody("application/json; charset=utf-8".toMediaType()))
        return answer(b.build()).use { r -> withContext(Dispatchers.IO) { VideoNet.Answer(r.code, r.body?.string().orEmpty()) } }
    }

    override suspend fun fetch(url: String, headers: Map<String, String>) {
        val b = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> b.header(k, v) }
        // Followed by hand when a key goes along, so it can't be led somewhere else with it.
        val client = if (headers.isEmpty()) http else http.newBuilder().followRedirects(false).build()
        var r = answer(b.build(), client)
        if (headers.isNotEmpty() && r.code in 300..399) {
            val next = r.header("Location")?.let { r.request.url.resolve(it) }
            r.close()
            if (next == null || VideoApi.fileProblem(next.toString()) != null) throw IOException("The file has moved somewhere it can't be fetched from.")
            r = answer(Request.Builder().url(next).get().build(), http)
        }
        r.use { got ->
            if (!got.isSuccessful) throw IOException("The file server answered ${got.code}.")
            val body = got.body ?: throw IOException("The file server sent nothing.")
            write { out ->
                val scope = currentCoroutineContext()
                val buf = ByteArray(64 * 1024)
                var total = 0L
                val from = body.byteStream()
                while (true) {
                    scope.ensureActive()
                    val n = from.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MOST) throw IOException("The file is larger than a short video should be.")
                    out.write(buf, 0, n)
                }
                val said = body.contentLength()
                if (said >= 0 && said != total) throw IOException("The file stopped before its end.")
            }
        }
    }

    override suspend fun keep(bytes: ByteArray) = write { it.write(bytes) }

    private suspend fun write(fill: suspend (java.io.OutputStream) -> Unit) = withContext(Dispatchers.IO) {
        into.parentFile?.mkdirs()
        val part = File(into.path + ".part")
        try {
            part.outputStream().use { fill(it) }
            val head = ByteArray(16).let { h -> part.inputStream().use { val n = it.read(h); if (n <= 0) ByteArray(0) else h.copyOf(n) } }
            check(VideoApi.looksLikeVideo(head)) { "What came back isn't a video." }
            if (!part.renameTo(into)) throw IOException("The video couldn't be saved.")
        } finally {
            part.delete()
        }
    }

    private suspend fun answer(request: Request, client: OkHttpClient = http): Response = suspendCancellableCoroutine { go ->
        val call = client.newCall(request)
        go.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (go.isActive) go.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) { if (go.isActive) go.resume(response) else response.close() }
        })
    }

    companion object {
        private const val MOST = 512L * 1024 * 1024

        // Google makes the whole video before it answers. OkHttp must not send a paid request twice by itself.
        private val CLIENT: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(12, TimeUnit.MINUTES).writeTimeout(2, TimeUnit.MINUTES)
                .retryOnConnectionFailure(false).build()
        }
    }
}
