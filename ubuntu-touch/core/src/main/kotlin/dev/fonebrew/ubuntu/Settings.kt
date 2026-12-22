// SPDX-License-Identifier: GPL-3.0-or-later
// Settings: how it looks, the models here and in the cloud, who answers, Git and other computers, copies.
package dev.fonebrew.ubuntu

import dev.fonebrew.data.ProviderModels
import dev.fonebrew.data.ThemePackAssets
import dev.fonebrew.data.search.semantic.EmbeddingModelCatalog
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.KnownProvider
import dev.fonebrew.domain.cloud.OfferedModel
import dev.fonebrew.domain.cost.CloudUse
import dev.fonebrew.domain.extension.ThemeColors
import dev.fonebrew.domain.ledger.Tier
import dev.fonebrew.domain.remote.HostKey
import dev.fonebrew.domain.remote.RemoteHost
import dev.fonebrew.domain.search.semantic.SemanticIndexState
import dev.fonebrew.service.AtWork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.YearMonth

private val ACCENTS = listOf("#8E7BFF", "#4DA3FF", "#2DD4BF", "#5BD16A", "#F2B53B", "#FF7A66", "#FF7AB6", "#9AA7B8")

internal fun Rooms.settings(wire: Wire) {
    val c = container
    val s = c.sessionStore

    // ---- how it looks
    val packs = ThemePackAssets.load(app.applicationContext).packs
    fun grounds() = packs + c.installedThemes.themes.value
    wire.topic("look") {
        whenAny(s.themeMode, s.accentColor, s.themeColors, c.installedThemes.themes) {
            val of = ThemeColors.decode(s.themeColors.value)
            val mode = if (s.themeMode.value == "LIGHT") "light" else "dark"
            obj(
                "mode" to mode, "dark" to (mode == "dark"), "accent" to s.accentColor.value, "accents" to ACCENTS,
                "ground" to (of?.let { mapOf("ink" to it.background, "raised" to it.surface, "inset" to it.field, "outline" to it.outline, "textHigh" to it.text, "textMid" to it.quiet) } ?: emptyMap<String, String>()),
                "grounds" to listOf(obj("id" to "plain", "name" to "Plain")) + grounds().filter { it.colors != null }.map { obj("id" to it.manifest.id, "name" to it.manifest.name) },
                "groundId" to (grounds().firstOrNull { it.colors?.encode() == s.themeColors.value }?.manifest?.id ?: "plain"),
            )
        }
    }
    wire.op("look.set") { a ->
        if (a.has("mode")) { s.setThemeMode(if (a.text("mode") == "light") "LIGHT" else "DARK"); s.setThemeColors("") }
        if (a.has("accent")) s.setAccentColor(a.text("accent"))
        if (a.has("ground")) grounds().firstOrNull { it.manifest.id == a.text("ground") }?.toApply().let { p ->
            s.setThemeColors(p?.colors.orEmpty())
            if (p != null) { s.setThemeMode(p.mode); s.setAccentColor(p.accent) }
        }
        null
    }

    // ---- what is at work, so the screen stays on for it
    wire.topic("work") {
        whenAny(AtWork.who, c.backgroundJobs.jobs) {
            obj("busy" to AtWork.who.value.isNotEmpty(), "lines" to c.backgroundJobs.jobs.value.filter { it.finishedAt == null }.map { obj("id" to it.id, "text" to it.label, "waiting" to it.waiting) })
        }
    }

    // ---- models on this phone
    // Search by meaning reads everything with a small model of its own, on this phone.
    val small = EmbeddingModelCatalog.entries.first()
    val getsSmall = "embed:${small.id}"
    fun meaning(): String {
        val status = c.semanticSearchService.status.value
        val d = c.downloadCenter.active.value[getsSmall]
        return when {
            !c.semanticSettings.enabled.value -> "Finds what you meant, and not only the words you typed. It needs a small model, ${gb(small.sizeBytes)} to download."
            d != null && d.failed -> "The download stopped: ${d.progress.error}. Turn this off and on to try again."
            d != null -> "Getting its model, ${gb(d.progress.downloadedBytes)} of ${gb(small.sizeBytes)}"
            c.embeddingModelStore.models.value.none { it.name == small.fileName } -> "Its model isn't here yet. Turn this off and on to get it."
            status.loadError != null || status.indexError != null -> "Its model doesn't work on this phone, so search goes by words."
            else -> when (val at = status.index) { is SemanticIndexState.Building -> "Reading your chats, ${at.done} of ${at.total}"; else -> "Everything is read, on this phone." }
        }
    }
    wire.op("search.meaning") { a ->
        if (a.on("on")) {
            c.semanticSettings.setModelFile(small.fileName); c.semanticSettings.setEnabled(true)
            if (c.embeddingModelStore.models.value.none { it.name == small.fileName }) {
                c.embeddingModelStore.expectVerification(small.fileName, small.sha256)
                c.downloadCenter.enqueue(getsSmall, small.url, small.fileName, c.embeddingModelDownloader)
            }
        } else {
            // Off gives its room back too.
            c.semanticSettings.setEnabled(false); c.downloadCenter.cancel(getsSmall)
            withContext(Dispatchers.IO) { c.semanticSearchService.clear(); c.embeddingModelStore.delete(small.fileName) }
        }
        null
    }
    wire.topic("here") {
        whenAny(c.localModelStore.models, s.activeModelId, c.chooser.choices, c.providerStore.providers, c.semanticSettings.enabled, c.semanticSearchService.status, c.downloadCenter.active.map { it[getsSmall] }.distinctUntilChanged(), c.embeddingModelStore.models) {
            val names = c.modelRegistry.allSpecs().associateBy { it.modelPath }
            obj(
                "rows" to c.localModelStore.models.value.map { m ->
                    val spec = names[m.path]
                    obj("id" to (spec?.id ?: "local:${m.name}"), "name" to (chat.uiState.value.models.firstOrNull { it.id == spec?.id }?.displayName ?: spec?.displayName ?: m.name).let(::modelName), "line" to gb(m.sizeBytes), "on" to (spec != null && spec.id == s.activeModelId.value))
                },
                "meaning" to obj("on" to c.semanticSettings.enabled.value, "line" to meaning()),
                "free" to "${gb(app.applicationContext.filesDir.usableSpace)} free",
                "choose" to c.chooser.choices.value.let { ch ->
                    obj("on" to ch.on, "askFirst" to ch.askFirst, "seats" to c.chooser.everyone().map { obj("id" to it.modelId, "name" to it.name, "cloud" to it.cloud, "on" to ch.lets(it), "goodAt" to it.goodAt) })
                },
            )
        }
    }
    wire.op("models.delete") { a ->
        val id = a.must("id")
        val path = c.modelRegistry.byId(id)?.modelPath
        c.localModelStore.models.value.firstOrNull { it.path == path || "local:${it.name}" == id }?.let(c.localModelStore::delete) ?: say("That model isn't on this phone any more.")
    }
    wire.op("models.import") { a ->
        val from = File(a.must("path"))
        withContext(Dispatchers.IO) {
            val head = ByteArray(4).also { b -> runCatching { from.inputStream().use { it.read(b) } }.getOrElse { say("That file couldn't be opened.") } }
            if (String(head, Charsets.ISO_8859_1) != "GGUF") say("That isn't a model file. Fonebrew runs GGUF files.")
            val name = from.name.let { if (it.endsWith(".gguf")) it else "$it.gguf" }
            val to = c.localModelStore.fileFor(name)
            if (to.exists()) say("$name is here already.")
            if (from.length() > to.parentFile.usableSpace) say("There isn't room for it. It needs ${gb(from.length())}.")
            val part = File(to.path + ".part")
            try { from.copyTo(part, overwrite = true); if (!part.renameTo(to)) say("It couldn't be kept.") } finally { part.delete() }
            c.localModelStore.refresh()
            obj("line" to "${modelName(name.removeSuffix(".gguf"))} is ready to use.")
        }
    }
    wire.op("choose.set") { a -> if (a.has("on")) c.chooser.setOn(a.on("on")); if (a.has("askFirst")) c.chooser.setAskFirst(a.on("askFirst")); null }
    wire.op("choose.let") { a -> c.chooser.let(c.chooser.everyone().firstOrNull { it.modelId == a.must("id") } ?: say("That model isn't here any more."), a.on("on")) }
    wire.op("choose.describe") { a -> c.chooser.describe(c.chooser.everyone().firstOrNull { it.modelId == a.must("id") } ?: say("That model isn't here any more."), a.text("goodAt")) }

    // ---- the cloud, with your own keys. A key given before any model is picked waits here, in memory only.
    class Waiting(val key: String, val address: String)
    val waiting = MutableStateFlow<Map<KnownProvider, Waiting>>(emptyMap())
    val offered = HashMap<KnownProvider, List<OfferedModel>>()
    fun known(a: Args) = KnownProvider.entries.firstOrNull { it.name.equals(a.must("id"), ignoreCase = true) } ?: say("Fonebrew doesn't know that provider.")
    fun mine(k: KnownProvider): List<CloudProvider> = c.providerStore.providers.value.filter { KnownProvider.of(it) == k }
    fun keyOf(k: KnownProvider): String? = waiting.value[k]?.key ?: mine(k).firstNotNullOfOrNull { c.providerStore.apiKey(it.id) }
    fun addressOf(k: KnownProvider): String = waiting.value[k]?.address ?: mine(k).firstOrNull()?.baseUrl ?: k.baseUrl
    fun rows(k: KnownProvider): List<JSONObject> {
        val on = mine(k).associateBy { it.model }
        val all = offered[k].orEmpty().ifEmpty { on.values.map { OfferedModel(it.model, it.displayName, it.contextWindow) } }
        return (all + on.values.filter { p -> all.none { it.id == p.model } }.map { OfferedModel(it.model, it.displayName, it.contextWindow) })
            .sortedBy { it.id !in on }.map { m -> obj("id" to m.id, "name" to m.name, "on" to (m.id in on), "line" to (m.contextWindow?.let { "Reads ${number(it.toLong())} tokens at once" } ?: m.id)) }
    }
    fun put(k: KnownProvider, m: OfferedModel) {
        if (mine(k).any { it.model == m.id }) return
        val key = keyOf(k)
        val monthly = mine(k).firstNotNullOfOrNull { c.cloudUse.state.value.limits[it.id] }
        val p = CloudProvider(c.providerStore.newId(), m.name, k.kind, addressOf(k).trimEnd('/'), m.id, m.contextWindow ?: 32_768)
        c.providerStore.upsert(p, key)
        if (monthly != null) c.cloudUse.setLimit(p.id, monthly)
        waiting.value -= k
    }
    wire.topic("cloud") {
        whenAny(c.providerStore.providers, c.cloudUse.state, waiting) {
            val month = YearMonth.now()
            obj("rows" to KnownProvider.entries.map { k ->
                val list = mine(k); val use = c.cloudUse.state.value
                val used = list.sumOf { use.of(it.id, month).total }
                val has = list.isNotEmpty() || k in waiting.value
                obj(
                    "id" to k.name.lowercase(), "name" to k.label, "has" to has,
                    "line" to when { list.isNotEmpty() -> some(list.size, "model"); has -> "Pick its models"; k == KnownProvider.OTHER -> "Any address that speaks OpenAI's way"; else -> "No key yet" },
                    "used" to if (used > 0) "${CloudUse.count(used)} tokens this month" else "", "limit" to (list.firstNotNullOfOrNull { use.limits[it.id] } ?: 0L),
                    "address" to if (k == KnownProvider.OTHER) addressOf(k) else "",
                )
            })
        }
    }
    wire.op("cloud.save") { a ->
        val k = known(a)
        // A model on a computer of your own often wants no key, but every cloud model here has one.
        val key = a.text("key").trim().ifEmpty { keyOf(k).orEmpty() }.ifEmpty { if (k == KnownProvider.OTHER) "none" else "" }
        val address = a.text("address").trim().ifEmpty { addressOf(k) }
        if (address.isEmpty()) say("It needs an address.")
        if (!address.startsWith("https://") && !local(address)) say("An address outside your own network has to start with https, so the key can't be read on the way.")
        val named = a.text("model").trim()
        if (a.text("key").isNotBlank() || a.text("address").isNotBlank() || named.isNotEmpty()) {
            val list = ProviderModels().list(k.kind, address, key)
            list.onSuccess { offered[k] = it }
            // An address without a list of models still works with a model that was named.
            if (list.isFailure && named.isEmpty()) say(list.exceptionOrNull()?.message ?: "It didn't answer.")
            waiting.value += k to Waiting(key, address)
            mine(k).forEach { c.providerStore.upsert(it.copy(baseUrl = address.trimEnd('/')), key.ifEmpty { null }) }
            if (named.isNotEmpty()) put(k, list.getOrNull()?.firstOrNull { it.id == named } ?: OfferedModel(named, named, null))
        }
        if (a.has("limit")) mine(k).forEach { c.cloudUse.setLimit(it.id, a.optLong("limit").takeIf { n -> n > 0 }) }
        if (mine(k).isEmpty()) obj("line" to "The key works. Now pick its models.", "rows" to rows(k)) else obj("line" to "Saved.")
    }
    wire.op("cloud.models") { a ->
        val k = known(a)
        if (offered[k] == null) ProviderModels().list(k.kind, addressOf(k), keyOf(k).orEmpty()).onSuccess { offered[k] = it }.onFailure { if (mine(k).isEmpty()) say(it.message ?: "It didn't answer.") }
        obj("rows" to rows(k))
    }
    wire.op("cloud.pick") { a ->
        val k = known(a); val id = a.must("model")
        if (a.on("on")) put(k, offered[k]?.firstOrNull { it.id == id } ?: OfferedModel(id, id, null))
        else mine(k).firstOrNull { it.model == id }?.let { p ->
            // The last one takes the key with it, so the key goes back to waiting.
            if (mine(k).size == 1) keyOf(k)?.let { waiting.value += k to Waiting(it, addressOf(k)) }
            c.providerStore.remove(p.id)
        }
        obj("rows" to rows(k))
    }
    wire.op("cloud.forget") { a -> val k = known(a); waiting.value -= k; offered.remove(k); mine(k).forEach { c.providerStore.remove(it.id) } }

    // ---- Git, and other computers
    val who = MutableStateFlow(0)
    wire.topic("git") {
        whenAny(c.gitAccessStore.logins, c.gitAccessStore.keys, c.remoteHostStore.hosts, c.gitAccessStore.pendingTrust, who) {
            val me = c.gitAccessStore.identity()
            obj(
                "name" to (me?.name ?: ""), "email" to (me?.email ?: ""),
                "logins" to c.gitAccessStore.logins.value.map { obj("host" to it.host, "name" to it.username) },
                "keys" to c.gitAccessStore.keys.value.map { obj("id" to it.id, "name" to it.label) },
                "hosts" to c.remoteHostStore.hosts.value.map { obj("id" to it.alias, "name" to it.alias, "line" to "${it.username} at ${it.hostname}") },
            )
        }
    }
    wire.op("git.who") { a -> c.gitAccessStore.setIdentity(a.must("name"), a.must("email")); who.value++; null }
    wire.op("git.login") { a -> try { c.gitAccessStore.saveLogin(a.must("host"), a.text("name").ifBlank { "git" }, a.must("token")) } catch (e: IllegalArgumentException) { say("The site should be a bare name, like github.com.") } }
    wire.op("git.forget") { a -> c.gitAccessStore.removeLogin(a.must("host")) }

    class Met(val host: RemoteHost, val key: HostKey, val password: String)
    val met = HashMap<String, Met>()
    wire.op("hosts.add") { a ->
        val address = a.must("address").trim()
        val host = RemoteHost(c.remoteHostStore.newAlias(address.substringBefore('.')), address, a.optInt("port", 22), a.must("user").trim())
        val t = c.newSshTransport()
        val key = try { t.connect(host) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { say("Nothing answered at $address. Check the address, and that this phone is on the same network.") } finally { runCatching { t.close() } }
        met[host.alias] = Met(host, key, a.text("password"))
        obj("id" to host.alias, "fingerprint" to key.fingerprint)
    }
    wire.op("hosts.trust") { a ->
        val m = met.remove(a.must("id")) ?: say("Look at it once more first.")
        c.remoteHostStore.pin(m.host.endpoint, m.key)
        c.remoteHostStore.upsert(m.host)
        if (m.password.isNotEmpty()) c.remoteHostStore.setHostSecret(m.host.alias, m.password, isKey = false)
        null
    }
    wire.op("hosts.forget") { a ->
        val id = a.must("id")
        c.remoteHostStore.hosts.value.firstOrNull { it.alias == id }?.let { c.remoteHostStore.unpin(it.endpoint) }
        c.remoteHostStore.remove(id)
    }

    // ---- what was used, and one file with everything
    val entries = c.ledgerStore.entries().stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    wire.topic("me") {
        whenAny(entries, c.copyOfEverything.note, c.copyOfEverything.busy, c.providerStore.providers) {
            val list = entries.value
            fun sum(of: List<dev.fonebrew.domain.ledger.LedgerEntry>) = of.sumOf { it.inputTokens + it.outputTokens }
            val (cloud, here) = list.partition { it.tier == Tier.CLOUD }
            val by = cloud.groupBy { e -> c.providerStore.byId(e.provider)?.let { KnownProvider.of(it).label } ?: "A provider you removed" }
            obj(
                "tokens" to "${number(sum(list))} tokens",
                "rows" to listOf("On this phone" to here).plus(by.toList()).filter { sum(it.second) > 0 }.map { (n, l) -> obj("name" to n, "value" to number(sum(l))) },
                "copies" to obj("line" to (c.copyOfEverything.note.value ?: "Chats, loops, to-dos, documents and pictures in one file. Keys stay out of it."), "busy" to c.copyOfEverything.busy.value),
            )
        }
    }
    wire.op("copy.save") {
        val to = File(File(app.applicationContext.cacheDir, "out").apply { mkdirs() }, "Fonebrew copy ${java.time.LocalDate.now()}.zip")
        if (!c.copyOfEverything.saveQuietly { to.outputStream() }) say("A copy is being made already.")
        obj("path" to to.path)
    }
    wire.op("copy.bringBack") { a ->
        val from = File(a.must("path"))
        if (c.copyOfEverything.busy.value) say("Wait until the copy is done.")
        c.copyOfEverything.bringBack { from.inputStream() }
        c.copyOfEverything.busy.first { !it }
        obj("line" to c.copyOfEverything.note.value)
    }

    wire.topic("about") {
        whenAny(MutableStateFlow(0)) {
            obj(
                "version" to (c.appVersion ?: ""),
                "lines" to listOf(
                    "Licence" to "GPL-3.0-or-later. The code is on GitHub, at mbaliga/Android-IDE-core.",
                    "What leaves this phone" to "Nothing, until you use a cloud model, a Git site, another computer or a download. There is no tracking and no account.",
                    "Keys" to "In this app's own folder, written so that only this app can read them.",
                    "Not here yet" to "Talking, reading words in pictures, and making pictures or videos. The Android app has them.",
                ).map { (n, v) -> obj("name" to n, "value" to v) },
                "libraries" to LIBRARIES.map { (n, l) -> obj("name" to n, "licence" to l) },
            )
        }
    }
}

/** Your own computer on your own network may answer without https. */
private fun local(address: String): Boolean {
    val host = runCatching { java.net.URI(address).host }.getOrNull() ?: return false
    return host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") ||
        Regex("(127|10)(\\.\\d{1,3}){3}|192\\.168(\\.\\d{1,3}){2}|172\\.(1[6-9]|2\\d|3[01])(\\.\\d{1,3}){2}").matches(host)
}

private val LIBRARIES = listOf(
    "Qt" to "LGPL-3.0", "llama.cpp" to "MIT", "OpenJDK" to "GPL-2.0 with Classpath exception", "Kotlin and kotlinx.coroutines" to "Apache-2.0", "AndroidX Room and SQLite" to "Apache-2.0",
    "SQLDelight" to "Apache-2.0", "OkHttp" to "Apache-2.0", "sshj" to "Apache-2.0", "Bouncy Castle" to "MIT", "JSON-java" to "Public domain", "PDFBox" to "Apache-2.0",
    "Plus Jakarta Sans" to "OFL-1.1", "BusyBox" to "GPL-2.0",
)
