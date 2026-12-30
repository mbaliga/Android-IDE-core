package dev.fonebrew.data

import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitRequest
import dev.fonebrew.domain.net.Trouble
import dev.fonebrew.domain.net.reaching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray

/**
 * Thin network adapter that executes the pure [GitRequest]s from [GitContentsApi]
 * against the user's host (OkHttp, as the cloud engines use). The app talks ONLY to
 * the configured host. Owner-verified on device — there's no host to hit in CI.
 */
open class GitTransport(private val client: OkHttpClient = OkHttpClient()) {

    data class Resp(val code: Int, val body: String)

    open suspend fun execute(req: GitRequest): Resp = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(req.url)
        req.headers.forEach { (k, v) -> builder.header(k, v) }
        when (req.method) {
            "GET" -> builder.get()
            "PUT" -> builder.put((req.body ?: "").toRequestBody(JSON))
            "POST" -> builder.post((req.body ?: "").toRequestBody(JSON))
            else -> builder.method(req.method, req.body?.toRequestBody(JSON))
        }
        reaching { client.newCall(builder.build()).execute().use { r -> Resp(r.code, r.body?.string().orEmpty()) } }
    }

    /** Cheap probe: list branches. Returns the branch count on success. */
    suspend fun testConnection(host: GitHost, token: String): Result<Int> = runCatching {
        val r = execute(GitContentsApi.listBranches(host, token))
        if (r.code !in 200..299) error(Trouble.answered(host.displayName, r.code, Trouble.reasonIn(r.body)))
        runCatching { JSONArray(r.body).length() }.getOrDefault(0)
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

/**
 * A contents-API file response carries base64 in "content" (GitHub wraps lines). Null when it isn't text that would go
 * back just as it came: other letters than UTF-8, or a file so large that the host leaves its words out.
 */
internal fun decodeContentsBody(body: String): String? = runCatching {
    val o = org.json.JSONObject(body)
    if (o.optString("encoding", "base64").let { it.isNotEmpty() && it != "base64" }) return@runCatching null
    val b64 = o.optString("content").replace("\n", "").replace("\r", "")
    if (b64.isEmpty() && o.optLong("size", 0) > 0) null else exactText(java.util.Base64.getDecoder().decode(b64))
}.getOrNull()

/** [bytes] as UTF-8 text, or null when they aren't: a letter that can't be read would be written back as another one. */
internal fun exactText(bytes: ByteArray): String? =
    try { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() } catch (_: java.nio.charset.CharacterCodingException) { null }
