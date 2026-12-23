// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.portable.Here
import dev.fonebrew.data.DownloadCenter
import dev.fonebrew.domain.catalog.CatalogModel
import dev.fonebrew.domain.catalog.ModelCatalogMapper
import dev.fonebrew.domain.catalog.CatalogNews
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.KnownProvider
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.cost.FreeAllowance
import dev.fonebrew.domain.cost.FreeTierMatch
import dev.fonebrew.domain.cost.FreeTierWords
import dev.fonebrew.data.ProviderUsage
import dev.fonebrew.domain.device.FitVerdict
import dev.fonebrew.domain.device.ModelFit
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

class UiShelfModel(val id: String, val name: String, val facts: String, val fit: String, val fits: Boolean, val here: Boolean, val download: UiDownload?)
class UiLocal(val name: String, val title: String, val size: String)
class UiProvider(val id: String, val name: String, val model: String, val hasKey: Boolean, val kind: String, val address: String, val sees: Boolean, val window: Int, val known: String, val monthly: String)
class UiSeat(val id: String, val name: String, val cloud: Boolean, val takesPart: Boolean, val goodAt: String)
class UiFree(val id: String, val name: String, val line: String, val address: String, val place: Int, val mine: Boolean)

class ModelsState(
    val sizes: List<UiSize>, val shortage: String?, val live: UiDownload?, val choices: List<UiModel>, val shelf: List<UiShelfModel>, val here: List<UiLocal>, val memory: String,
    val providers: List<UiProvider>, val chooses: Boolean, val asksFirst: Boolean, val whoChooses: String?, val seats: List<UiSeat>,
    val freeOn: Boolean, val freeLine: String, val free: List<UiFree>, val freeStart: List<UiFree>, val listDated: String?, val said: String?,
)

class ModelsRoom internal constructor(private val f: Fonebrew) {
    private val vm = f.chatModel; private val c = f.container
    private val said = MutableStateFlow<String?>(null); private val listed = MutableStateFlow(0)
    private val downloads = combine(c.downloadCenter.active, c.localModelStore.models, listed) { a, b, n -> Triple(a, b, n) }
    private val cloud = combine(c.providerStore.providers, c.freeTierUsageStore.usage, c.freeAllowanceStore.choices) { a, b, d -> Triple(a, b, d) }
    private var catalog: List<CatalogModel> = ModelCatalogMapper.chatModels(c.modelCatalogStore.catalog(), true)

    val state: Feed<ModelsState> = combine(downloads, cloud, c.chooser.choices, c.sessionStore.activeModelId, said) { (active, local, _), (mine, usage, free), choices, now, said ->
        val uses = c.cloudUse.state.value
        val tiers = c.freeTierStore.catalog(); val names = catalog.associate { it.fileName to it.name }
        val live = vm.modelSizes.firstOrNull { active.containsKey(it.model.id) }?.let { download(active.getValue(it.model.id), it.model) }
        ModelsState(
            vm.modelSizes.map { s -> UiSize(s.model.id, s.size.label, s.size.spoken, s.model.name, facts(s.model, s.fit), s.downloadable, s == vm.preselectedSize) },
            if (vm.preselectedSize == null) "None of the listed models fits the ${gb(vm.device.totalRamBytes)} of memory here. You can add a smaller model file, or use a cloud model with your own key." else null,
            live, choices(now), catalog.map { m ->
                val fit = ModelFit.check(m.sizeBytes, vm.device)
                UiShelfModel(m.id, m.name, "${m.params}, ${gb(m.sizeBytes)}", fit.reason, fit.verdict != FitVerdict.WONT_FIT && m.downloadUrl != null, local.any { it.name == m.fileName }, active[m.id]?.let { download(it, m) })
            },
            local.map { UiLocal(it.name, names[it.name] ?: it.name.removeSuffix(".gguf"), gb(it.sizeBytes)) }, "This device has ${gb(vm.device.totalRamBytes)} of memory",
            mine.map { p -> UiProvider(p.id, p.displayName, p.model, c.providerStore.hasApiKey(p.id), p.kind.name, p.baseUrl, p.supportsVision, p.contextWindow, KnownProvider.of(p).name, uses.limits[p.id]?.toString().orEmpty()) },
            choices.on, choices.askFirst, c.chooser.whoChooses()?.displayName, if (choices.on) c.chooser.everyone().map { UiSeat(it.modelId, it.name, it.cloud, c.chooser.mayAnswer(it), it.goodAt) } else emptyList(),
            free.on, c.freeAllowanceStore.pick()?.use?.let { "The next question would go to ${it.name}." } ?: if (free.order.isEmpty()) "Turn on the ones that may take part." else FreeAllowance.NOBODY,
            mine.map { p -> val u = usage[p.id] ?: ProviderUsage(); val t = FreeTierMatch.match(p, tiers); UiFree(p.id, p.displayName, FreeTierWords.used(u.requestsToday, u.tokensToday, u.tokensThisMonth, t), t?.sourceUrl.orEmpty(), free.order.indexOf(p.id), true) } +
                tiers.ongoing.map { UiFree("tier-${it.id}", it.name, FreeTierWords.line(it), it.sourceUrl, -1, false) },
            tiers.trial.map { UiFree("trial-${it.id}", it.name, FreeTierWords.line(it), it.sourceUrl, -1, false) },
            c.modelCatalogStore.catalog().lastUpdated.ifBlank { null }?.let { "It was last changed on ${CatalogNews.day(it)}." }, said,
        )
    }.feed(f.scope, ModelsState(emptyList(), null, null, emptyList(), emptyList(), emptyList(), "", emptyList(), false, true, null, emptyList(), false, "", emptyList(), emptyList(), null, null))

    private fun facts(m: CatalogModel, fit: FitVerdict) = when (fit) {
        FitVerdict.FITS -> "${gb(m.sizeBytes)} to download. Fits this device."
        FitVerdict.TIGHT -> "${gb(m.sizeBytes)} to download. A tight fit, so replies may be slow."
        FitVerdict.WONT_FIT -> "${gb(m.sizeBytes)} to download. It needs about ${gb(ModelFit.estimateRequired(m.sizeBytes))} of memory, and there is ${gb(vm.device.totalRamBytes)} here in all."
    }
    private fun download(s: DownloadCenter.State, m: CatalogModel?): UiDownload {
        val total = s.progress.totalBytes.takeIf { it > 0 } ?: m?.sizeBytes ?: 1L; val got = s.progress.downloadedBytes
        return UiDownload(s.request.id, m?.name ?: vm.downloadName(s), (got.toDouble() / total).coerceIn(0.0, 1.0), when {
            s.failed -> "The download stopped: ${s.progress.error}. What arrived is kept."
            s.paused -> "Paused at ${gb(got)} of ${gb(total)}"
            else -> "${gb(got)} of ${gb(total)}. You can leave this screen."
        }, s.running, s.failed)
    }
    internal fun row(s: ModelSpec, chosen: Boolean) = UiModel(s.id, (vm.uiState.value.models.firstOrNull { it.id == s.id }?.displayName ?: s.displayName).removePrefix("☁").trim(), !s.isOnDevice, chosen, c.engineProvider.isRunnable(s), c.engineProvider.unavailableReason(s) ?: if (s.isOnDevice) "On this ${Here.kind}" else "In the cloud")
    internal fun runnable(): List<UiModel> = c.modelRegistry.allSpecs().filter { (it.runtime != Runtime.ECHO_DEV || dev.fonebrew.phone.Phone.standInModel) && c.engineProvider.isRunnable(it) }.map { row(it, it.id == c.sessionStore.activeModelId.value) }
    private fun choices(now: String?): List<UiModel> {
        val specs = c.modelRegistry.allSpecs().map { row(it, it.id == now) }.sortedBy { it.cloud }
        val phone = if (c.chooser.ready()) listOf(UiModel(dev.fonebrew.data.Chooser.MODEL_ID, "Let this ${Here.kind} choose", false, now == dev.fonebrew.data.Chooser.MODEL_ID, true, "A model here picks who answers each message")) else emptyList()
        val free = if (c.freeAllowanceStore.choices.value.on) listOf(UiModel(dev.fonebrew.data.FreeAllowanceStore.MODEL_ID, "Whoever has a free allowance left", true, now == dev.fonebrew.data.FreeAllowanceStore.MODEL_ID, true, c.freeAllowanceStore.pick()?.line ?: FreeAllowance.NOBODY)) else emptyList()
        return phone + specs.filter { it.id != dev.fonebrew.data.FreeAllowanceStore.MODEL_ID } + free
    }

    fun choose(id: String) = vm.switchModel(id)
    /** Gets a model from the shelf, by its id. Nothing is sent but the name of the file. */
    fun get(id: String) { (vm.modelSizes.map { it.model } + catalog).firstOrNull { it.id == id }?.let(vm::downloadModel) }
    fun getFrom(address: String): Boolean {
        val a = address.trim(); if (!a.startsWith("https://") || !a.substringBefore('?').endsWith(".gguf")) return false
        val name = a.substringBefore('?').substringAfterLast('/'); c.downloadCenter.enqueue("url:$name", a, name, c.modelDownloader); return true
    }
    fun pause(id: String) = vm.pauseDownload(id)
    fun resume(id: String) = vm.resumeDownload(id)
    fun cancel(id: String) = vm.cancelDownload(id)
    fun delete(name: String) { c.localModelStore.models.value.firstOrNull { it.name == name }?.let { m -> f.go { c.engineProvider.unloadLocalModel(); c.localModelStore.delete(m) } } }
    /** Takes in a model file picked on this phone. */
    fun bringIn(path: String, name: String) {
        if (!name.endsWith(".gguf")) return f.say("Fonebrew reads models that end in .gguf.")
        f.go { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { java.io.File(path).copyTo(c.localModelStore.fileFor(name.replace('/', '-')), overwrite = true) }; c.localModelStore.refresh() }
    }
    fun newestList() { f.go { val was = c.modelCatalogStore.catalog(); said.value = c.modelCatalogUpdater.update(c.sessionStore.modelCatalogSourceUrl.value).fold({ catalog = ModelCatalogMapper.chatModels(c.modelCatalogStore.catalog(), true); listed.value++; CatalogNews.line(was, it) }, { "Couldn't get a newer list: ${it.message ?: "something went wrong"}." }) } }
    val listAddress: String get() = c.sessionStore.modelCatalogSourceUrl.value

    // Cloud models, with the person's own keys
    val known: List<UiRow> = KnownProvider.entries.map { UiRow(it.name, it.label, it.baseUrl, mark = it.kind.name) }
    val kinds: List<UiRow> = ProviderKind.entries.map { UiRow(it.name, it.label, it.defaultBaseUrl) }
    /** What a provider says it has. [then] gets the list, or why there is none. */
    fun ask(kind: String, address: String, key: String, then: (List<UiRow>, String?) -> Unit) {
        f.go { dev.fonebrew.data.ProviderModels().list(ProviderKind.valueOf(kind), address, key.trim()).fold({ l -> then(l.map { UiRow(it.id, it.name, it.contextWindow?.toString()) }, if (l.isEmpty()) "It listed no models. You can type the name." else null) }, { then(emptyList(), it.message) }) }
    }
    /** An empty [id] adds one. An empty [key] keeps the key there is, as long as the address is the same. Answers what is wrong, or null. */
    fun save(id: String, name: String, kind: String, address: String, model: String, window: Int, sees: Boolean, key: String): String? {
        val had = c.providerStore.byId(id); val url = address.trim().trimEnd('/')
        if (model.isBlank()) return "Name a model."
        if (!url.startsWith("https://") && !url.startsWith("http://")) return "The address starts with https://."
        val keeps = had != null && had.baseUrl.trimEnd('/') == url && had.kind.name == kind && c.providerStore.hasApiKey(id)
        if (key.isBlank() && !keeps) return "It needs your key for this address."
        val new = had?.id ?: c.providerStore.newId()
        c.providerStore.upsert(CloudProvider(new, name.ifBlank { model }.trim(), ProviderKind.valueOf(kind), url, model.trim(), window.coerceAtLeast(1024), sees), key.trim().ifEmpty { null })
        return null
    }
    fun remove(id: String) = c.providerStore.remove(id)
    /** The most tokens a provider may use in a month; empty for no limit. */
    fun setMonthly(id: String, tokens: String) = c.cloudUse.setLimit(id, tokens.filter(Char::isDigit).toLongOrNull()?.takeIf { it > 0 })

    // Letting this phone choose, and free allowances
    fun letPhoneChoose(on: Boolean) = c.chooser.setOn(on)
    fun askFirst(on: Boolean) = c.chooser.setAskFirst(on)
    fun takePart(id: String, on: Boolean) { c.chooser.everyone().firstOrNull { it.modelId == id }?.let { c.chooser.let(it, on) } }
    fun describe(id: String, goodAt: String) { c.chooser.everyone().firstOrNull { it.modelId == id }?.let { c.chooser.describe(it, goodAt) } }
    fun offerFree(on: Boolean) = c.freeAllowanceStore.setOn(on)
    fun toggleFree(id: String) = c.freeAllowanceStore.toggle(id)
    fun freeSooner(id: String) = c.freeAllowanceStore.sooner(id)
    fun newestFree() { f.go { c.freeTierUpdater.update(c.sessionStore.freeTierSourceUrl.value).fold({ listed.value++; f.say("This is the newest list.") }, { f.say("Couldn't get a newer list: ${it.message ?: "something went wrong"}.") }) } }
}
