package dev.fonebrew.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.fonebrew.domain.net.BigDownload
import dev.fonebrew.service.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Process-wide home for model downloads, so they outlive whichever screen
 * started them (the old per-ViewModel coroutines died on backgrounding) and so
 * one glanceable surface (AppRoot strip + the foreground service notification)
 * can show everything in flight.
 *
 * Work runs in this singleton's scope; [DownloadService] only holds foreground
 * priority while anything is active — the same division of labour as
 * [dev.fonebrew.service.GenerationService].
 */
class DownloadCenter(private val context: Context, private val metered: () -> Boolean = { isMetered(context) }) {

    data class Request(
        val id: String,
        val url: String,
        val fileName: String,
        val downloader: ModelDownloader,
        /** How big the file is, where that is known beforehand. */
        val sizeBytes: Long? = null,
        /** Set when it isn't fetched from [url] but copied from a file on this phone. */
        val picked: ModelDownloader.Picked? = null,
    )

    /** A download that waits for a yes, because the connection may charge for it. */
    data class Ask(val request: Request, val have: Long)

    data class State(
        val request: Request,
        val progress: ModelDownloader.Progress,
        /** User-paused: the transfer is stopped but the .part is kept for resume. */
        val paused: Boolean = false,
    ) {
        val failed: Boolean get() = progress.error != null && !paused
        val running: Boolean get() = !progress.done && progress.error == null && !paused
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()
    /** Ones told to stop that may still be writing. The next one for the same file waits for them. */
    private val stopping = HashMap<String, Job>()
    /** Downloads the person said yes to on a connection that counts. It holds until the file is here or given up. */
    private val saidYes = HashSet<String>()

    /** What to go on with after the app was closed. Without it gigabytes of half a file lie there, and nothing shows them. */
    private val kept by lazy { context.getSharedPreferences("fonebrew.downloads", Context.MODE_PRIVATE) }
    private var byName: Map<String, ModelDownloader> = emptyMap()

    @Synchronized
    fun comeBack(downloaders: Map<String, ModelDownloader>) {
        byName = downloaders
        for ((id, raw) in kept.all) {
            val o = runCatching { org.json.JSONObject(raw as String) }.getOrNull()
            val into = o?.optString("into")?.let(downloaders::get)
            val had = if (o == null || into == null) 0L else into.partFile(o.optString("file")).length()
            if (o == null || into == null || had == 0L) { kept.edit().remove(id).apply(); continue }
            val size = o.optLong("size")
            _active.update { it + (id to State(Request(id, o.optString("url"), o.optString("file"), into, size.takeIf { s -> s > 0 }), ModelDownloader.Progress(had, size), paused = true)) }
        }
    }

    private fun keep(r: Request) {
        val into = byName.entries.firstOrNull { it.value === r.downloader }?.key ?: return
        if (r.picked == null) kept.edit().putString(r.id, org.json.JSONObject().put("url", r.url).put("file", r.fileName).put("size", r.sizeBytes ?: 0L).put("into", into).toString()).apply()
    }

    private fun forget(id: String) { if (byName.isNotEmpty()) kept.edit().remove(id).apply() }

    private val _ask = MutableStateFlow<Ask?>(null)
    val ask: StateFlow<Ask?> = _ask.asStateFlow()

    private val _active = MutableStateFlow<Map<String, State>>(emptyMap())
    val active: StateFlow<Map<String, State>> = _active.asStateFlow()

    /** Start (or resume) a download. A no-op while the same id is already running. */
    fun enqueue(id: String, url: String, fileName: String, downloader: ModelDownloader, sizeBytes: Long? = null) =
        begin(Request(id, url, fileName, downloader, sizeBytes?.takeIf { it > 0 }))

    /** Copies a file the person picked in among the models. It runs, shows and stops like a download. */
    fun copyIn(id: String, picked: ModelDownloader.Picked, fileName: String, downloader: ModelDownloader) =
        begin(Request(id, "", fileName, downloader, picked.size.takeIf { it > 0 }, picked))

    /** The answer to [ask]. */
    @Synchronized
    fun answer(yes: Boolean) {
        val request = _ask.value?.request ?: return
        _ask.value = null
        if (yes) { saidYes += request.id; begin(request) }
    }

    @Synchronized
    private fun begin(request: Request) {
        val (id, url, fileName, downloader) = request
        if (jobs[id]?.isActive == true) return
        val resumeFrom = if (request.picked != null) 0 else downloader.partFile(fileName).length()
        if (request.picked == null && BigDownload.asks(metered(), id in saidYes, request.sizeBytes, resumeFrom)) { _ask.value = Ask(request, resumeFrom); return }
        _active.update { it + (id to State(request, ModelDownloader.Progress(resumeFrom, 0))) }
        keep(request)
        DownloadService.start(context)
        val before = stopping.remove(id)
        jobs[id] = scope.launch {
            before?.join()
            (request.picked?.let { downloader.copyIn(it, fileName) } ?: downloader.download(url, fileName)).collect { p ->
                _active.update { it + (id to State(request, p)) }
            }
            if (_active.value[id]?.progress?.done == true) {
                _active.update { it - id }
                forget(id)
                synchronized(this@DownloadCenter) { saidYes -= id }
            }
            onJobFinished(id)
        }
    }

    /** Retry a failed or paused download — resumes from the kept .part. */
    fun retry(id: String) {
        val request = _active.value[id]?.takeIf { it.failed || it.paused }?.request ?: return
        begin(request)
    }

    /** User pause: stop the transfer but keep the .part; [retry] resumes it. */
    @Synchronized
    fun pause(id: String) {
        val state = _active.value[id]?.takeIf { it.running } ?: return
        jobs.remove(id)?.let { it.cancel(); stopping[id] = it }
        state.request.downloader.hangUp(state.request.fileName)
        _active.update { it + (id to state.copy(paused = true)) }
        stopServiceIfIdle()
    }

    private val held = LinkedHashSet<String>()
    /** Whether something waits for the app to be opened. */
    val holding: Boolean @Synchronized get() = held.isNotEmpty()

    /** Android's time for downloading out of sight is up: everything under way pauses until [release]. */
    @Synchronized
    fun holdAll() { _active.value.values.filter { it.running }.forEach { held += it.request.id; pause(it.request.id) } }

    /** The app is open: what [holdAll] paused goes on, and what the person paused stays paused. */
    @Synchronized
    fun release() { held.toList().also { held.clear() }.forEach(::retry) }

    /** User cancel: stop the transfer and discard the partial file. */
    @Synchronized
    fun cancel(id: String) {
        val job = jobs.remove(id)?.also { it.cancel() } ?: stopping[id]
        saidYes -= id
        forget(id)
        _active.value[id]?.request?.let { r ->
            r.downloader.hangUp(r.fileName)
            stopping[id] = scope.launch { job?.join(); r.downloader.discardPart(r.fileName) }
        }
        _active.update { it - id }
        stopServiceIfIdle()
    }

    @Synchronized
    private fun onJobFinished(id: String) {
        jobs.remove(id)
        stopServiceIfIdle()
    }

    private fun stopServiceIfIdle() {
        if (jobs.values.none { it.isActive }) DownloadService.stop(context)
    }

    private companion object {
        /** With no connection at all there is nothing to ask about: the download says that itself. */
        fun isMetered(context: Context): Boolean = runCatching {
            val net = context.getSystemService(ConnectivityManager::class.java)
            val can = net?.activeNetwork?.let(net::getNetworkCapabilities) ?: return false
            !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) && !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)
        }.getOrDefault(false)
    }
}
