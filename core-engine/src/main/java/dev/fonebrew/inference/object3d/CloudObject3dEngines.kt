package dev.fonebrew.inference.object3d

import dev.fonebrew.domain.cloud.words
import dev.fonebrew.domain.net.Trouble
import dev.fonebrew.domain.net.reaching
import dev.fonebrew.domain.object3d.CloudObject3dContracts
import dev.fonebrew.domain.object3d.DownloadUrlValidation
import dev.fonebrew.domain.object3d.Object3dCloudProvider
import dev.fonebrew.domain.object3d.Object3dHttpRequest
import dev.fonebrew.domain.object3d.Object3dJobMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

private val httpJson = "application/json; charset=utf-8".toMediaType()

private val object3dClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .build()

/** §5 poll cadence — generous but bounded so a stuck job fails honestly instead of hanging the
 *  coroutine forever (~10 minutes total at this interval/count). */
private const val POLL_INTERVAL_MS = 4_000L
private const val MAX_POLLS = 150
/** A lost connection is waited out for about a minute and a half. */
private const val MISSES = 20

/** The service has the job, and it may be paid for: the object isn't lost, only not here yet. */
class StillBeingMade(message: String) : IllegalStateException(message)

private class Answered(val code: Int, message: String) : IllegalStateException(message)

/**
 * docs/design/objects-3d.md §5's provider-generic seam: create (text-to-3D or image-to-3D) ->
 * poll -> download a validated GLB. Every implementation is, by construction, a watched-cloud
 * call (binding rule 2) — a caller must only ever invoke this after the user's per-use opt-in
 * (§1's mini-chooser), never as a silent fallback from
 * [dev.fonebrew.inference.object3d.ProceduralObjectEngine]'s on-device path.
 *
 * Network execution is owner-verified (CLAUDE.md "Environment honesty" — no host in CI, and the
 * real Meshy/Tripo response shapes below are this file's best-effort reading of each vendor's
 * public API docs, not something this container can exercise against the network). The request
 * building and the download-host check this class calls into
 * ([CloudObject3dContracts.textTo3dCreate]/[CloudObject3dContracts.imageTo3dCreate]/
 * [CloudObject3dContracts.pollJob]/[CloudObject3dContracts.validateDownloadUrl]) are pure and
 * JVM-tested; this class is the thin OkHttp adapter §5 asks for. So are the per-provider response
 * readers below ([MeshyResponses]/[TripoResponses]) — deliberately split out as pure
 * `JSONObject -> value` functions so their field-extraction logic is unit-testable without a
 * network call, even though the engines themselves are not.
 */
interface CloudObject3dEngine {
    val provider: Object3dCloudProvider

    /** Text-to-3D: create -> poll -> download. Returns the downloaded GLB bytes. */
    suspend fun textTo3d(prompt: String, artStyle: String? = null, started: (jobId: String) -> Unit = {}): ByteArray

    /** Goes on with one the service is making already. Costs nothing more. */
    suspend fun carryOn(jobId: String): ByteArray

    /** Image-to-3D: same lifecycle, from a source image (URL or `data:` URI). */
    suspend fun imageTo3d(imageUrlOrDataUri: String): ByteArray
}

/** §5/§6's job status, folded down to the three outcomes the poll loop below acts on. */
internal enum class PollStatus { PENDING, DONE, FAILED }

/** Pure per-provider response reading — no network, no Android. Split out from the engine
 *  classes below purely so it is directly JVM-testable against a hand-built [JSONObject]. */
internal interface CloudObject3dResponses {
    fun providerJobId(createResponse: JSONObject): String?
    fun status(pollResponse: JSONObject): PollStatus
    fun downloadUrl(pollResponse: JSONObject): String?
    fun error(pollResponse: JSONObject): String?
}

/**
 * Meshy's Text-to-3D/Image-to-3D API (v2): create returns `{"result": "<job-id>"}`; poll returns
 * `{"id":..., "status": "PENDING"|"IN_PROGRESS"|"SUCCEEDED"|"FAILED"|"EXPIRED",
 * "model_urls": {"glb": "https://...", ...}, "task_error": {"message": "..."}}`. Best-effort per
 * this file's own class KDoc — field names read defensively (a couple of plausible fallbacks)
 * rather than asserting one exact shape, so a minor vendor drift degrades to an honest "no
 * download URL" error instead of a crash.
 */
internal object MeshyResponses : CloudObject3dResponses {
    override fun providerJobId(createResponse: JSONObject): String? =
        createResponse.optNonBlank("result") ?: createResponse.optNonBlank("id") ?: createResponse.optNonBlank("task_id")

    override fun status(pollResponse: JSONObject): PollStatus =
        when (pollResponse.words("status").uppercase()) {
            "SUCCEEDED", "SUCCESS", "COMPLETE", "COMPLETED" -> PollStatus.DONE
            "FAILED", "ERROR", "EXPIRED", "CANCELED", "CANCELLED" -> PollStatus.FAILED
            else -> PollStatus.PENDING
        }

    override fun downloadUrl(pollResponse: JSONObject): String? {
        val urls = pollResponse.optJSONObject("model_urls")
        return urls?.optNonBlank("glb") ?: pollResponse.optNonBlank("model_url") ?: pollResponse.optNonBlank("downloadUrl")
    }

    override fun error(pollResponse: JSONObject): String? =
        pollResponse.optJSONObject("task_error")?.optNonBlank("message") ?: pollResponse.optNonBlank("message")
}

/**
 * Tripo's Text-to-3D/Image-to-3D API (v2): both create and poll responses nest their payload
 * under `"data"` — create: `{"code":0,"data":{"task_id":"..."}}`; poll:
 * `{"code":0,"data":{"task_id":..., "status": "queued"|"running"|"success"|"failed",
 * "output": {"pbr_model": "https://...", "model": "https://..."}}}`. Same best-effort/defensive
 * reading discipline as [MeshyResponses] — see this file's class KDoc.
 */
internal object TripoResponses : CloudObject3dResponses {
    override fun providerJobId(createResponse: JSONObject): String? =
        (createResponse.optJSONObject("data") ?: createResponse).optNonBlank("task_id")

    override fun status(pollResponse: JSONObject): PollStatus {
        val data = pollResponse.optJSONObject("data") ?: pollResponse
        return when (data.words("status").lowercase()) {
            "success", "succeeded", "completed" -> PollStatus.DONE
            "failed", "error", "cancelled", "canceled", "banned" -> PollStatus.FAILED
            else -> PollStatus.PENDING
        }
    }

    override fun downloadUrl(pollResponse: JSONObject): String? {
        val data = pollResponse.optJSONObject("data") ?: pollResponse
        val output = data.optJSONObject("output")
        return output?.optNonBlank("pbr_model") ?: output?.optNonBlank("model") ?: data.optNonBlank("model_url")
    }

    override fun error(pollResponse: JSONObject): String? {
        val data = pollResponse.optJSONObject("data") ?: pollResponse
        return data.optNonBlank("error") ?: pollResponse.optNonBlank("message")
    }
}

private fun JSONObject.optNonBlank(key: String): String? = words(key).ifBlank { null }

/** Shared create/poll/download lifecycle (§5). Provider-specific only in [responses] and the
 *  request builders it calls into via [CloudObject3dContracts]. */
private class GenericCloudObject3dEngine(
    override val provider: Object3dCloudProvider,
    private val apiKey: String,
    private val responses: CloudObject3dResponses,
    /** §1's "custom base URL escape hatch": when set and different from the provider's own API
     *  host, every create/poll request is redirected there (e.g. a self-hosted gateway) — but
     *  the DOWNLOAD host check ([CloudObject3dContracts.validateDownloadUrl]) is never relaxed by
     *  this, on purpose: a truly third-party download host stays refused regardless of this
     *  setting, per binding rule 2's watched-object floor. */
    private val baseUrlOverride: String? = null,
) : CloudObject3dEngine {

    override suspend fun textTo3d(prompt: String, artStyle: String?, started: (jobId: String) -> Unit): ByteArray = withContext(Dispatchers.IO) {
        runLifecycle(CloudObject3dContracts.textTo3dCreate(provider, apiKey, prompt, artStyle), Object3dJobMode.TEXT_TO_3D, started)
    }

    override suspend fun imageTo3d(imageUrlOrDataUri: String): ByteArray = withContext(Dispatchers.IO) {
        runLifecycle(CloudObject3dContracts.imageTo3dCreate(provider, apiKey, imageUrlOrDataUri), Object3dJobMode.IMAGE_TO_3D) {}
    }

    override suspend fun carryOn(jobId: String): ByteArray = withContext(Dispatchers.IO) { wait(jobId, Object3dJobMode.TEXT_TO_3D) }

    private suspend fun runLifecycle(createRequest: Object3dHttpRequest, mode: Object3dJobMode, started: (jobId: String) -> Unit): ByteArray {
        val createBody = try {
            execute(createRequest)
        } catch (e: IOException) {
            if (generateSequence<Throwable>(e) { it.cause }.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException }) throw e
            error("The connection dropped before ${provider.label} answered. It may still have charged you, so look there before you try again.")
        }
        val providerJobId = responses.providerJobId(createBody)
            ?: error("${provider.label} didn't start it. Try again.")
        started(providerJobId)
        return wait(providerJobId, mode)
    }

    private suspend fun wait(jobId: String, mode: Object3dJobMode): ByteArray {
        var missed = 0
        repeat(MAX_POLLS) {
            val pollBody = try {
                execute(CloudObject3dContracts.pollJob(provider, apiKey, jobId, mode)).also { missed = 0 }
            } catch (e: Exception) {
                if (!passing(e)) throw e
                if (++missed > MISSES) throw StillBeingMade("${provider.label} can't be reached. It goes on making your object. Fonebrew looks again when you come back to this chat screen, and that costs nothing.")
                delay(POLL_INTERVAL_MS)
                return@repeat
            }
            when (responses.status(pollBody)) {
                PollStatus.DONE -> {
                    val url = responses.downloadUrl(pollBody)
                        ?: error("${provider.label} says it is done, but sent no object. Look at your account there.")
                    return try { download(url) } catch (e: Exception) {
                        if (passing(e)) throw StillBeingMade("Your object is made, but it couldn't be fetched. Fonebrew looks again when you come back to this chat screen, and that costs nothing.")
                        throw e
                    }
                }
                PollStatus.FAILED -> error("${provider.label} couldn't make it." + responses.error(pollBody)?.let { " It said: ${it.trimEnd('.')}." }.orEmpty())
                PollStatus.PENDING -> delay(POLL_INTERVAL_MS)
            }
        }
        throw StillBeingMade("${provider.label} is still making it. Fonebrew looks again when you come back to this chat screen, and that costs nothing.")
    }

    /** Whether asking again later may go better. */
    private fun passing(e: Exception): Boolean = e is IOException || (e is Answered && (e.code >= 500 || e.code == 429 || e.code == 408))

    private fun download(url: String): ByteArray {
        when (val validation = CloudObject3dContracts.validateDownloadUrl(provider, url)) {
            is DownloadUrlValidation.Refused -> error("${provider.label} pointed somewhere Fonebrew doesn't download from, so nothing was fetched.")
            is DownloadUrlValidation.Allowed -> Unit
        }
        reaching { object3dClient.newCall(Request.Builder().url(url).get().build()).execute() }.use { resp ->
            if (!resp.isSuccessful) throw Answered(resp.code, "The object couldn't be fetched. " + Trouble.answered(provider.label, resp.code))
            return resp.body?.bytes() ?: error("${provider.label} sent an empty file. Try again.")
        }
    }

    private fun execute(req: Object3dHttpRequest): JSONObject {
        val builder = Request.Builder().url(rewriteHost(req.url))
        req.headers.forEach { (k, v) -> builder.header(k, v) }
        val body = req.body
        builder.method(req.method, if (body != null) body.toRequestBody(httpJson) else null)
        reaching { object3dClient.newCall(builder.build()).execute() }.use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw Answered(resp.code, Trouble.answered(provider.label, resp.code, Trouble.reasonIn(text)))
            return runCatching { JSONObject(text) }.getOrElse {
                error("${provider.label} gave an answer Fonebrew can't use. Try again.")
            }
        }
    }

    private fun rewriteHost(url: String): String {
        val override = baseUrlOverride?.trim()?.trimEnd('/')
        if (override.isNullOrBlank() || override == provider.apiBaseUrl.trimEnd('/')) return url
        return if (url.startsWith(provider.apiBaseUrl)) override + url.removePrefix(provider.apiBaseUrl.trimEnd('/')) else url
    }
}

/** Mirrors [dev.fonebrew.inference.image.ImageEngineFactory]'s shape. */
object CloudObject3dEngineFactory {
    fun create(provider: Object3dCloudProvider, apiKey: String, baseUrl: String? = null): CloudObject3dEngine =
        when (provider) {
            Object3dCloudProvider.MESHY -> GenericCloudObject3dEngine(provider, apiKey, MeshyResponses, baseUrl)
            Object3dCloudProvider.TRIPO -> GenericCloudObject3dEngine(provider, apiKey, TripoResponses, baseUrl)
        }
}
