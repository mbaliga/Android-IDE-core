// SPDX-License-Identifier: GPL-3.0-or-later
// Loops: the list, making one from a goal, a template, a document or a chat, changing it, and running it.
package dev.fonebrew.ubuntu

import androidx.compose.runtime.Changes
import dev.fonebrew.data.LoopTemplateAssets
import dev.fonebrew.data.docs.AddResult
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.docs.DocKind
import dev.fonebrew.domain.docs.DocLoopKeys
import dev.fonebrew.domain.docs.DocSection
import dev.fonebrew.domain.docs.DocumentLoopPlanner
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.PlanResult
import dev.fonebrew.domain.docs.ProposedLoop
import dev.fonebrew.domain.docs.ReadDocument
import dev.fonebrew.domain.loop.EditHistory
import dev.fonebrew.domain.loop.GraphEdit
import dev.fonebrew.domain.loop.GraphRunner
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopEvery
import dev.fonebrew.domain.loop.LoopPackageCodec
import dev.fonebrew.domain.loop.LoopParams
import dev.fonebrew.domain.loop.LoopSchedule
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.domain.loop.LoopTemplateCatalog
import dev.fonebrew.domain.loop.LoopTiming
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.LoopTrial
import dev.fonebrew.domain.loop.AgentStatus
import dev.fonebrew.domain.loop.ToolNodes
import dev.fonebrew.domain.loop.ToolSideEffect
import dev.fonebrew.domain.loop.TrialModel
import dev.fonebrew.inference.EngineGenerator
import dev.fonebrew.ui.loops.LoopAsk
import dev.fonebrew.ui.loops.LoopQuestion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val LIMIT_STEPS = LoopTrial.HARD_CAP

internal fun Rooms.loops(wire: Wire) {
    val c = container
    val store = c.loopStore

    fun loop(id: String): Loop = store.get(id) ?: say("That loop is gone.")
    fun graph(l: Loop): BpmnGraph = l.bpmnXml?.let { runCatching { BpmnArchive.read(it) }.getOrNull() } ?: Drawn.empty(l.id, l.name)
    fun goal(g: BpmnGraph): String = g.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext?.get("objective").orEmpty()
    fun keep(l: Loop, g: BpmnGraph) = store.save(l.copy(name = g.name.ifBlank { l.name }, bpmnXml = BpmnArchive.write(g), updatedAt = System.currentTimeMillis()))
    fun add(name: String, g: (String) -> BpmnGraph): String {
        val id = UUID.randomUUID().toString(); val now = System.currentTimeMillis()
        store.save(Loop(id = id, name = name, bpmnXml = BpmnArchive.write(g(id)), state = LoopState.UNUSED, createdAt = now, updatedAt = now))
        return id
    }
    fun cloud(g: BpmnGraph) = c.loopRunner.cloudModels(g).map { modelName(it.displayName) }.distinct()

    // ---- the list, and loops read out of a document or a chat
    class Found(val from: String, val docId: String, val document: ReadDocument, val by: String, val loops: List<ProposedLoop>)
    val reading = MutableStateFlow<String?>(null)
    val stuck = MutableStateFlow(false)
    val found = MutableStateFlow<Found?>(null)
    var reader: Job? = null

    wire.topic("loops") {
        whenAny(store.loops, c.loopsByThemselves.kept, reading, found) {
            obj(
                "rows" to store.loops.value.map { l ->
                    val steps = graph(l).nodes.count { Drawn.kind(it) in setOf("step", "tool") }
                    obj("id" to l.id, "name" to l.name.ifBlank { "Untitled loop" }, "line" to listOfNotNull(some(steps, "step"), c.loopsByThemselves.of(l.id)?.takeIf { it.on }?.let(LoopSchedule::line)).joinToString(". "), "state" to l.state.name.lowercase())
                },
                "templates" to LoopTemplateCatalog.ALL.map { obj("id" to it.assetName, "name" to it.displayName, "line" to it.description) },
                "reading" to reading.value?.let { obj("line" to it, "failed" to stuck.value) },
                "proposed" to found.value?.let { f -> f.loops.map { p -> obj("from" to f.from, "name" to p.name, "goal" to p.goal, "steps" to p.steps.mapIndexed { i, s -> "${i + 1}. ${s.name}: ${s.instruction}" } + "At the end it checks: ${p.check}") } }.orEmpty(),
            )
        }
    }
    wire.op("loops.new") { a ->
        val template = a.text("template")
        obj(
            "id" to if (template.isNotEmpty()) {
                val info = LoopTemplateCatalog.ALL.firstOrNull { it.assetName == template } ?: say("That one isn't here.")
                val p = withContext(Dispatchers.IO) { LoopPackageCodec.decode(LoopTemplateAssets(app.applicationContext).read(template)) }
                add(info.displayName) { id -> p.graph.copy(id = id, name = info.displayName, nodes = p.graph.nodes.map { if (it.kind == BpmnNodeKind.START_EVENT) it.copy(ext = it.ext + ("objective" to p.objective)) else it }) }
            } else a.must("goal").trim().let { words -> firstWords(words).trimEnd('…').take(48).let { name -> add(name) { id -> Drawn.fromGoal(id, name, words) } } },
        )
    }
    wire.op("loops.read") { a ->
        if (reader?.isActive == true) say("It is still reading. Stop that first.")
        val spec = c.sessionStore.activeModelId.value?.let(c.modelRegistry::byId)?.takeIf(c.engineProvider::isRunnable) ?: c.loopRunner.models().let { m -> m.firstOrNull { it.isOnDevice } ?: m.firstOrNull() } ?: say("There is no model to read it yet.")
        val engine = c.engineProvider.engineFor(spec) ?: say("${modelName(spec.displayName)} can't run right now.")
        found.value = null; stuck.value = false; reading.value = "Opening it"
        reader = c.workScope.launch {
            val job = c.backgroundJobs.start("Looking for loops", "distill")
            dev.fonebrew.service.GenerationService.start(app.applicationContext, "distill")
            try {
                val id = a.text("document").ifEmpty { chatDocument(a.must("chat")) }
                val search = c.documentStore.search(id) ?: throw Say("That document is no longer on this phone.")
                val room = (spec.contextWindow - 1_500).coerceIn(700, 24_000)
                when (val r = DocumentLoopPlanner(EngineGenerator(engine, spec.modelPath, spec.contextWindow), room).plan(search, a.text("wish")) { reading.value = it }) {
                    is PlanResult.Ok -> found.value = Found(search.document.title, id, search.document, modelName(spec.displayName), r.loops)
                    is PlanResult.Failed -> { stuck.value = true; reading.value = r.reason }
                }
                if (found.value != null) reading.value = null
            } catch (e: CancellationException) { reading.value = null; throw e } catch (e: Exception) { stuck.value = true; reading.value = (e as? Say)?.sentence ?: "It couldn't be read: ${e.message}" } finally {
                dev.fonebrew.service.GenerationService.stop(app.applicationContext, "distill"); c.backgroundJobs.finish(job)
            }
        }
        null
    }
    wire.op("loops.stopReading") { reader?.cancel(); reading.value = null }
    wire.op("loops.keep") { a ->
        val f = found.value ?: say("That is gone. Look for loops once more.")
        val p = f.loops.getOrNull(a.optInt("at")) ?: say("That is gone. Look for loops once more.")
        val l = DocumentLoopPlanner.build(p, f.docId, f.document, UUID.randomUUID().toString(), f.by, LocalDate.now().toString(), System.currentTimeMillis())
        store.save(l)
        found.value = Found(f.from, f.docId, f.document, f.by, f.loops - p).takeIf { it.loops.isNotEmpty() }
        obj("id" to l.id)
    }
    wire.op("loops.leave") { a -> found.value = found.value?.let { f -> Found(f.from, f.docId, f.document, f.by, f.loops.filterIndexed { i, _ -> i != a.optInt("at") }).takeIf { it.loops.isNotEmpty() } } }
    wire.op("loops.copy") { a -> obj("id" to (store.duplicate(a.must("id")) ?: say("That loop is gone.")).id) }
    wire.op("loops.file") { a ->
        val l = loop(a.must("id"))
        val f = File(File(app.applicationContext.cacheDir, "out").apply { mkdirs() }, l.name.ifBlank { "loop" }.replace(Regex("[^\\p{L}\\p{N} _-]"), " ").trim().ifEmpty { "loop" } + ".bpmn")
        f.writeText(l.bpmnXml ?: BpmnArchive.write(graph(l)))
        obj("path" to f.path)
    }
    wire.op("loops.delete") { a -> val id = a.must("id"); if (c.loopRun.running && c.loopRun.owner == id) say("It is running. Stop it first."); c.loopsByThemselves.remove(id); store.delete(id) }

    // ---- one loop
    val past = ConcurrentHashMap<String, EditHistory<BpmnGraph>>()
    val turned = MutableStateFlow(0)
    fun history(id: String) = past.getOrPut(id) { EditHistory() }
    // What is kept is what reads back from the file, so a loop that is only read again is never a change.
    fun change(l: Loop, to: BpmnGraph) { history(l.id).settle(graph(l)); keep(l, to); store.get(l.id)?.let { history(l.id).settle(graph(it)) }; turned.value++ }
    val lastParams = HashMap<String, Map<String, String>>()

    wire.topic("loop") { a ->
        val id = a.text("id")
        whenAny(store.loops, c.loopsByThemselves.kept, turned, c.localModelStore.models, c.providerStore.providers, c.agentChoices.state) {
            val l = store.get(id) ?: return@whenAny obj("nodes" to emptyList<Any>(), "edges" to emptyList<Any>(), "problems" to emptyList<Any>(), "params" to emptyList<Any>(), "kinds" to emptyList<Any>())
            val g = graph(l); val goal = goal(g)
            val problems = GraphEdit.validate(g).map { plainProblem(it) } + listOfNotNull("Say what it should get done.".takeIf { goal.isBlank() })
            val models = c.loopRunner.models().filter { it.runtime != dev.fonebrew.domain.model.Runtime.ECHO_DEV }
            val missing = models.isEmpty() && g.nodes.any { Drawn.kind(it) == "step" }
            val t = c.loopsByThemselves.of(id)
            val h = history(id) // Only read here. This runs beside the changes, and may still hold the loop from before one.
            val clouds = cloud(g)
            obj(
                "id" to id, "name" to l.name, "goal" to goal, "ready" to (problems.isEmpty() && !missing), "problems" to problems,
                "trial" to when { missing -> "Get a model first, then it can run."; problems.isNotEmpty() -> ""; else -> trial(g, goal, models) },
                "params" to LoopParams.scan(g, goal), "cloud" to clouds, "spend" to (c.agentChoices.state.value.spendLimitMinor?.let(::money) ?: ""), "currency" to c.pricingStore.currencyCode.value,
                "canUndo" to h.canUndo, "canRedo" to h.canRedo, "steps" to g.nodes.count { Drawn.kind(it) in setOf("step", "tool") },
                "nodes" to Drawn.inOrder(g).map { n -> Drawn.out(n) }, "edges" to g.edges.map { obj("id" to it.id, "from" to it.sourceId, "to" to it.targetId, "name" to (it.name ?: "")) },
                "models" to models.map { obj("id" to it.id, "name" to modelName(it.displayName)) },
                "kinds" to listOf(
                    obj("kind" to "step", "name" to "A step", "line" to "A model does one thing"), obj("kind" to "check", "name" to "A check", "line" to "Goes on when the step before it says it is good, and back when not"),
                    obj("kind" to "look", "name" to "Look through my chats", "line" to "Finds what you said before"), obj("kind" to "page", "name" to "Read a web page", "line" to "Asks you before it goes there"),
                    obj("kind" to "end", "name" to "An end"),
                ),
                "timing" to t?.let { obj("every" to it.every.name.lowercase(), "time" to "%02d:%02d".format(it.hour, it.minute), "on" to it.on, "line" to LoopSchedule.line(it), "state" to LoopSchedule.state(it, System.currentTimeMillis(), ZoneId.systemDefault())) },
            )
        }
    }
    wire.op("loop.edit") { a ->
        val l = loop(a.must("id")); val g = graph(l); val node = a.text("node")
        fun of() = g.node(node) ?: say("That step is gone.")
        val next = when (a.text("act")) {
            "about" -> g.copy(name = a.text("name").trim().ifEmpty { g.name }, nodes = g.nodes.map { if (it.kind == BpmnNodeKind.START_EVENT) it.copy(ext = it.ext + ("objective" to a.text("goal").trim())) else it })
            "move" -> of().let { n -> GraphEdit.updateNode(g, n.copy(bounds = Drawn.back(n, a.optDouble("x"), a.optDouble("y")))) }
            "words" -> of().let { n -> GraphEdit.updateNode(g, Drawn.say(n, a.text("name").trim(), a.text("text").trim())) }
            "model" -> of().let { n -> GraphEdit.updateNode(g, n.copy(ext = if (a.text("model").isEmpty()) n.ext - "model" else n.ext + ("model" to a.text("model")))) }
            "add" -> Drawn.add(g, a.text("after"), a.text("kind"))
            "remove" -> Drawn.remove(g, of())
            "lead" -> g.copy(edges = g.edges.map { if (it.id == a.text("edge")) it.copy(targetId = a.must("to")) else it })
            else -> say("Fonebrew here doesn't know how to do that yet.")
        }
        if (next != g) change(l, next)
        null
    }
    wire.op("loop.undo") { a -> val l = loop(a.must("id")); history(l.id).undo(graph(l))?.let { keep(l, it); turned.value++ } }
    wire.op("loop.redo") { a -> val l = loop(a.must("id")); history(l.id).redo(graph(l))?.let { keep(l, it); turned.value++ } }

    fun spend(a: Args): Long? = a.text("spend").replace(',', '.').toBigDecimalOrNull()?.movePointRight(2)?.toLong()?.takeIf { it > 0 }
    wire.op("loop.run") { a ->
        val l = loop(a.must("id")); val g = graph(l)
        val params = a.optJSONObject("params")?.let { o -> o.keySet().associateWith { o.optString(it) } }.orEmpty()
        LoopParams.scan(g, goal(g)).firstOrNull { params[it].isNullOrBlank() }?.let { say("It needs ${it.replace('_', ' ')} first.") }
        val ask = LoopAsk(l.id, l.id, l.name, goal(g), g, params, spend(a)?.let { LoopBudget(maxSpendMinor = it) }, noSpendLimit = a.on("noLimit"))
        c.loopRunner.refusal(ask)?.let { say(it) }
        lastParams[l.id] = params
        if (!c.loopRunner.start(ask)) say(c.loopRun.error ?: "It couldn't start.")
        null
    }
    wire.op("loop.timing") { a ->
        val l = loop(a.must("id")); val g = graph(l); val was = c.loopsByThemselves.of(l.id)
        if (!a.has("time")) { if (was == null) say("Say when first."); c.loopsByThemselves.switch(l.id, a.on("on")); return@op null }
        val at = LoopSchedule.time(a.text("time")) ?: say("Write the time like 08:00.")
        val params = lastParams[l.id] ?: was?.params.orEmpty()
        LoopParams.scan(g, goal(g)).filter { params[it].isNullOrBlank() }.takeIf { it.isNotEmpty() }?.let { say("It asks for ${it.joinToString(" and ") { k -> k.replace('_', ' ') }} each time. Run it once by hand, and it uses the same words by itself.") }
        val clouds = c.loopRunner.cloudModels(g, attended = false)
        val limit = spend(a) ?: was?.spendLimitMinor
        if (clouds.isNotEmpty() && limit == null) say("By itself, a cloud step needs a spending limit.")
        val every = LoopEvery.entries.firstOrNull { it.name.equals(a.text("every"), ignoreCase = true) } ?: LoopEvery.DAY
        var from = LocalDate.now()
        var t = LoopTiming(l.id, l.name, every, at.first, at.second, from.toEpochDay(), on = a.optBoolean("on", true), params = params, spendLimitMinor = limit.takeIf { clouds.isNotEmpty() })
        // "Once at 07:30", said at noon, means tomorrow.
        if (every == LoopEvery.ONCE && LoopSchedule.next(t, System.currentTimeMillis(), ZoneId.systemDefault()) == null) { from = from.plusDays(1); t = t.copy(from = from.toEpochDay()) }
        c.loopsByThemselves.set(t)
        null
    }

    // ---- the run
    val run = c.loopRun
    wire.topic("run") {
        whenAny(Changes.seen) {
            val v = run.view
            if (run.owner == null) return@whenAny obj("phase" to "idle", "steps" to emptyList<Any>())
            val g = run.owner?.let(store::get)?.let(::graph)
            fun name(id: String?, other: String) = g?.node(id ?: "")?.name?.ifBlank { null } ?: other
            val rows = v.agents.values.filter { it.stepIndex != null }.sortedBy { it.stepIndex }
            val result = run.result
            val spec = rows.lastOrNull()?.model?.let(c.modelRegistry::byId)
            obj(
                "loop" to run.owner, "name" to run.name, "phase" to if (run.running) "running" else "ended", "cloud" to (spec?.isOnDevice == false),
                "line" to if (run.running) "Step ${rows.size.coerceAtLeast(1)} of at most $LIMIT_STEPS" else listOfNotNull(some(run.steps.size, "step"), run.note).joinToString(". "),
                "steps" to rows.map { r ->
                    obj(
                        "id" to r.id, "name" to name(r.nodeId, r.label), "by" to (r.model?.let(c.modelRegistry::byId)?.let { modelName(it.displayName) } ?: ""),
                        "state" to when (r.status) { AgentStatus.RUNNING -> "running"; AgentStatus.DONE -> "done"; else -> "failed" }, "text" to (r.error ?: r.text.ifEmpty { run.steps.firstOrNull { it.index == r.stepIndex }?.output.orEmpty() }).trim(),
                    )
                },
                "question" to run.question?.let(::asks),
                "ended" to when { run.running -> ""; run.error != null -> run.error; result == null -> ""; result.reachedEnd -> "Finished"; result.stoppedBecause.startsWith("hit step cap") -> "It stopped after $LIMIT_STEPS steps, before its check passed"; else -> LoopSchedule.outcome(result).first },
                "result" to if (run.running) "" else result?.steps?.lastOrNull()?.takeIf { result.reachedEnd }?.output?.trim()?.replace(Regex("^APPROVED?[:.\\s]*", RegexOption.IGNORE_CASE), "").orEmpty(),
            )
        }
    }
    wire.op("run.answer") { a -> run.answer(a.on("yes")) }
    wire.op("run.stop") { run.stop() }
}

/** A chat kept as a document, so the steps of its loop can look things up in it later. */
private suspend fun Rooms.chatDocument(root: String): String {
    val t = container.repository.tree()
    val path = t.pathToRoot(container.sessionStore.activeLeafId.value?.takeIf { l -> t.pathToRoot(l).firstOrNull()?.id == root } ?: t.descendToLeaf(root) ?: say("That chat is gone."))
    val sections = path.mapIndexedNotNull { i, n -> n.content.trim().ifEmpty { null }?.let { DocSection("Message ${i + 1}", (if (n.role == Role.USER) "You: " else "Answer: ") + it) } }
    if (sections.isEmpty()) say("There is nothing in that chat to work from.")
    val name = container.sessionStore.conversationTitles.value[root]?.ifBlank { null } ?: firstWords(path.first().content)
    return when (val r = container.documentStore.add(ReadDocument(name, DocKind.CHAT, sections))) { is AddResult.Added -> r.record.id; is AddResult.Failed -> say(r.reason) }
}

private suspend fun Rooms.trial(g: BpmnGraph, goal: String, models: List<dev.fonebrew.domain.model.ModelSpec>): String = try {
    val c = container
    val w = LoopTrial.of(
        g, goal, emptyMap(), LoopTools.describeOnly,
        modelOf = { node -> c.loopRunner.modelOf(node, models)?.let { TrialModel(it.displayName, it.isOnDevice, c.engineProvider.engineFor(it)?.tokenizerId) } },
        prices = c.pricingStore.book.value,
        readsBesides = { node -> if (node.ext[DocLoopKeys.DOC_ID] == null) 0 else Grounding.budget(c.loopRunner.modelOf(node, models)?.contextWindow ?: 0, used = 900) },
    ).worst
    "At most ${some(w.steps, "step")}. " + when {
        w.cloudSteps == 0 -> "All on this phone, so it costs nothing."
        w.costMinor == null -> "${w.cloudSteps} on a cloud model without a price, so what it costs isn't known."
        else -> "${w.cloudSteps} on a cloud model, about ${c.pricingStore.currencyCode.value} ${money(w.costMinor!!)}."
    }
} catch (e: CancellationException) { throw e } catch (_: Exception) { "" }

private fun money(minor: Long) = java.math.BigDecimal(minor).movePointLeft(2).stripTrailingZeros().toPlainString()

private fun plainProblem(p: String): String = when {
    p.startsWith("need exactly one start") -> "It needs one start."
    p.startsWith("need at least one end") -> "It needs an end."
    "no incoming" in p -> "Nothing leads to ${p.substringAfter('\'').substringBefore('\'')}."
    "no outgoing" in p -> "Nothing comes after ${p.substringAfter('\'').substringBefore('\'')}."
    p.startsWith("no end event") -> "No way through it reaches an end."
    else -> "Two steps aren't joined properly."
}

private fun asks(q: LoopQuestion): JSONObject = when (q) {
    is LoopQuestion.Course -> obj("line" to q.sign.kind.label, "detail" to q.sign.detail, "yes" to "Let it go on", "no" to "Stop here")
    is LoopQuestion.Step -> q.use.let { u ->
        obj(
            "line" to when (u.sideEffect) { ToolSideEffect.NETWORK -> "Let \"${u.nodeName}\" reach ${u.hosts.joinToString(" and ").ifEmpty { "the web" }}?"; ToolSideEffect.EXECUTE -> "Let \"${u.nodeName}\" run this command?"; ToolSideEffect.READ_LOCAL -> "Let \"${u.nodeName}\" look through your chats and notes?" },
            "detail" to (u.detail ?: u.argsSummary), "yes" to "Allow", "no" to "Stop the loop",
        )
    }
}

/**
 * How a loop's steps are shown and changed here. Files made on Android run from left to right; a phone held
 * upright has more room downwards, so the two axes change places on the way out and back.
 */
internal object Drawn {
    private const val DOWN = 0.72

    fun kind(n: BpmnNode): String = when (n.kind) {
        BpmnNodeKind.START_EVENT -> "start"
        BpmnNodeKind.END_EVENT -> "end"
        BpmnNodeKind.EXCLUSIVE_GATEWAY, BpmnNodeKind.INCLUSIVE_GATEWAY, BpmnNodeKind.PARALLEL_GATEWAY -> "check"
        else -> if (ToolNodes.isToolNode(n)) "tool" else "step"
    }
    private fun argOf(n: BpmnNode): String? = when (ToolNodes.toolId(n)) { "http_request" -> "url"; "search_workspace" -> "query"; "run_command" -> "command"; else -> null }

    fun out(n: BpmnNode): JSONObject {
        val b = n.bounds
        return obj(
            "id" to n.id, "kind" to kind(n), "name" to n.name, "x" to (b.y + b.height / 2 - b.width / 2), "y" to ((b.x + b.width / 2) * DOWN - b.height / 2), "w" to b.width, "h" to b.height,
            "text" to (argOf(n)?.let { n.ext[ToolNodes.ARG_PREFIX + it] } ?: n.ext["systemPrompt"] ?: ""), "model" to (n.ext["model"] ?: ""),
            "document" to n.ext[DocLoopKeys.DOC_TITLE],
        )
    }
    fun back(n: BpmnNode, x: Double, y: Double): Bounds = n.bounds.let { b -> Bounds((y + b.height / 2) / DOWN - b.width / 2, x + b.width / 2 - b.height / 2, b.width, b.height) }

    fun say(n: BpmnNode, name: String, text: String): BpmnNode {
        val arg = argOf(n)
        val ext = when { arg != null -> n.ext + (ToolNodes.ARG_PREFIX + arg to text); kind(n) == "step" -> n.ext + ("systemPrompt" to text); else -> n.ext }
        return n.copy(name = name, ext = if (kind(n) == "step" && name.isNotEmpty()) ext + ("role" to name) else ext)
    }

    /** From the start along the way that works out, so the list reads as the loop runs. */
    fun inOrder(g: BpmnGraph): List<BpmnNode> {
        val seen = LinkedHashSet<String>()
        fun walk(id: String) { if (!seen.add(id)) return; g.outgoing(id).sortedBy { !good(it) }.forEach { walk(it.targetId) } }
        g.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.let { walk(it.id) }
        val on = seen.mapNotNull(g::node) + g.nodes.filter { it.id !in seen }
        return on.filter { it.kind != BpmnNodeKind.END_EVENT } + on.filter { it.kind == BpmnNodeKind.END_EVENT }
    }
    private fun good(e: BpmnEdge) = e.condition == "approved" || e.name?.trim()?.lowercase() in setOf("yes", "approve", "approved")

    fun empty(id: String, name: String) = BpmnGraph(
        id, name, listOf(BpmnNode("start", BpmnNodeKind.START_EVENT, "Start", Bounds(40.0, 124.0, 36.0, 36.0)), BpmnNode("end", BpmnNodeKind.END_EVENT, "Done", Bounds(320.0, 124.0, 36.0, 36.0))), listOf(BpmnEdge("e1", "start", "end")),
    )

    /** Something that works at once: do it, look it over, and do it again until it holds. */
    fun fromGoal(id: String, name: String, goal: String): BpmnGraph {
        fun step(id: String, name: String, x: Double, words: String) = BpmnNode(id, BpmnNodeKind.TASK, name, Bounds(x, 110.0, 130.0, 64.0), linkedMapOf("role" to name, "systemPrompt" to words))
        return BpmnGraph(
            id, name,
            listOf(
                BpmnNode("start", BpmnNodeKind.START_EVENT, "Start", Bounds(40.0, 124.0, 36.0, 36.0), linkedMapOf("objective" to goal)),
                step("plan", "Plan", 126.0, "Say in a few short points what the objective needs, what is known, and what a good result has to have. Don't do the work yet."),
                step("do", "Do it", 306.0, "Do the work the objective asks for, following the plan. When there is a list of things to put right, put every one of them right. Give the whole result, not notes about it."),
                step("check", "Check", 486.0, "Check the latest result against the objective and the plan. If it holds up, start your reply with APPROVE and then give the finished result in full. If it does not, start with REFINE and list exactly what to put right."),
                BpmnNode("holds", BpmnNodeKind.EXCLUSIVE_GATEWAY, "Does it hold up?", Bounds(666.0, 117.0, 50.0, 50.0)),
                BpmnNode("end", BpmnNodeKind.END_EVENT, "Done", Bounds(766.0, 124.0, 36.0, 36.0)),
            ),
            listOf(BpmnEdge("e1", "start", "plan"), BpmnEdge("e2", "plan", "do"), BpmnEdge("e3", "do", "check"), BpmnEdge("e4", "check", "holds"), BpmnEdge("yes", "holds", "end", "yes", "approved"), BpmnEdge("no", "holds", "do", "no", "!approved")),
        )
    }

    /** A new step after [after], or before the end when that is empty; what came next comes after the new one. */
    fun add(g: BpmnGraph, after: String, kind: String): BpmnGraph {
        val id = generateSequence { "n" + UUID.randomUUID().toString().take(6) }.first { g.node(it) == null }
        fun line() = generateSequence { "l" + UUID.randomUUID().toString().take(6) }.first { x -> g.edges.none { it.id == x } }
        val end = g.nodes.firstOrNull { it.kind == BpmnNodeKind.END_EVENT }
        val from = g.node(after)
        val on = if (from != null) g.outgoing(from.id).let { o -> o.firstOrNull(::good) ?: o.firstOrNull() } else end?.let { e -> g.incoming(e.id).firstOrNull() }
        val source = from ?: on?.let { g.node(it.sourceId) }
        val at = source?.bounds ?: Bounds(40.0, 124.0, 36.0, 36.0)
        val (w, h) = when (kind) { "check" -> 50.0 to 50.0; "end" -> 36.0 to 36.0; else -> 130.0 to 64.0 }
        val where = Bounds(at.x + at.width + 50.0, at.y + at.height / 2 - h / 2, w, h)
        val node = when (kind) {
            "check" -> BpmnNode(id, BpmnNodeKind.EXCLUSIVE_GATEWAY, "Good enough?", where)
            "end" -> BpmnNode(id, BpmnNodeKind.END_EVENT, "Done", where)
            "look" -> BpmnNode(id, BpmnNodeKind.SERVICE_TASK, "Look through my chats", where, ToolNodes.toExt("search_workspace", mapOf("query" to "words to look for")))
            "page" -> BpmnNode(id, BpmnNodeKind.SERVICE_TASK, "Read a web page", where, ToolNodes.toExt("http_request", mapOf("url" to "https://")))
            else -> BpmnNode(id, BpmnNodeKind.TASK, "New step", where, linkedMapOf("role" to "New step", "systemPrompt" to "Say here what this step does."))
        }
        // Everything further along moves over to make room.
        val moved = g.nodes.map { n -> if (n.id != source?.id && n.bounds.x > at.x + at.width - 1) n.copy(bounds = n.bounds.copy(x = n.bounds.x + w + 50.0)) else n } + node
        if (kind == "end") return g.copy(nodes = moved, edges = if (source != null && on == null) g.edges + BpmnEdge(line(), source.id, id) else g.edges)
        val edges = g.edges.map { if (it.id == on?.id) it.copy(targetId = id) else it }.toMutableList()
        if (on == null && source != null) edges += BpmnEdge(line(), source.id, id)
        val next = on?.targetId ?: end?.id
        if (next != null) edges += if (kind == "check") BpmnEdge(line(), id, next, "yes", "approved") else BpmnEdge(line(), id, next)
        // A check goes back to the step it looks at.
        if (kind == "check" && source != null && source.kind != BpmnNodeKind.START_EVENT) edges += BpmnEdge(line(), id, source.id, "no", "!approved")
        return g.copy(nodes = moved, edges = edges)
    }

    /** Takes a step out and joins what led to it to what came after it. */
    fun remove(g: BpmnGraph, n: BpmnNode): BpmnGraph {
        if (n.kind == BpmnNodeKind.END_EVENT && g.nodes.count { it.kind == BpmnNodeKind.END_EVENT } == 1) dev.fonebrew.ubuntu.say("A loop needs an end.")
        val next = g.outgoing(n.id).let { o -> o.firstOrNull(::good) ?: o.firstOrNull() }?.targetId?.takeIf { it != n.id }
        val rest = GraphEdit.removeNode(g, n.id)
        val joined = if (next == null) emptyList() else g.incoming(n.id).filter { it.sourceId != n.id && it.sourceId != next }.map { it.copy(targetId = next) }
        return rest.copy(edges = rest.edges + joined.filter { j -> rest.edges.none { it.sourceId == j.sourceId && it.targetId == j.targetId } })
    }
}
