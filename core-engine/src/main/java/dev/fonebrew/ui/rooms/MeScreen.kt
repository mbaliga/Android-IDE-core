package dev.fonebrew.ui.rooms

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.ledger.Provenance
import dev.fonebrew.domain.state.UiState
import dev.fonebrew.ui.components.FigureRow
import dev.fonebrew.ui.components.InputOutputCard
import dev.fonebrew.ui.components.StayedHere
import dev.fonebrew.ui.state.MyselfPresenter
import java.util.Locale

/**
 * "Me · Myself · I": how much of your thinking stayed on this phone, what it took, what you have
 * connected, and the mirror that waits for you. All of it is counted here and sent nowhere. The
 * mirror (idiolect and drift) stays inert until the owner sets a baseline, and this page never
 * guesses one (binding rule 4, GitHub Issue #2).
 */
@Composable
fun MeScreen(onClose: () -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val providers by container.providerStore.providers.collectAsState()
    val imageProviders by container.imageProviderStore.providers.collectAsState()
    val objectProviders by container.object3dProviderStore.providers.collectAsState()
    val videoProviders by container.videoProviderStore.providers.collectAsState()
    val hosts by container.gitHostStore.hosts.collectAsState()
    val entries by remember { container.ledgerStore.entries() }.collectAsState(initial = emptyList())
    val currency by container.pricingStore.currencyCode.collectAsState()
    val locale = Locale.getDefault()

    OverRoomPage("Me · Myself · I", onClose) {
        val used = (MyselfPresenter.present(entries) as? UiState.Ready)?.value
        if (used == null) {
            SettingsNote("Once you've chatted, this shows how much of it stayed on this phone.", Modifier.padding(top = 8.dp))
        } else {
            Column(Modifier.padding(top = 12.dp)) { StayedHere(used.provenanceSplit, locale) }
            SettingsSection("What it took", info = "Every reply is counted on this phone. The cost uses the prices you set for each provider in Settings, Models.") {
                InputOutputCard(used.totals, locale, currency, showCost = true)
            }
            SettingsSection("By model") {
                // A search or a tool is kept in the same book, but it isn't a model and has no tokens.
                used.byModel.filterValues { it.totalTokens > 0 }.forEach { (id, m) ->
                    FigureRow(
                        container.modelRegistry.byId(id)?.displayName ?: if (id.startsWith("cloud:")) "A cloud model you removed" else id.substringAfter(':'),
                        LocaleFormat.tokens(m.totalTokens, locale) + " tokens", cloud = m.provenance != Provenance.LOCAL,
                    )
                }
            }
        }
        SettingsSection("Connected") {
            if (providers.isEmpty() && imageProviders.isEmpty() && objectProviders.isEmpty() && videoProviders.isEmpty() && hosts.isEmpty()) SettingsNote("Nothing yet. Everything runs on this phone.")
            providers.forEach { Connected(it.displayName, "Cloud · chat") }
            imageProviders.forEach { Connected(it.displayName, "Cloud · pictures") }
            objectProviders.forEach { Connected(it.displayName, "Cloud · 3D objects") }
            videoProviders.forEach { Connected(it.name, "Cloud · videos") }
            hosts.forEach { Connected("${it.owner}/${it.repo}", "Git host") }
        }
        SettingsSection(
            "The mirror",
            info = "It reflects how you write back to you, and shows when that drifts. It starts only from a baseline you set yourself, stays on this phone, and is for you alone.",
        ) { SettingsNote("Off until you set your own baseline.") }
    }
}

@Composable
private fun Connected(name: String, detail: String) {
    val c = LocalHyleColors.current
    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp).semantics(mergeDescendants = true) {}) {
        Text(name, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textMid)
    }
}
