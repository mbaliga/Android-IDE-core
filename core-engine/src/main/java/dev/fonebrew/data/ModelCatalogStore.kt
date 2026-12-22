package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.catalog.CatalogNews
import dev.fonebrew.domain.catalog.RemoteCatalogCodec
import dev.fonebrew.domain.catalog.RemoteModelCatalog
import java.io.File

/**
 * Loads the shared model catalog: the newer of the one in filesDir (written by
 * [ModelCatalogUpdater]) and the bundled `assets/model_catalog.json` snapshot — a
 * mirror of Nooz's `ai-catalogue/models.json` at bundle time. No network here — the refresh is a
 * consented fetch triggered from the Models screen, never the app phoning home (binding rule 1).
 */
class ModelCatalogStore(context: Context) {

    private val appContext = context.applicationContext

    fun catalog(): RemoteModelCatalog {
        val fetched = runCatching { File(appContext.filesDir, OVERRIDE).takeIf { it.exists() }?.readText()?.let(RemoteCatalogCodec::decode) }.getOrNull()
        val bundled = runCatching { RemoteCatalogCodec.decode(appContext.assets.open(ASSET).bufferedReader().use { it.readText() }) }
            .getOrElse { RemoteModelCatalog(schemaVersion = 1, lastUpdated = "", entries = emptyList()) }
        return CatalogNews.newer(fetched, bundled)
    }

    private companion object {
        const val ASSET = "model_catalog.json"
        const val OVERRIDE = "model_catalog.json"
    }
}
