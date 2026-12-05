package dev.fonebrew.ui.rooms

import com.asystemofcells.hyle.cells.HyleProvenanceSource

/**
 * The on-device / cloud choice in Settings > Models, as words. On-device is first and the default
 * (rule 2); cloud is never a fallback and is always a watched object (rule 2), so its card says
 * CLOUD and WATCHED through the provenance mark, not through hue.
 */
object ProviderScopeChoice {
    data class Card(val title: String, val body: String, val source: HyleProvenanceSource, val watched: Boolean)

    val onDevice = Card(
        title = "On-device",
        body = "Runs on this phone. The default.",
        source = HyleProvenanceSource.ON_DEVICE,
        watched = false,
    )

    val cloud = Card(
        title = "Cloud · watched",
        body = "Opt-in, only for what you invoke. Your key stays encrypted on this phone.",
        source = HyleProvenanceSource.CLOUD,
        watched = true,
    )

    /** Order shown: on-device first. */
    val cards: List<Card> = listOf(onDevice, cloud)
}
