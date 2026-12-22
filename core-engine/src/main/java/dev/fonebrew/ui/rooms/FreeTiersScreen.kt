package dev.fonebrew.ui.rooms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphIcon
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HylePillTone
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.ProviderUsage
import dev.fonebrew.domain.cost.FreeTierMatch
import dev.fonebrew.domain.cost.FreeTierProvider
import dev.fonebrew.domain.cost.FreeTierWords
import dev.fonebrew.ui.chat.ChatSheet
import kotlinx.coroutines.launch

/**
 * Which cloud providers give something free, and how much (owner ask). The numbers belong to the
 * providers and change, so every row opens the page it came from and the date it was checked is
 * always shown. Fetching a newer list goes online, so it asks first, each kind of time.
 */
@Composable
fun FreeTiersScreen(onClose: () -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val session = container.sessionStore
    val scope = rememberCoroutineScope()
    val opener = LocalUriHandler.current
    var catalog by remember { mutableStateOf(container.freeTierStore.catalog()) }
    val mine by container.providerStore.providers.collectAsState()
    val usage by container.freeTierUsageStore.usage.collectAsState()
    val auto by session.freeTierAutoUpdate.collectAsState()
    val source by session.freeTierSourceUrl.collectAsState()
    var updating by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<Asking?>(null) }

    fun update() {
        scope.launch {
            updating = true
            said = null
            container.freeTierUpdater.update(source).fold(
                { catalog = container.freeTierStore.catalog(); said = "This is the newest list." },
                { said = "Couldn't get a newer list: ${it.message}" },
            )
            updating = false
        }
    }
    // Only for someone who turned it on, and was told then that it goes online.
    LaunchedEffect(Unit) { if (auto) update() }

    fun open(p: FreeTierProvider) { if (p.sourceUrl.isNotBlank()) runCatching { opener.openUri(p.sourceUrl) } }

    OverRoomPage("Free tiers", onClose) {
        if (mine.isNotEmpty()) SettingsSection("Yours") {
            mine.forEach { p ->
                val u = usage[p.id] ?: ProviderUsage()
                val tier = FreeTierMatch.match(p, catalog)
                TierRow(p.displayName, FreeTierWords.used(u.requestsToday, u.tokensToday, u.tokensThisMonth, tier), tier?.let { { open(it) } })
            }
        }
        if (catalog.ongoing.isNotEmpty()) {
            SettingsSection("Free every day", info = "What each provider says it gives. These change often, so check its page before you count on one.") {
                catalog.ongoing.forEach { p -> TierRow(p.name, FreeTierWords.line(p)) { open(p) } }
            }
        }
        if (catalog.trial.isNotEmpty()) SettingsSection("Free to start") {
            catalog.trial.forEach { p -> TierRow(p.name, FreeTierWords.line(p)) { open(p) } }
        }
        SettingsSection("This list") {
            SettingsNote(said ?: catalog.lastUpdated.ifBlank { null }?.let { "Checked on $it." } ?: "It hasn't been checked yet.")
            HylePill(if (updating) "Getting it" else "Get the newest", { asking = Asking.ONCE }, enabled = !updating, secondary = true)
            SettingsSwitch("Do this whenever I open the page", auto, { if (it) asking = Asking.ALWAYS else session.setFreeTierAutoUpdate(false) })
        }
    }

    asking?.let { a ->
        val c = LocalHyleColors.current
        ChatSheet({ asking = null }) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    if (a == Asking.ALWAYS) "Go online each time you open this page?" else "Go online for the newest list?",
                    style = MaterialTheme.typography.headlineSmall, color = c.textHigh, textAlign = TextAlign.Center,
                )
                Text(
                    "Fonebrew asks ${source.substringAfter("://").substringBefore('/')} for it, and sends nothing about you.",
                    style = MaterialTheme.typography.bodyMedium, color = c.textMid, textAlign = TextAlign.Center,
                )
                HylePill("Go online", { asking = null; if (a == Asking.ALWAYS) session.setFreeTierAutoUpdate(true); update() }, height = 56.dp)
                HylePill("Take me back", { asking = null }, tone = HylePillTone.TEXT)
            }
        }
    }
}

private enum class Asking { ONCE, ALWAYS }

@Composable
private fun TierRow(name: String, detail: String, onOpen: (() -> Unit)?) {
    val c = LocalHyleColors.current
    Row(
        Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open its page", onClick = onOpen) else Modifier).heightIn(min = 60.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = c.textHigh)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textMid)
        }
        if (onOpen != null) HyleGlyphIcon(HyleGlyph.GLOBE, c.textMid, size = 18.dp)
    }
}
