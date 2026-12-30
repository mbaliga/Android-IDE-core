package dev.fonebrew.data

import dev.fonebrew.data.net.NearbyHttp
import dev.fonebrew.domain.cloud.ModelList
import dev.fonebrew.domain.cloud.OfferedModel
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.cloud.ServerAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Asks one provider, once, which models it has: only when the owner taps for it, and with the owner's key, if there is one. */
class ProviderModels(
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).followRedirects(false).build(),
) {
    suspend fun list(kind: ProviderKind, baseUrl: String, key: String): Result<List<OfferedModel>> = withContext(Dispatchers.IO) {
        runCatching {
            ServerAddress.refusal(baseUrl)?.let { error(it) }
            val request = Request.Builder().url(ModelList.url(kind, baseUrl))
                .apply { ModelList.headers(kind, key).forEach { (k, v) -> header(k, v) } }.build()
            val answer = try { NearbyHttp.client(baseUrl, client).newCall(request).execute() } catch (e: IOException) { error(ServerAddress.silent(baseUrl)) }
            answer.use { r ->
                if (!r.isSuccessful) error(ModelList.refusal(r.code))
                ModelList.read(kind, r.body?.string().orEmpty())
            }
        }
    }
}
