// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.rooms

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.CouncilStore
import dev.fonebrew.data.Participant
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.council.AnswerCost
import dev.fonebrew.domain.council.Asked
import dev.fonebrew.domain.council.SeveralModels
import dev.fonebrew.domain.council.WhoAnswers
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.roughTokens
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** What the next message in the open chat would cost with these answering, as far as the prices set say. [models] are asked when several models answer. */
private suspend fun costOf(container: AppContainer, way: WhoAnswers, voices: List<Participant>, specs: List<ModelSpec>, models: List<ModelSpec>, active: ModelSpec?): AnswerCost? = withContext(Dispatchers.Default) {
    val path = container.sessionStore.activeLeafId.value?.let { container.repository.path(it) }.orEmpty()
    val chat = path.sumOf { roughTokens(it.content) }
    val documents = DocMetadata.current(path.map { it.metadata })
    fun asked(spec: ModelSpec, voice: Participant?): Asked {
        val told = voice?.let { roughTokens(CouncilStore.systemPromptFor(it)) } ?: 0
        val reads = if (documents.isEmpty() && voice?.documents.isNullOrEmpty()) 0 else Grounding.budget(spec.contextWindow, chat)
        return Asked(spec.displayName, spec.isOnDevice, container.engineProvider.engineFor(spec)?.tokenizerId, told + reads)
    }
    val all = when (way) {
        WhoAnswers.ONE -> listOfNotNull(active?.let { asked(it, null) })
        WhoAnswers.VOICES -> voices.mapNotNull { v -> (specs.firstOrNull { it.id == v.modelId } ?: active)?.let { asked(it, v) } }
        WhoAnswers.MODELS -> models.map { asked(it, null) }
    }
    if (all.isEmpty()) null else AnswerCost.of(all, chat, container.pricingStore.book.value)
}

/** Under who answers: what asking them comes to, before anything is sent. */
@Composable
internal fun AnswerCostSection(way: WhoAnswers, voices: List<Participant>, specs: List<ModelSpec>, models: List<ModelSpec>, active: ModelSpec?) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val currency by container.pricingStore.currencyCode.collectAsState()
    val prices by container.pricingStore.book.collectAsState()
    var cost by remember { mutableStateOf<AnswerCost?>(null) }
    LaunchedEffect(listOf(way, voices, models, active, prices)) { cost = costOf(container, way, voices, specs, models, active) }
    val c = cost ?: return
    SettingsSection(
        "What it costs",
        info = "A rough figure, worked out before anything is sent: each cloud model that answers reads this whole chat and your message, and writes about 700 words, at the prices you set in Settings, Models. " +
            "Longer answers cost more. Models on this phone cost nothing.",
    ) {
        SettingsNote(c.line { LocaleFormat.currencyMinor(it, currency, Locale.getDefault()) }, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** The same in a few words for a chat where several answer, or null until it is worked out. */
@Composable
internal fun severalAnswersCost(everyModel: Boolean): String? {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val currency by container.pricingStore.currencyCode.collectAsState()
    var cost by remember { mutableStateOf<AnswerCost?>(null) }
    LaunchedEffect(everyModel) {
        val specs = withContext(Dispatchers.Default) { container.modelRegistry.allSpecs().filter { it.runtime != Runtime.ECHO_DEV && container.engineProvider.isRunnable(it) } }
        val active = container.sessionStore.activeModelId.value?.let { container.modelRegistry.byId(it) }
        cost = costOf(container, if (everyModel) WhoAnswers.MODELS else WhoAnswers.VOICES, container.councilStore.participants.value.filter { it.on }, specs, SeveralModels.asked(specs, active, container.councilStore.cloudModels.value), active)
    }
    return cost?.short { LocaleFormat.currencyMinor(it, currency, Locale.getDefault()) }
}
