package dev.fonebrew.domain.catalog

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a newly fetched model list changed, for whoever asked for it. */
object CatalogNews {
    /** The list to go by: a fetched one, unless this version of the app came with a newer one. */
    fun newer(fetched: RemoteModelCatalog?, bundled: RemoteModelCatalog): RemoteModelCatalog =
        if (fetched != null && fetched.entries.isNotEmpty() && fetched.lastUpdated >= bundled.lastUpdated) fetched else bundled

    /** Only what can be downloaded counts as new; a model listed with no address yet isn't. */
    fun line(before: RemoteModelCatalog, after: RemoteModelCatalog): String {
        val had = ready(before).mapTo(HashSet()) { it.id }
        val new = ready(after).filter { it.id !in had }.map { it.name }
        return when (new.size) {
            0 -> "Nothing new since the last list."
            1 -> "One new model: ${new[0]}."
            2, 3 -> "${new.size} new models: ${new.dropLast(1).joinToString(", ")} and ${new.last()}."
            else -> "${new.size} new models."
        }
    }

    /** The list's own date the way people write one, or as it came when it isn't one. */
    fun day(lastUpdated: String): String = runCatching { DAY.format(LocalDate.parse(lastUpdated)) }.getOrDefault(lastUpdated)

    private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

    private fun ready(c: RemoteModelCatalog) = c.entries.filter { it.kind != RemoteCatalogKind.UNKNOWN && it.downloadUrl != null }
}
