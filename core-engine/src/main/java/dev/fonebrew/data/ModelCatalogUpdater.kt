package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.catalog.RemoteCatalogCodec
import dev.fonebrew.domain.catalog.RemoteModelCatalog
import dev.fonebrew.domain.net.Trouble
import dev.fonebrew.domain.net.reaching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * Refreshes the model catalog from Nooz's `ai-catalogue/models.json` — **only ever on an
 * explicit, consented action** (manual "Update now" in the Models screen; same contract as
 * [FreeTierUpdater]). On-device is the default; this is a visible, opt-in network reach to a URL
 * shown in the UI (binding rules 1 & 2). On success it writes the override
 * `filesDir/model_catalog.json` that [ModelCatalogStore] prefers. Runtime is owner-verified (no
 * network in CI).
 */
class ModelCatalogUpdater(
    context: Context,
    private val client: OkHttpClient = OkHttpClient(),
) {
    private val appContext = context.applicationContext

    /** Fetch, check and keep. The list decides what the app offers to download, so it comes over https only. */
    suspend fun update(url: String): Result<RemoteModelCatalog> = withContext(Dispatchers.IO) {
        runCatching {
            require(url.startsWith("https://")) { "That address isn't a safe one. It has to start with https." }
            val resp = reaching { client.newCall(Request.Builder().url(url).build()).execute() }
            resp.use { r ->
                if (!r.isSuccessful) error(Trouble.answered("That site", r.code))
                val source = r.body?.source() ?: error("The list came back empty.")
                if (source.request(MAX_BYTES + 1)) error("The list is far bigger than it should be.")
                val body = source.readUtf8().takeIf { it.isNotBlank() } ?: error("The list came back empty.")
                val catalog = RemoteCatalogCodec.decode(body) // parse = validation
                require(catalog.entries.isNotEmpty()) { "There are no models in it." }
                // Written beside and swapped in, so a full phone can't leave half a list behind.
                val to = File(appContext.filesDir, "model_catalog.json")
                val temp = File(appContext.filesDir, "model_catalog.json.new")
                try {
                    temp.writeText(body)
                    check(temp.renameTo(to)) { "It couldn't be kept. The phone may be full." }
                } finally {
                    temp.delete()
                }
                catalog
            }
        }
    }

    private companion object {
        const val MAX_BYTES = 4L * 1024 * 1024
    }
}
