package dev.fonebrew.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.DeviceInfo
import dev.fonebrew.data.DownloadCenter
import dev.fonebrew.data.LocalModel
import dev.fonebrew.data.LocalModelStore
import dev.fonebrew.data.ModelCatalogStore
import dev.fonebrew.data.ModelCatalogUpdater
import dev.fonebrew.data.ModelDownloader
import dev.fonebrew.data.PickedModels
import dev.fonebrew.domain.catalog.CatalogModel
import dev.fonebrew.domain.catalog.ModelCatalogMapper
import dev.fonebrew.domain.device.DeviceSpec
import dev.fonebrew.domain.device.FitResult
import dev.fonebrew.domain.device.ModelFit
import dev.fonebrew.domain.model.OwnModel
import dev.fonebrew.flavor.InvocationFeatures
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Drives the model download manager: device-fit gating (handoff §1) and
 * user-initiated GGUF downloads (§3, sanctioned egress). Downloads run in the
 * process-wide [DownloadCenter], so they survive leaving this screen.
 *
 * The catalog itself is Nooz's shared `ai-catalogue/models.json` (see [ModelCatalogStore]) —
 * [catalog] starts from the bundled/synced snapshot and [refreshCatalog] re-reads it after a
 * consented [ModelCatalogUpdater.update] fetch.
 */
class ModelsViewModel(
    app: Application,
    private val store: LocalModelStore,
    private val downloader: ModelDownloader,
    private val center: DownloadCenter,
    private val catalogStore: ModelCatalogStore,
) : AndroidViewModel(app) {

    val device: DeviceSpec = DeviceInfo.read(app)

    var catalog: List<CatalogModel> by mutableStateOf(loadCatalog())
        private set
    var catalogLastUpdated: String by mutableStateOf(catalogStore.catalog().lastUpdated)
        private set

    val downloaded: StateFlow<List<LocalModel>> = store.models

    val progress: StateFlow<Map<String, ModelDownloader.Progress>> =
        center.active
            .map { active -> active.mapValues { it.value.progress } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun fit(sizeBytes: Long): FitResult = ModelFit.check(sizeBytes, device)

    fun download(id: String, url: String, fileName: String, sizeBytes: Long? = null) =
        center.enqueue(id, url, fileName, downloader, sizeBytes)

    /** No-op when the catalog has no verified mirror for this model yet (null downloadUrl) —
     *  the UI gates the download action on that, per the catalog's own honesty rule. */
    fun downloadCatalog(model: CatalogModel) {
        val url = model.downloadUrl ?: return
        download(model.id, url, model.fileName, model.sizeBytes)
    }

    fun downloadCustom(at: OwnModel.Address.Found) = download(OWN + at.fileName, at.url, at.fileName)

    /** Brings in a file the person picked. Returns why it can't be, or null when it is on its way. */
    suspend fun bringFile(uri: Uri): String? =
        PickedModels.bring(getApplication<Application>(), uri, OWN, center, downloader, downloaded.value.map { it.name })

    fun retry(id: String) = center.retry(id)

    fun cancel(id: String) = center.cancel(id)

    fun delete(model: LocalModel) = store.delete(model)

    fun isDownloaded(fileName: String): Boolean = downloaded.value.any { it.name == fileName }

    /** Re-read the catalog store — call after a consented [ModelCatalogUpdater.update] succeeds. */
    fun refreshCatalog() {
        catalog = loadCatalog()
        catalogLastUpdated = catalogStore.catalog().lastUpdated
    }

    private fun loadCatalog(): List<CatalogModel> =
        ModelCatalogMapper.chatModels(catalogStore.catalog(), InvocationFeatures.CATALOG_POLICY_SAFE_ONLY)

    companion object {
        /** What the id of a model of one's own begins with, downloaded or copied. */
        const val OWN = "custom:"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as FonebrewApp
                ModelsViewModel(
                    app,
                    app.container.localModelStore,
                    app.container.modelDownloader,
                    app.container.downloadCenter,
                    app.container.modelCatalogStore,
                )
            }
        }
    }
}
