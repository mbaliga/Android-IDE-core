package dev.fonebrew.domain.catalog

import dev.fonebrew.domain.device.DeviceSpec
import dev.fonebrew.domain.device.FitVerdict
import dev.fonebrew.domain.device.ModelFit

/** The four download sizes a new chat offers. [upTo] is the largest file that still counts as it. */
enum class ModelSize(val label: String, val spoken: String, val upTo: Long) {
    S("S", "Small", 1_600_000_000L),
    M("M", "Medium", 3_200_000_000L),
    L("L", "Large", 6_000_000_000L),
    XL("XL", "Extra large", Long.MAX_VALUE);

    companion object {
        fun of(sizeBytes: Long): ModelSize = entries.first { sizeBytes <= it.upTo }
    }
}

/** One size and the model that stands for it on this phone. */
data class SizedModel(val size: ModelSize, val model: CatalogModel, val fit: FitVerdict) {
    val downloadable: Boolean get() = fit != FitVerdict.WONT_FIT
}

/**
 * Turns the catalog into at most four choices, one per [ModelSize], so a first download is a choice
 * of size instead of a list of file names. Pure.
 *
 * An entry with no download address is never offered (a button that does nothing), and neither is
 * one the catalog marks as not policy-safe: those stay in the full model list. Within a size the
 * largest that fits wins, then the largest that is tight; a size where nothing fits still shows,
 * disabled, so the phone's limit is visible.
 */
object ModelSizing {

    fun choices(catalog: List<CatalogModel>, device: DeviceSpec): List<SizedModel> =
        catalog
            .filter { it.policySafe && it.downloadUrl != null }
            .groupBy { ModelSize.of(it.sizeBytes) }
            .toSortedMap()
            .map { (size, models) ->
                val judged = models.map { SizedModel(size, it, ModelFit.check(it.sizeBytes, device).verdict) }
                judged.filter { it.fit == FitVerdict.FITS }.maxByOrNull { it.model.sizeBytes }
                    ?: judged.filter { it.fit == FitVerdict.TIGHT }.maxByOrNull { it.model.sizeBytes }
                    ?: judged.minBy { it.model.sizeBytes }
            }

    /** The size to preselect: [StarterModels]' pick when it is offered, else the largest that fits. */
    fun preselect(choices: List<SizedModel>, device: DeviceSpec): SizedModel? {
        val starter = StarterModels.recommend(choices.map { it.model }, device)
        return choices.firstOrNull { it.model.id == starter?.id }
            ?: choices.lastOrNull { it.downloadable }
    }
}
