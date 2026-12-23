// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.iphone

import dev.fonebrew.portable.Here
import androidx.compose.runtime.Snapshots
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopEvery
import dev.fonebrew.domain.loop.LoopImportOutcome
import dev.fonebrew.domain.loop.LoopImportPresenter
import dev.fonebrew.domain.loop.LoopPackageCodec
import dev.fonebrew.domain.loop.LoopParams
import dev.fonebrew.domain.loop.LoopProvenance
import dev.fonebrew.domain.loop.LoopSchedule
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.domain.loop.LoopTemplateCatalog
import dev.fonebrew.domain.loop.LoopTiming
import dev.fonebrew.domain.loop.LoopTrial
import dev.fonebrew.domain.loop.RunConfirmation
import dev.fonebrew.domain.loop.RunConfirmationPresenter
import dev.fonebrew.domain.loop.RunPlan
import dev.fonebrew.domain.loop.RunSummaryPresenter
import dev.fonebrew.domain.loop.ToolSideEffect
import dev.fonebrew.domain.loop.TrialModel
import dev.fonebrew.ui.loops.LoopAsk
import dev.fonebrew.ui.loops.LoopDraft
import dev.fonebrew.ui.loops.LoopEdge
import dev.fonebrew.ui.loops.LoopNode
import dev.fonebrew.ui.loops.LoopQuestion
import dev.fonebrew.ui.loops.LoopWords
import dev.fonebrew.ui.loops.RunLiveFormat
import dev.fonebrew.ui.loops.blankDraft
import dev.fonebrew.ui.loops.isEvent
import dev.fonebrew.ui.loops.isTool
import dev.fonebrew.ui.loops.toBpmnGraph
import dev.fonebrew.ui.loops.toDraft
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

class UiLoop(val id: String, val name: String, val detail: String, val running: Boolean, val timing: String?)
/** The loop at work, or the last one that was. */
class UiRun(val loopId: String?, val name: String, val running: Boolean, val header: String, val steps: List<UiRunStep>, val question: UiRunQuestion?, val ended: String?, val summary: List<String>, val error: String?, val note: String?, val answer: List<UiBlock>, val used: Double?)
class UiRunStep(val id: String, val name: String, val state: String, val facts: String, val text: String, val depth: Int)
class UiRunQuestion(val title: String, val detail: String, val yes: String, val no: String, val whole: String?)
class LoopsState(val loops: List<UiLoop>, val run: UiRun?, val canMake: Boolean, val hosts: Boolean, val syncing: String?)

/** What has to be filled in and agreed before a loop starts. */
class UiRunSheet(val loopId: String, val name: String, val blanks: List<UiRow>, val headline: String, val tools: List<String>, val hosts: List<String>, val warnings: List<String>, val needsYes: Boolean, val blocked: Boolean, val cloud: String?, val limit: String, val noLimit: Boolean, val currency: String, val priced: Boolean, val judge: Boolean)
class UiTrial(val worst: String, val steps: List<UiRow>, val ended: String?)

/** One step on the page where a loop is changed. [kind] is "start", "end", "step", "choice" or "tool". */
class UiStep(val id: String, val kind: String, val name: String, val told: String, val modelId: String?, val model: String, val ways: List<UiWayOut>)
class UiWayOut(val id: String, val label: String, val toId: String, val toName: String, val back: Boolean)
class EditState(val loopId: String?, val name: String, val objective: String, val steps: List<UiStep>, val loose: List<UiStep>, val changed: Boolean, val canUndo: Boolean)

class UiImport(val name: String, val signedBy: String, val reaches: List<String>, val steps: List<String>, val problem: String?)
class UiTiming(val every: String, val day: Int, val time: String, val limit: String, val on: Boolean, val line: String, val state: String)

class LoopsRoom internal constructor(private val f: Fonebrew) {
    private val c = f.container; private val store = c.loopStore; private val work = c.loopRun
    private val syncing = MutableStateFlow<String?>(null)
    private val tick = Snapshots.changes

    val templates: List<UiRow> = LoopTemplateCatalog.ALL.map { UiRow(it.assetName, it.displayName, it.description) }
    val everyChoices: List<UiRow> = LoopEvery.entries.map { UiRow(it.name, it.label, null) }

    val state: Feed<LoopsState> = combine(store.loops, tick, c.localModelStore.models, c.gitHostStore.hosts, combine(syncing, c.loopsByThemselves.kept) { a, b -> a to b }) { loops, _, _, hosts, (sync, kept) ->
        LoopsState(
            loops.map { l ->
                val timing = kept.firstOrNull { it.loopId == l.id && it.on }?.let(LoopSchedule::line)
                val mine = work.owner == l.id && work.running
                UiLoop(l.id, l.name.ifBlank { "Untitled loop" }, if (mine) (if (work.question != null) "Waiting for you" else "Running now") else listOfNotNull(detail(l), timing).joinToString("  ·  "), mine, timing)
            },
            run(), c.loopRunner.models().isNotEmpty(), hosts.isNotEmpty(), sync,
        )
    }.feed(f.scope, LoopsState(emptyList(), null, false, false, null))

    private fun detail(l: Loop) = when { l.state == LoopState.RETIRED -> "Retired, ${ago(l.updatedAt)}"; l.lastRunAt != null -> "Last run ${ago(l.lastRunAt!!)}"; else -> "Not run yet" }

    private fun run(): UiRun? {
        if (work.owner == null) return null
        val now = System.currentTimeMillis(); val v = work.view; val r = work.result
        val graph = work.owner?.let(store::get)?.let(::graphOf) ?: editing?.let { toBpmnGraph("x", "", it.now.nodes, it.now.edges) }
        val steps = v.tree().filter { it.agent.id != "run" }.map { row ->
            val a = row.agent
            UiRunStep(a.id, a.nodeId?.let { graph?.node(it)?.name?.ifBlank { null } } ?: a.label, RunLiveFormat.word(a.status), RunLiveFormat.agentMeta(a, now), a.error ?: if (a.status.name == "RUNNING") RunLiveFormat.tail(a.text) else a.text, (row.depth - 1).coerceAtLeast(0))
        }
        val b = work.budget
        val used = b?.let { x -> x.maxSteps?.takeIf { it > 0 }?.let { work.steps.size.toDouble() / it } ?: x.maxTokensTotal?.takeIf { it > 0 }?.let { m -> work.steps.sumOf { (it.tokensIn ?: 0L) + (it.tokensOut ?: 0L) }.toDouble() / m } }
        return UiRun(
            work.owner, work.name.ifBlank { "Untitled loop" }, work.running, RunLiveFormat.header(v, now), steps, work.question?.let(::question),
            r?.let { LoopWords.ended(it.stoppedBecause) }, r?.let { RunSummaryPresenter.lines(it, b, formatMoney = f::money, nameOf = { id -> graph?.node(id)?.name?.ifBlank { null } ?: "a choice" }) }.orEmpty(),
            work.error, work.note, r?.finalOutput?.let(Blocks::of).orEmpty(), used?.coerceIn(0.0, 1.0),
        )
    }
    private fun question(q: LoopQuestion): UiRunQuestion = when (q) {
        is LoopQuestion.Course -> UiRunQuestion(q.sign.kind.label, q.sign.detail, "Let it go on", "Stop here", null)
        is LoopQuestion.Step -> UiRunQuestion(
            q.use.nodeName, when (q.use.sideEffect) {
                ToolSideEffect.NETWORK -> "It wants to reach ${q.use.hosts.joinToString(", ")}."
                ToolSideEffect.EXECUTE -> "It wants to run this command. A yes is for this one only."
                ToolSideEffect.READ_LOCAL -> "It wants to look through your chats and notes, ${q.use.argsSummary}"
            }, "Allow", "Stop here", q.use.detail,
        )
    }
    fun answer(yes: Boolean) = work.answer(yes)
    fun stop() = work.stop()
    fun clearRun() { if (!work.running) work.clear() }

    private fun graphOf(l: Loop): BpmnGraph? = l.bpmnXml?.let { runCatching { BpmnArchive.read(it) }.getOrNull() }
    private fun objectiveOf(g: BpmnGraph) = g.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext?.get("objective").orEmpty()

    // The library
    fun duplicate(id: String) { store.duplicate(id) }
    fun delete(id: String) { c.loopsByThemselves.remove(id); store.delete(id) }
    fun fromTemplate(asset: String, then: (String) -> Unit) = take(then, "a template") { dev.fonebrew.data.LoopTemplateAssets(f.context).read(asset) }
    /** The model a step asks for when it is here, else one on this phone, else the one that chats, else the name as it came. */
    private fun modelFor(asked: String?): String {
        val can = f.models.runnable()
        return (can.firstOrNull { it.id == asked } ?: can.firstOrNull { !it.cloud } ?: can.firstOrNull { it.chosen } ?: can.firstOrNull())?.id ?: asked ?: "none"
    }
    private fun take(then: (String) -> Unit, from: String, bytes: () -> ByteArray) {
        f.go {
            val chosen = HashMap<String, String>()
            when (val r = LoopImportPresenter().run(packageBytes = bytes(), sourceDescription = from, chooseModelBinding = { slot -> modelFor(slot.requestedModelId).also { id -> slot.nodeIds.forEach { n -> chosen[n] = id } } }, decideAuthority = { p -> dev.fonebrew.domain.loop.AuthorityDecision(p.capabilityItems.map { it.request.capabilityId }.toSet(), simulationGapAcknowledged = true) }, check = dev.fonebrew.data.loop.Ed25519)) {
                is LoopImportOutcome.Installed -> {
                    val now = System.currentTimeMillis(); val start = r.graph.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }
                    val g = r.graph.copy(nodes = r.graph.nodes.map { n -> if (n.id == start?.id) n.copy(ext = n.ext + r.importProvenanceExt + ("objective" to r.objective)) else n }.map { n -> chosen[n.id]?.let { n.copy(ext = n.ext + ("model" to it)) } ?: n })
                    val loop = Loop(UUID.randomUUID().toString(), r.graph.name.ifBlank { templates.firstOrNull { it.id == from }?.title ?: "Untitled loop" }, BpmnArchive.write(g), createdAt = now, updatedAt = now)
                    store.save(loop); then(loop.id)
                }
                is LoopImportOutcome.Rejected -> f.say(LoopWords.refused(r.reason))
                is LoopImportOutcome.Cancelled -> Unit
            }
        }
    }
    /** What a loop file holds and what it can reach, before any of it is kept. */
    fun look(path: String): UiImport = try {
        val bytes = File(path).readBytes(); val d = LoopPackageCodec.decode(bytes); val scan = LoopPackageCodec.scan(bytes)
        val plan = RunPlan.of(d.graph, dev.fonebrew.domain.loop.LoopTools.describeOnly, emptyMap())
        val sig = d.signature(dev.fonebrew.data.loop.Ed25519)
        UiImport(
            d.graph.name.ifBlank { File(path).name.substringBefore('.') },
            when (sig) { is dev.fonebrew.domain.loop.LoopSignature.Holds -> { val known = c.loopKeys.known.value[sig.fingerprint] ?: "you".takeIf { sig.fingerprint == c.loopKeys.mine() }; if (known != null) "Signed by $known" else "Signed by a key you haven't seen: ${dev.fonebrew.domain.loop.LoopSigning.short(sig.fingerprint)}" }; else -> "Not signed" },
            plan.toolUses.map { u -> "${u.nodeName}: " + when (u.sideEffect) { ToolSideEffect.NETWORK -> "reaches ${u.hosts.joinToString(", ").ifEmpty { "an address it is given" }}"; ToolSideEffect.EXECUTE -> "runs a command"; ToolSideEffect.READ_LOCAL -> "looks through your chats and notes" } } + scan.map { LoopWords.finding(it.code, it.message) },
            d.graph.nodes.filter { !isEvent(it.kind) }.map { it.name.ifBlank { it.id } }, (sig as? dev.fonebrew.domain.loop.LoopSignature.Broken)?.let { "${it.why} Ask whoever sent it for a fresh copy." },
        )
    } catch (e: LoopPackageCodec.UnsafePackageException) { UiImport("", "", emptyList(), emptyList(), LoopWords.refused(e.message)) } catch (_: Exception) { UiImport("", "", emptyList(), emptyList(), "It isn't a loop this app can read.") }
    fun bringIn(path: String, then: (String) -> Unit) = take(then, "a file") { File(path).readBytes() }
    /** Writes a loop as a file to share, and answers its path. */
    fun export(id: String, signed: Boolean, then: (String) -> Unit) {
        val l = store.get(id) ?: return; val g = graphOf(l) ?: return
        f.go {
            val bytes = LoopPackageCodec.encode(LoopPackageCodec.ExportRequest(g.copy(name = l.name), objectiveOf(g), "dev.fonebrew.loop.${l.id.filter { it.isLetterOrDigit() }.lowercase()}", "1.0.0", null, null, f.version), if (signed) c.loopKeys.signer() else null)
            val name = l.name.ifBlank { "loop" }.map { if (it.isLetterOrDigit()) it else '-' }.joinToString("").trim('-').ifEmpty { "loop" }
            val out = File(f.context.cacheDir, name + LoopPackageCodec.PACKAGE_FILE_EXTENSION); out.writeBytes(bytes); then(out.absolutePath)
        }
    }
    fun push() = sync("Sending your loops") { c.loopSyncRepo.push(it).fold({ n -> "Sent ${count(n, "loop")}." }, { e -> "They didn't go: ${e.message}" }) }
    fun pull() = sync("Getting your loops") { c.loopSyncRepo.pull(it).fold({ n -> if (n == 0) "Nothing new there." else "Got ${count(n, "loop")}." }, { e -> "They didn't come: ${e.message}" }) }
    private fun sync(says: String, body: suspend (Pair<dev.fonebrew.domain.git.GitHost, String>) -> String) {
        val host = c.gitHostStore.hosts.value.firstOrNull { c.gitHostStore.canSignIn(it) } ?: return f.say("Connect a Git host in Settings, Git first.")
        f.go { syncing.value = says; try { f.say(body(host to c.gitHostStore.token(host.id).orEmpty())) } finally { syncing.value = null } }
    }

    // Running
    private class Ask(val loop: Loop?, val graph: BpmnGraph, val objective: String, val name: String, val owner: String)
    private fun ask(id: String): Ask? = editing?.takeIf { (it.loopId ?: it.token) == id }?.let { e -> Ask(e.loopId?.let(store::get), graphNow(e), e.now.objective, e.name, id) }
        ?: store.get(id)?.let { l -> graphOf(l)?.let { Ask(l, it, objectiveOf(it), l.name, l.id) } }
    fun sheet(id: String, values: Map<String, String>): UiRunSheet? {
        val a = ask(id) ?: return null; val choices = c.agentChoices.state.value
        val cloud = c.loopRunner.cloudModels(a.graph); val params = values.filterValues { it.isNotBlank() }
        val s = RunConfirmationPresenter.present(RunPlan.of(a.graph, dev.fonebrew.domain.loop.LoopTools.describeOnly, params), null, LoopProvenance.signed(a.graph, a.objective) !is LoopProvenance.Signed.No, cloud.isNotEmpty())
        return UiRunSheet(id, a.name.ifBlank { "this loop" }, LoopParams.scan(a.graph, a.objective).map { UiRow(it, it.replace('_', ' '), values[it]) }, s.headline, s.toolLines, s.hostLines, s.warnings, s.needed, s.blocked,
            cloud.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.displayName.removePrefix("☁").trim() }, MoneyText.of(choices.spendLimitMinor), choices.noSpendLimit, c.pricingStore.currencyCode.value, cloud.all(c::isPriced), choices.askJudge)
    }
    /** Starts it, or answers why it didn't. The agreement covers just what the sheet showed. */
    fun start(id: String, values: Map<String, String>, agreed: Boolean, steps: String, minutes: String, limit: String, noLimit: Boolean, judge: Boolean): String? {
        val a = ask(id) ?: return "This loop has no steps yet."
        if (work.running) return "One loop runs at a time. ${work.name} is at work."
        val cloud = c.loopRunner.cloudModels(a.graph); val params = values.filterValues { it.isNotBlank() }
        val missing = LoopParams.scan(a.graph, a.objective).filter { it !in params }
        if (missing.isNotEmpty()) return "It still needs ${missing.joinToString(", ") { it.replace('_', ' ') }}."
        val money = MoneyText.toMinor(limit)
        if (cloud.isNotEmpty() && money == null && !noLimit) return "Set the most it may spend, or say there is no limit."
        c.agentChoices.set(c.agentChoices.state.value.copy(askJudge = judge, spendLimitMinor = money ?: c.agentChoices.state.value.spendLimitMinor, noSpendLimit = noLimit))
        val plan = RunPlan.of(a.graph, dev.fonebrew.domain.loop.LoopTools.describeOnly, params)
        if (!plan.toolUses.isEmpty() && !agreed) return "It waits for your yes to what it reaches."
        val budget = LoopBudget(maxSteps = steps.toIntOrNull(), maxWallMs = minutes.toLongOrNull()?.times(60_000), maxSpendMinor = money.takeIf { cloud.isNotEmpty() && !noLimit })
        val ask = LoopAsk(a.owner, a.loop?.id, a.name, a.objective, a.graph, params, budget.takeIf { !it.isEmpty }, noLimit, if (agreed) RunConfirmation.accepting(plan) else RunConfirmation.NONE)
        c.loopRunner.refusal(ask)?.let { return it }
        c.loopRunner.start(ask); return null
    }
    /** Walks through it with no model and no cost. */
    fun tryOut(id: String, values: Map<String, String>, then: (UiTrial) -> Unit) {
        val a = ask(id) ?: return; val models = c.loopRunner.models()
        f.go {
            val t = LoopTrial.of(a.graph, a.objective, values.filterValues { it.isNotBlank() }, dev.fonebrew.domain.loop.LoopTools.describeOnly,
                modelOf = { n -> c.loopRunner.modelOf(n, models)?.let { TrialModel(it.displayName.removePrefix("☁").trim(), it.isOnDevice, c.engineProvider.engineFor(it)?.tokenizerId) } }, prices = c.pricingStore.book.value,
                readsBesides = { n -> if (n.ext[dev.fonebrew.domain.docs.DocLoopKeys.DOC_ID] == null) 0 else dev.fonebrew.domain.docs.Grounding.budget(c.loopRunner.modelOf(n, models)?.contextWindow ?: 0, used = 900) })
            val w = t.worst
            then(UiTrial(
                count(w.steps, "step") + (if (w.cloudSteps > 0) ", ${w.cloudSteps} in the cloud" + (w.costMinor?.let { ", about ${f.money(it)}" } ?: ", at a price that isn't set") else ", all on this ${Here.kind}, at no cost"),
                t.steps.mapIndexed { i, s -> val tool = s.tool; val m = s.model
                    UiRow("$i", s.name, when { tool != null -> when (tool.sideEffect) { ToolSideEffect.NETWORK -> "Would reach ${tool.hosts.joinToString(", ").ifEmpty { "an address it is given" }}"; ToolSideEffect.EXECUTE -> "Would run a command, ${tool.argsSummary}"; ToolSideEffect.READ_LOCAL -> "Would look through your chats and notes" }; m == null -> "No model to run it yet"; m.onDevice -> "${m.name}, on this ${Here.kind}"; else -> "${m.name}, in the cloud" }, mark = if (m?.onDevice == false) "cloud" else if (m != null) "phone" else "") },
                if (t.reachedEnd) null else "It doesn't reach an end: ${t.ended}.",
            ))
        }
    }

    // By itself
    fun timing(id: String): UiTiming? = c.loopsByThemselves.of(id)?.let { t -> UiTiming(t.every.name, (t.from - java.time.LocalDate.now().toEpochDay()).toInt().coerceAtLeast(0), "%02d:%02d".format(t.hour, t.minute), MoneyText.of(t.spendLimitMinor), t.on, LoopSchedule.line(t), LoopSchedule.state(t, System.currentTimeMillis(), java.time.ZoneId.systemDefault())) }
    /** Answers what is still missing, or null when it is kept. [day] counts from today. */
    fun setTiming(id: String, every: String, day: Int, hour: Int, minute: Int, values: Map<String, String>, limit: String): String? {
        val a = ask(id) ?: return "This loop has no steps yet."
        val cloud = c.loopRunner.cloudModels(a.graph, c.loopRunner.models().sortedBy { !it.isOnDevice }, attended = false)
        val keys = LoopParams.scan(a.graph, a.objective); val blank = keys.filter { values[it].isNullOrBlank() }
        if (blank.isNotEmpty()) return "It needs ${blank.joinToString(", ") { it.replace('_', ' ') }}."
        val e = LoopEvery.valueOf(every); val money = MoneyText.toMinor(limit)
        if (cloud.isNotEmpty() && money == null) return "By itself, a cloud step needs a spending limit."
        val t = LoopTiming(id, a.name, e, hour, minute, java.time.LocalDate.now().toEpochDay() + (if (e == LoopEvery.ONCE || e == LoopEvery.WEEK) day else 0), params = values.filterKeys { it in keys }, spendLimitMinor = money.takeIf { cloud.isNotEmpty() })
        if (LoopSchedule.next(t, System.currentTimeMillis(), java.time.ZoneId.systemDefault()) == null) return "That time has gone by."
        c.loopsByThemselves.set(t); return null
    }
    fun noTiming(id: String) = c.loopsByThemselves.remove(id)

    // Changing a loop
    private class Open(val loopId: String?, val token: String, val name: String, val now: LoopDraft, val asSaved: LoopDraft?, val back: List<LoopDraft>)
    private val open = MutableStateFlow<Open?>(null); private val editing: Open? get() = open.value
    val edit: Feed<EditState> = combine(open, c.localModelStore.models) { e, _ -> shown(e) }.feed(f.scope, shown(null))
    private fun graphNow(e: Open): BpmnGraph = toBpmnGraph(e.loopId ?: e.token, e.name, e.now.nodes, e.now.edges).let { g -> g.copy(nodes = g.nodes.map { n -> if (n.kind == BpmnNodeKind.START_EVENT) n.copy(ext = n.ext + ("objective" to e.now.objective)) else n }) }
    private fun shown(e: Open?): EditState {
        if (e == null) return EditState(null, "", "", emptyList(), emptyList(), false, false)
        val nodes = e.now.nodes.associateBy { it.id }; val order = ArrayList<LoopNode>(); val seen = HashSet<String>()
        fun walk(id: String) { val n = nodes[id] ?: return; if (!seen.add(id)) return; order += n; e.now.edges.filter { it.from == id }.sortedBy { it.accent }.forEach { walk(it.to) } }
        e.now.nodes.filter { it.kind == BpmnNodeKind.START_EVENT }.forEach { walk(it.id) }
        val at = order.withIndex().associate { it.value.id to it.index }
        fun row(n: LoopNode) = UiStep(
            n.id, when { n.kind == BpmnNodeKind.START_EVENT -> "start"; n.kind == BpmnNodeKind.END_EVENT -> "end"; n.isTool -> "tool"; n.kind.name.contains("GATEWAY") -> "choice"; else -> "step" },
            n.label.ifBlank { when { n.kind == BpmnNodeKind.START_EVENT -> "Start"; n.kind == BpmnNodeKind.END_EVENT -> "End"; n.kind.name.contains("GATEWAY") -> "Choice"; else -> "Step" } }, n.systemPrompt, n.modelId,
            n.modelId?.let { c.modelRegistry.byId(it)?.displayName?.removePrefix("☁")?.trim() ?: "A model that isn't here" } ?: "Any model",
            e.now.edges.filter { it.from == n.id }.map { x -> UiWayOut("${x.from}>${x.to}>${x.label}", if (n.kind.name.contains("GATEWAY")) LoopWords.wayName(x.label) else x.label.orEmpty(), x.to, nodes[x.to]?.label?.ifBlank { null } ?: "End", (at[x.to] ?: 99) <= (at[n.id] ?: 0)) },
        )
        return EditState(e.loopId ?: e.token, e.name, e.now.objective, order.sortedBy { it.kind == BpmnNodeKind.END_EVENT }.map(::row), e.now.nodes.filter { it.id !in seen }.map(::row), e.now != e.asSaved, e.back.isNotEmpty())
    }
    fun edit(id: String) { val l = store.get(id) ?: return; val d = l.toDraft(1f) ?: blankDraft(1f, null); open.value = Open(l.id, l.id, l.name, d, d, emptyList()) }
    fun drawNew() { val t = UUID.randomUUID().toString(); open.value = Open(null, t, "", blankDraft(1f, null), null, emptyList()) }
    private fun change(name: String? = null, to: (LoopDraft) -> LoopDraft = { it }) { open.value = editing?.let { e -> Open(e.loopId, e.token, name ?: e.name, to(e.now), e.asSaved, if (to(e.now) == e.now) e.back else (e.back + e.now).takeLast(60)) } }
    fun undo() { open.value = editing?.let { e -> e.back.lastOrNull()?.let { Open(e.loopId, e.token, e.name, it, e.asSaved, e.back.dropLast(1)) } ?: e } }
    fun rename(name: String) = change(name = name)
    fun setObjective(text: String) = change { it.copy(objective = text) }
    fun setStep(id: String, name: String, told: String, modelId: String?) = change { d -> d.copy(nodes = d.nodes.map { if (it.id == id) it.copy(label = name, systemPrompt = told, modelId = modelId?.ifEmpty { null }) else it }) }
    /** Puts a new step after [id], on the way that went on from there. */
    fun addAfter(id: String): String {
        val new = "step-" + UUID.randomUUID().toString().take(8)
        change { d ->
            val from = d.nodes.firstOrNull { it.id == id } ?: return@change d; val ahead = d.edges.filter { it.from == id }; val moved = ahead.firstOrNull { !it.accent } ?: ahead.firstOrNull()
            d.copy(nodes = d.nodes + LoopNode(new, BpmnNodeKind.TASK, "New step", xPx = from.xPx + 180f, yPx = from.yPx), edges = d.edges - listOfNotNull(moved).toSet() + LoopEdge(id, new, moved?.label, moved?.condition) + listOfNotNull(moved?.let { LoopEdge(new, it.to) }))
        }
        return new
    }
    fun removeStep(id: String) = change { d ->
        val ins = d.edges.filter { it.to == id && it.from != id }; val out = d.edges.firstOrNull { it.from == id && it.to != id }
        d.copy(nodes = d.nodes.filter { it.id != id }, edges = d.edges.filter { it.from != id && it.to != id } + if (out == null) emptyList() else ins.map { it.copy(to = out.to) })
    }
    fun moveUp(id: String) = change { d ->
        val into = d.edges.filter { it.to == id }.singleOrNull() ?: return@change d; val before = into.from
        if (d.nodes.firstOrNull { it.id == before }?.kind != BpmnNodeKind.TASK) return@change d
        val out = d.edges.filter { it.from == id }.singleOrNull() ?: return@change d
        d.copy(edges = d.edges.filter { it != into && it != out }.map { if (it.to == before) it.copy(to = id) else it } + LoopEdge(id, before) + LoopEdge(before, out.to, out.label, out.condition))
    }
    fun save(): String? {
        val e = editing ?: return null; val now = System.currentTimeMillis(); val name = e.name.ifBlank { "Untitled loop" }
        val had = e.loopId?.let(store::get); val id = had?.id ?: e.token
        store.save((had ?: Loop(id, name, createdAt = now)).copy(name = name, bpmnXml = BpmnArchive.write(graphNow(e)), updatedAt = now))
        open.value = Open(id, id, name, e.now, e.now, e.back); return id
    }
    fun leaveEdit() { open.value = null }
    internal fun keep(list: List<Loop>) = list.forEach(store::save)
}

