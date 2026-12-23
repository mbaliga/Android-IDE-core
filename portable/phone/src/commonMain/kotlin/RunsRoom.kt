// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.domain.format.LocaleFormat
import dev.fonebrew.domain.record.Place
import dev.fonebrew.domain.record.RunFormat
import dev.fonebrew.domain.record.RunKind
import dev.fonebrew.domain.record.RunRecordView
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow

class UiRecord(val id: String, val title: String, val facts: List<UiRow>, val lines: List<UiRecordLine>, val problem: String?, val hasWords: Boolean)
class UiRecordLine(val id: Int, val title: String, val detail: String?, val more: String?, val place: String)
class RunsState(val runs: List<UiRow>, val loaded: Boolean)

/** What ran, and where: each run of a loop or the agent, kept in an open file. */
class RunsRoom internal constructor(private val f: Fonebrew) {
    private val r = f.container.runRecords
    val state: Feed<RunsState> = combine(r.runs, MutableStateFlow(0)) { runs, _ ->
        RunsState(runs.orEmpty().map { x -> UiRow(x.id, x.title, listOfNotNull(
            x.importedFrom?.substringBefore(" session") ?: x.kind?.label, when (x.reason) { "stopped" -> "stopped"; "limit" -> "reached a limit"; "error" -> "failed"; null -> "didn't finish"; else -> null },
            x.inCloud?.takeIf { it > 0 }?.let { if (it == x.turns) "in the cloud" else "partly in the cloud" }, ago(x.startedAt)).joinToString("  ·  "), mark = when { x.importedFrom != null -> "in"; x.kind == RunKind.LOOP -> "loop"; x.kind == RunKind.AGENT -> "agent"; else -> "chat" }) }, runs != null)
    }.feed(f.scope, RunsState(emptyList(), false))
    fun refresh() { f.go { r.refresh() } }
    fun open(id: String, then: (UiRecord) -> Unit) {
        f.go {
            val rec = r.open(id) ?: return@go f.say("That record is gone.")
            val v = RunRecordView(money = { minor, cur -> LocaleFormat.currencyMinor(minor, cur ?: f.container.pricingStore.currencyCode.value, Locale.getDefault()) })
            then(UiRecord(id, r.runs.value?.firstOrNull { it.id == id }?.title ?: "Run", v.facts(rec).map { UiRow(it.first, it.first, it.second) }, v.lines(rec).mapIndexed { i, l -> UiRecordLine(i, l.title, l.detail, l.more?.takeIf { m -> m.isNotBlank() && m.trim() != l.detail?.trim() }, when (l.place) { Place.DEVICE -> "phone"; Place.CLOUD -> "cloud"; else -> "" }) }, rec.problem, !rec.contentsLeftOut))
        }
    }
    fun save(id: String, withWords: Boolean, then: (String) -> Unit) { f.go { val out = File(f.context.cacheDir, "fonebrew-run-${id.take(8)}${RunFormat.EXTENSION}"); out.outputStream().use { r.save(id, withWords, it) }; then(out.absolutePath) } }
    fun delete(id: String) { f.go { r.delete(id) } }
    /** Brings in a session from Claude Code, Codex or another Fonebrew. */
    fun bringIn(path: String, then: (String) -> Unit) { f.go { val got = r.import(File(path).inputStream()); if (got.unreadable > 0) f.say("${got.unreadable} lines of that file couldn't be read, so they aren't here."); then(got.id) } }
    fun carryOn(id: String, then: () -> Unit) { f.go { val root = f.container.chatRecords.carryOn(id); if (root == null) f.say("There are no words in this one to carry on from.") else { f.chat.open(root); then() } } }
}
