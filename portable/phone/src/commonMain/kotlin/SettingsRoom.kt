// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.portable.Here
import dev.fonebrew.domain.backup.CopyEvery
import dev.fonebrew.domain.backup.CopySchedule
import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitLookupApi
import dev.fonebrew.domain.git.RepoAddress
import dev.fonebrew.domain.git.title
import dev.fonebrew.domain.ledger.LedgerEntry
import dev.fonebrew.domain.sync.GitSyncWords
import dev.fonebrew.domain.sync.TreeZip
import dev.fonebrew.ui.state.MyselfPresenter
import dev.fonebrew.domain.state.UiState
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

class UiHost(val id: String, val name: String, val detail: String, val ready: Boolean, val hasBuilds: Boolean, val status: String?, val every: String, val byItself: String?)
class UiUse(val id: String, val title: String, val whenText: String, val to: String, val carries: String, val heading: String)
class UiMe(val none: Boolean, val stayed: Double, val stayedLine: String, val facts: List<UiRow>, val models: List<UiRow>, val connected: List<UiRow>)

class SettingsState(
    val look: String, val accent: String, val sounds: Boolean, val costs: Boolean, val confidence: Boolean, val notices: Boolean, val tidies: Boolean, val watchChat: Boolean, val firstTime: Boolean, val mapSeen: Boolean,
    val currency: String, val hosts: List<UiHost>, val identityName: String, val identityEmail: String, val logins: List<UiRow>, val copying: String?, val busy: Boolean, val me: UiMe,
)

class SettingsRoom internal constructor(private val f: Fonebrew) {
    private val c = f.container; private val s = c.sessionStore
    private val own = f.context.getSharedPreferences("iphone", 0)
    private val sounds = MutableStateFlow(own.getBoolean("sounds", true)); private val changed = MutableStateFlow(0)
    private val status = MutableStateFlow<Map<String, String>>(emptyMap())
    private class Look(val look: String, val accent: String, val sounds: Boolean, val costs: Boolean, val confidence: Boolean)
    private class Ways(val notices: Boolean, val done: Boolean, val map: Boolean, val observer: Boolean, val tidies: Boolean)
    private class Places(val hosts: List<GitHost>, val status: Map<String, String>, val kept: dev.fonebrew.domain.backup.CopiesKept, val logins: List<UiRow>)
    private val look = combine(s.themeMode, s.accentColor, sounds, s.perTurnCostInChat, s.entropyColoring) { a, b, d, e, g -> Look(a, b, d, e, g) }
    private val ways = combine(s.finishedNotices, s.onboardingDone, s.spatialMapSeen, s.observerEnabled, c.organiser.store.state) { a, b, d, e, g -> Ways(a, b, d, e, g.on) }
    private val places = combine(c.gitHostStore.hosts, status, c.gitCopiesByItself.kept, c.gitAccessStore.logins, changed) { a, b, d, e, _ -> Places(a, b, d, e.map { UiRow(it.host, it.host, it.username) }) }
    private val copies = combine(c.copyOfEverything.note, c.copyOfEverything.busy, c.pricingStore.currencyCode) { a, b, d -> Triple(a, b, d) }

    val state: Feed<SettingsState> = combine(look, ways, places, copies, c.ledgerStore.entries()) { l, w, p, (note, busy, currency), entries -> shown(l, w, p, note, busy, currency, entries) }
        .feed(f.scope, shown(Look(s.themeMode.value, s.accentColor.value, sounds.value, s.perTurnCostInChat.value, s.entropyColoring.value), Ways(s.finishedNotices.value, s.onboardingDone.value, s.spatialMapSeen.value, s.observerEnabled.value, true), Places(emptyList(), emptyMap(), c.gitCopiesByItself.kept.value, emptyList()), null, false, "USD", emptyList()))

    private fun shown(l: Look, w: Ways, p: Places, note: String?, busy: Boolean, currency: String, entries: List<LedgerEntry>): SettingsState {
        val who = c.gitAccessStore.identity()
        return SettingsState(
            l.look, l.accent, l.sounds, l.costs, l.confidence, w.notices, w.tidies, w.observer, !w.done, w.map, currency,
            p.hosts.map { h -> val mine = p.kept.folder == h.id
                UiHost(h.id, h.displayName, h.kind.label + ", " + (if (h.kind == GitHostKind.PLAIN) h.branch else "${h.owner}/${h.repo}") + if (c.gitHostStore.canSignIn(h)) "" else ", needs a token", c.gitHostStore.canSignIn(h), h.kind.hasBuilds, p.status[h.id], if (mine) p.kept.every?.name.orEmpty() else "", if (mine) CopySchedule.line(p.kept, java.time.ZoneId.systemDefault()) else null)
            },
            who?.name.orEmpty(), who?.email.orEmpty(), p.logins, note, busy, me(entries, p.hosts),
        )
    }

    private fun me(entries: List<LedgerEntry>, hosts: List<GitHost>): UiMe {
        val v = (MyselfPresenter.present(entries) as? UiState.Ready)?.value; val locale = Locale.getDefault()
        val connected = c.providerStore.providers.value.map { UiRow(it.id, it.displayName, "Cloud, chat") } + hosts.map { UiRow(it.id, it.title, "Git host") }
        if (v == null) return UiMe(true, 1.0, "Once you've chatted, this shows how much of it stayed on this device.", emptyList(), emptyList(), connected)
        val part = v.provenanceSplit.sovereigntyRatio
        return UiMe(false, part, "${LocaleFormat.percent(part, locale)} of what you said and read stayed on this device.",
            listOf(UiRow("in", "Read", LocaleFormat.tokens(v.totals.inputTokens, locale) + " tokens"), UiRow("out", "Written", LocaleFormat.tokens(v.totals.outputTokens, locale) + " tokens"), UiRow("cost", "Cost", f.money(v.totals.estCostMinor))),
            v.byModel.entries.sortedByDescending { it.value.totalTokens }.map { (id, m) -> UiRow(id, c.modelRegistry.byId(id)?.displayName?.removePrefix("☁")?.trim() ?: id.substringAfter(':'), LocaleFormat.tokens(m.totalTokens, locale) + " tokens", mark = if (m.provenance == dev.fonebrew.domain.ledger.Provenance.LOCAL) "phone" else "cloud") }, connected)
    }

    // Look and ways
    /** "dark", "light" or "system". */
    fun setLook(mode: String) = s.setThemeMode(mode)
    fun setSounds(on: Boolean) { own.edit().putBoolean("sounds", on).apply(); sounds.value = on }
    fun showCosts(on: Boolean) = s.setPerTurnCostInChat(on)
    fun showConfidence(on: Boolean) = s.setEntropyColoring(on)
    fun notices(on: Boolean) = s.setFinishedNotices(on)
    fun tidy(on: Boolean) { c.organiser.store.setOn(on); c.organiser.schedule(f.context) }
    fun watchChat(on: Boolean) = s.setObserverEnabled(on)
    fun seen() = s.setOnboardingDone()
    fun mapSeen() = s.setSpatialMapSeen(true)
    fun setCurrency(code: String) { if (code.trim().length == 3) c.pricingStore.setCurrencyCode(code.trim().uppercase()) }

    // Prices, for limits and the cost line
    fun price(providerId: String): UiRow? = c.providerStore.byId(providerId)?.let { p -> val id = "${p.kind.name.lowercase()}:${p.model}"; val r = c.pricingStore.book.value; UiRow(id, p.model, if (r.isExplicit(id)) null else "No price set") }

    // What leaves this phone
    val uses: List<UiUse> = dev.fonebrew.domain.privacy.NetworkUses.inThisBuild(watch = false, geminiNano = false).filter { it.id !in ANDROID_ONLY }.map { UiUse(it.id, it.title, it.starts, it.to, it.carries, it.reach.heading) } +
        UiUse("ios-speech", "Speech in and out", "You dictate, talk, or have a reply read aloud.", "iOS itself, on this device. Fonebrew asks for on-device speech and does without when a language has none.", "Your voice, which never leaves the device.", "Stays on this ${Here.kind}")
    val promise: String get() = dev.fonebrew.domain.privacy.NetworkUses.PROMISE

    // Git hosts
    val hostKinds: List<UiRow> = GitHostKind.entries.map { UiRow(it.name, it.label, if (it.needsBaseUrl) "address" else null, on = it == GitHostKind.BITBUCKET || it == GitHostKind.PLAIN) }
    private var who: GitLookupApi.UserInfo? = null
    /** Looks up what a token can reach. [then] gets the repositories, or why not. */
    fun repositories(kind: String, address: String, token: String, then: (List<UiRow>, String?) -> Unit) {
        val k = GitHostKind.valueOf(kind)
        f.go {
            try {
                val t = c.gitTransport; val me = t.execute(GitLookupApi.whoAmI(k, address.trim(), token.trim()))
                if (me.code !in 200..299) return@go then(emptyList(), if (me.code == 401) "${k.label} didn't accept that token." else "${k.label} answered ${me.code}.")
                who = GitLookupApi.parseUser(me.body, k)
                val r = t.execute(GitLookupApi.listRepos(k, address.trim(), token.trim()))
                if (r.code !in 200..299) return@go then(emptyList(), "${k.label} answered ${r.code}.")
                then(GitLookupApi.parseRepos(r.body, k).map { UiRow(it.fullName, it.fullName, if (it.isPrivate) "Private" else "Public", mark = it.defaultBranch) }, null)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { then(emptyList(), "Couldn't reach it. Check the connection and the address.") }
        }
    }
    fun connect(kind: String, address: String, token: String, repo: String, branch: String) {
        val me = who; val owner = repo.substringBeforeLast('/'); val name = repo.substringAfterLast('/')
        c.gitHostStore.upsert(GitHost(c.gitHostStore.newId(), repo, GitHostKind.valueOf(kind), address.trim(), owner, name, branch.ifBlank { "main" }, me?.name?.ifBlank { me.login }.orEmpty(), me?.email.orEmpty()), token.trim())
        if (c.gitAccessStore.identity() == null && me != null && me.email.isNotBlank()) c.gitAccessStore.setIdentity(me.name.ifBlank { me.login }, me.email)
        changed.value++
    }
    /** Bitbucket and plain addresses name one repository, so Git itself is asked. [then] gets what is wrong, or null. */
    fun connectAddress(kind: String, address: String, user: String, token: String, then: (String?) -> Unit) {
        val k = GitHostKind.valueOf(kind); val named = if (k == GitHostKind.BITBUCKET) RepoAddress.bitbucket(address) else null
        val name = if (k == GitHostKind.PLAIN) RepoAddress.plainName(address) else named?.let { "${it.owner}/${it.repo}" }
        if (name == null || (k == GitHostKind.PLAIN && !address.trim().startsWith("https://"))) return then(if (k == GitHostKind.BITBUCKET) "Use the repository's address, like bitbucket.org/you/notes." else "Use an address that starts with https://, like https://example.org/you/notes.git.")
        val host = GitHost(c.gitHostStore.newId(), name, k, if (k == GitHostKind.PLAIN) address.trim() else "", named?.owner ?: user.trim(), named?.repo ?: name, "main", user.trim(), "")
        f.go { kept { c.gitMirrors.look(host, token.trim()) }.fold({ found ->
            val branch = found.head?.removePrefix("refs/heads/") ?: found.refs.map { it.name.removePrefix("refs/heads/") }.let { all -> all.firstOrNull { it == "main" || it == "master" } ?: all.firstOrNull { "/" !in it && it != "HEAD" } }
            c.gitHostStore.upsert(host.copy(branch = branch ?: "main"), token.trim()); then(null) }, { then(it.message ?: "It couldn't be reached.") }) }
    }
    private fun host(id: String, body: suspend (GitHost, String) -> String) {
        val h = c.gitHostStore.hosts.value.firstOrNull { it.id == id } ?: return
        if (!c.gitHostStore.canSignIn(h)) return say(id, "Add a token first.")
        c.syncScope.launchIn { say(id, body(h, c.gitHostStore.token(id).orEmpty())) }
    }
    private fun kotlinx.coroutines.CoroutineScope.launchIn(body: suspend () -> Unit) { f.go { body() } }
    private fun say(id: String, line: String) { status.value = status.value + (id to line) }
    fun check(id: String) { say(id, "Checking"); host(id) { h, t -> (if (h.kind.usesGitForFiles) kept { c.gitMirrors.look(h, t) } else c.gitTransport.testConnection(h, t)).fold({ "Connected." }, { "Couldn't connect: ${it.message}" }) } }
    fun saveThere(id: String) { say(id, "Saving your chats and loops there"); host(id) { h, t -> c.gitBackup.backUp(h, t) { n -> say(id, "Saving, $n messages so far") }.fold({ sent -> c.loopSyncRepo.push(h to t).fold({ GitSyncWords.sent(sent, it) }, { "Your chats are saved. The loops didn't go: ${it.message}" }) }, { GitSyncWords.stopped(it) }) } }
    fun bringFrom(id: String) { say(id, "Looking at what is there"); host(id) { h, t -> c.gitBackup.pull(h, t) { n, of -> say(id, "Bringing them here, $n of $of") }.fold({ got -> c.loopSyncRepo.pull(h to t).fold({ GitSyncWords.received(got, it) }, { GitSyncWords.received(got, 0) + " The loops didn't come: ${it.message}" }) }, { GitSyncWords.stopped(it) }) } }
    /** "", "DAY" or "WEEK". */
    fun saveByItself(id: String, every: String) { c.gitHostStore.hosts.value.firstOrNull { it.id == id }?.let { c.gitCopiesByItself.set(it.id, it.displayName, CopyEvery.entries.firstOrNull { e -> e.name == every }) } }
    fun removeHost(id: String) { c.gitHostStore.remove(id); c.gitCopiesByItself.hostGone(id); f.go { c.gitMirrors.remove(id) } }
    fun setIdentity(name: String, email: String) { c.gitAccessStore.setIdentity(name.trim(), email.trim()); changed.value++ }
    fun saveLogin(host: String, user: String, secret: String) { if (host.isNotBlank() && secret.isNotBlank()) c.gitAccessStore.saveLogin(host.trim().removePrefix("https://").substringBefore('/'), user, secret) }
    fun removeLogin(host: String) = c.gitAccessStore.removeLogin(host)

    // Copies
    /** Writes one file with everything in it, without any key, and gives its path to share or save. */
    fun saveCopy(then: (String) -> Unit) { f.go { val out = File(f.context.cacheDir, "Fonebrew ${java.time.LocalDate.now()}.zip"); if (c.copyOfEverything.saveQuietly { out.outputStream() }) then(out.absolutePath) else f.say("That copy couldn't be saved.") } }
    fun bringBack(path: String) = c.copyOfEverything.bringBack { File(path).inputStream() }
    fun saveChats(then: (String) -> Unit) { f.go { val out = File(f.context.cacheDir, "fonebrew-chats.zip"); out.outputStream().use { TreeZip.write(c.nodePages, it) { } }; then(out.absolutePath) } }

    private companion object { val ANDROID_ONLY = setOf("ssh", "kindle", "watch", "commands", "phone-speech", "gemini-nano", "drawn-pages") }
}
