// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import android.content.Context
import dev.fonebrew.data.lettingGo
import dev.fonebrew.data.loop.LoopEgressMemory
import dev.fonebrew.data.loop.OkHttpLoopTransport
import dev.fonebrew.di.AppContainer
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.choose.ToAnswer
import dev.fonebrew.domain.docs.DocLoopKeys
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.docs.GroundedGenerator
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.drift.CourseGate
import dev.fonebrew.domain.loop.GraphRunLedger
import dev.fonebrew.domain.loop.GraphRunLog
import dev.fonebrew.domain.loop.GraphRunResult
import dev.fonebrew.domain.loop.GraphRunner
import dev.fonebrew.domain.execution.TermuxExecutionProvider
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopCommand
import dev.fonebrew.domain.loop.LoopCommands
import dev.fonebrew.domain.loop.LoopCourse
import dev.fonebrew.domain.loop.LoopPurpose
import dev.fonebrew.domain.loop.LoopSpending
import dev.fonebrew.domain.loop.LoopTools
import dev.fonebrew.domain.loop.LoopTranscript
import dev.fonebrew.domain.loop.RecordingGatewayPolicy
import dev.fonebrew.domain.loop.RunConfirmation
import dev.fonebrew.domain.loop.RunProgress
import dev.fonebrew.domain.loop.RunViewReducer
import dev.fonebrew.domain.loop.StepCostResolver
import dev.fonebrew.domain.loop.StepPricing
import dev.fonebrew.domain.loop.StepTokens
import dev.fonebrew.domain.loop.WorkspaceHit
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.record.ApprovalDecision
import dev.fonebrew.domain.record.LoopRunRecording
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.RunKind
import dev.fonebrew.domain.record.RunStart
import dev.fonebrew.domain.record.Words
import dev.fonebrew.domain.search.query.QueryParser
import dev.fonebrew.domain.thread.DelegationKind
import dev.fonebrew.inference.EngineGenerator
import dev.fonebrew.inference.InferenceEngine
import dev.fonebrew.inference.cloud.CloudEngine
import dev.fonebrew.service.GenerationService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** One loop to run, with everything the person settled about it. */
data class LoopAsk(
    /** The saved loop's id, or an unsaved draft's own token. */
    val owner: String,
    val loopId: String?,
    val name: String,
    val objective: String,
    val graph: BpmnGraph,
    val params: Map<String, String> = emptyMap(),
    val budget: LoopBudget? = null,
    /** The person said in words that this run may go without a limit. */
    val noSpendLimit: Boolean = false,
    val confirmation: RunConfirmation = RunConfirmation.NONE,
    /** The commands the person has just said yes to. For a saved loop the yes is kept; for a draft it is for this run. */
    val commands: List<LoopCommand> = emptyList(),
    /** False when nobody started it by hand: a run that leaves its course then ends without asking. */
    val attended: Boolean = true,
)

/**
 * Runs loops. Every way of starting one ends here, so the spending limit, the watch on its course and the
 * record of what it did hold for all of them. One runs at a time: two would share a model and both crawl.
 */
class LoopRunner(private val container: AppContainer, context: Context) {
    private val app = context.applicationContext
    private val egress = LoopEgressMemory(app)
    private val work get() = container.loopRun

    val busy: Boolean get() = work.running

    fun models(): List<ModelSpec> = container.modelRegistry.allSpecs().filter { container.engineProvider.isRunnable(it) }

    /** What [ask] can use. A run nobody is watching turns to this phone first for a step that names no model. */
    private fun modelsFor(ask: LoopAsk) = if (ask.attended) models() else models().sortedBy { !it.isOnDevice }

    /** The model a step runs on: the one it names, or the first there is. */
    private fun List<ModelSpec>.of(id: String?): ModelSpec? = id?.let { mid -> firstOrNull { it.id == mid } } ?: firstOrNull()

    fun modelOf(node: BpmnNode, models: List<ModelSpec> = models()): ModelSpec? = models.of(node.ext["model"])

    /** How much of a run so far [node]'s model can be given. */
    fun reads(node: BpmnNode, models: List<ModelSpec> = models()): Int? = modelOf(node, models)?.let { LoopTranscript.room(it.contextWindow, fromDocument = node.ext[DocLoopKeys.DOC_ID] != null) }

    private fun open(graph: BpmnGraph) = LoopSpending.modelSteps(graph).filter { it.ext["model"].isNullOrBlank() }

    /**
     * The cloud models [graph] could use. Empty means everything stays on this phone. Where this phone
     * chooses for the steps that name none, every cloud model it may choose counts; a run nobody is watching
     * never gets one that way.
     */
    fun cloudModels(graph: BpmnGraph, models: List<ModelSpec> = models(), attended: Boolean = true): List<ModelSpec> {
        val chooses = container.chooser.ready() && open(graph).isNotEmpty()
        val named = LoopSpending.modelSteps(graph).filterNot { chooses && it.ext["model"].isNullOrBlank() }.mapNotNull { modelOf(it, models) }
        val chosen = if (chooses && attended) container.chooser.seats().filter { it.cloud }.mapNotNull { s -> models.firstOrNull { it.id == s.modelId } } else emptyList()
        return (named + chosen).filterNot { it.isOnDevice }.distinctBy { it.id }
    }

    /** The commands [graph] would run with [params] filled in, each with the project it runs in now. */
    fun commandsOf(graph: BpmnGraph, params: Map<String, String>): List<LoopCommand> = LoopCommands.of(graph, params, container.commandService::homeOf)

    /** Why these commands can't run on this phone at all, or null. */
    fun missingFor(commands: Collection<LoopCommand>): String? = LoopCommands.missing(commands, termuxReady())

    private fun termuxReady() = container.termuxTransport.readiness() == TermuxExecutionProvider.Readiness.Ready

    /** Every command [ask] may run: what the person said just now, and what is kept for the loop. */
    private fun allowed(ask: LoopAsk): Set<String> = container.loopCommandYes.keys(ask.loopId) + ask.commands.map { it.key }

    /** Why [graph] can't run with nobody watching, or null: a cloud model that nobody named for the step. */
    fun unnamedCloud(graph: BpmnGraph): String? {
        val models = models().sortedBy { !it.isOnDevice }
        val c = container.chooser.choices.value
        val chooses = container.chooser.ready()
        // Where this phone chooses, a run nobody watches gets no cloud model for a step that names none.
        return LoopSpending.unnamedCloud(graph, askFirst = c.on && c.askFirst) { n -> if (chooses && n.ext["model"].isNullOrBlank()) null else modelOf(n, models)?.let { it.id to !it.isOnDevice } }
    }

    /**
     * Has this phone choose a model for each step that names none, before the first one runs, and writes each
     * choice down. A cloud model it picked is asked about first, unless the person said not to; a no gives the
     * step to a model here.
     */
    private suspend fun chooseModels(ask: LoopAsk, record: LoopRunRecording, hold: suspend (LoopQuestion) -> Boolean): LoopAsk {
        val chooser = container.chooser
        if (!chooser.ready()) return ask
        val open = open(ask.graph).mapTo(HashSet()) { it.id }
        if (open.isEmpty()) return ask
        // Every step hands on what came before it, so a secret anywhere in the job goes to all of them.
        val secret = (listOf(ask.objective) + ask.params.values + ask.graph.nodes.flatMap { it.ext.values }).any(dev.fonebrew.domain.choose.WhoAnswers::holdsSecret) ||
            ask.graph.nodes.mapNotNull { it.ext[DocLoopKeys.DOC_ID] }.distinct().any { id ->
                container.documentStore.search(id)?.document?.sections.orEmpty().any { dev.fonebrew.domain.choose.WhoAnswers.holdsSecret(it.text) }
            }
        suspend fun choose(n: BpmnNode, stay: String?) = chooser.choose(
            ToAnswer("One step of a longer job. The job: ${ask.objective.take(600)}\nThe step: ${n.name}. ${n.ext["systemPrompt"].orEmpty()}", stayHere = stay, secretAlong = secret),
        )
        val steps = ask.graph.nodes.filter { it.id in open }
        val picked = steps.associateTo(HashMap()) { it.id to choose(it, if (ask.attended) null else "nobody is watching this run") }
        if (ask.attended && chooser.choices.value.askFirst) {
            for ((_, there) in steps.filter { picked[it.id]?.seat?.cloud == true }.groupBy { picked[it.id]!!.seat!!.modelId }) {
                val v = picked[there.first().id]!!
                val yes = hold(LoopQuestion.Cloud(v.seat!!.name, there.map { it.name.ifBlank { "a step" } }, v.why))
                record.note(RunEvent.Approval("cloud_model", "network", v.seat!!.name, if (yes) ApprovalDecision.ALLOWED_FOR_RUN else ApprovalDecision.REFUSED))
                if (!yes) there.forEach { picked[it.id] = choose(it, "you kept it on this phone") }
            }
        }
        return ask.copy(graph = ask.graph.copy(nodes = ask.graph.nodes.map { n ->
            val v = picked[n.id] ?: return@map n
            record.note(v.toChoice("the model for ${n.name.ifBlank { "a step" }}"))
            // With nobody for it the run ends here. Going on would give the step to the first model there is, which may be the one just refused.
            val seat = v.seat ?: error("Nobody could take ${n.name.ifBlank { "a step" }}. ${v.why}")
            n.copy(ext = n.ext + ("model" to seat.modelId))
        }))
    }

    /** Why the last run broke off, in words. */
    val said: String? get() = work.error

    /** Why [ask] can't start now, or null. */
    fun refusal(ask: LoopAsk): String? {
        val models = modelsFor(ask)
        return when {
            work.running -> "${work.name.ifBlank { "Another loop" }} is running. One runs at a time."
            models.isEmpty() && LoopSpending.modelSteps(ask.graph).isNotEmpty() -> "There is no model to run it."
            else -> LoopPurpose.refusal(ask.graph, ask.objective)
                ?: LoopCommands.refusal(commandsOf(ask.graph, ask.params), allowed(ask), termuxReady())
                ?: (if (ask.attended) null else unnamedCloud(ask.graph))
                ?: LoopSpending.refusal(cloudModels(ask.graph, models, ask.attended).map { it.displayName }, ask.budget?.maxSpendMinor, ask.noSpendLimit)
        }
    }

    /** Starts [ask] and says whether it did. [onEnd] hears how it went, null when it broke off. */
    fun start(ask: LoopAsk, onEnd: (GraphRunResult?) -> Unit = {}): Boolean {
        ask.loopId?.let { container.loopCommandYes.allow(it, ask.commands) }
        val no = refusal(ask)
        if (work.running) return false
        work.clear()
        work.owner = ask.owner; work.name = ask.name; work.budget = ask.budget
        if (no != null) { work.error = no; return false }
        // So the next run sheet can point out an address that wasn't there last time. The gate is GraphRunner's.
        if (ask.attended) egress.remember(ask.loopId, ask.confirmation.hosts)
        ask.loopId?.let(container.loopStore::get)?.let { container.loopStore.save(it.copy(lastRunAt = System.currentTimeMillis())) }
        work.running = true
        work.job = container.workScope.launch {
            var result: GraphRunResult? = null
            try { result = go(ask) } finally {
                work.running = false
                work.job = null
                GenerationService.stop(app, TAG)
                onEnd(result)
            }
        }
        return true
    }

    private suspend fun go(asked: LoopAsk): GraphRunResult? {
        // [refusal] has seen to it that every command has its yes, so none is asked about again halfway.
        val ask = asked.copy(confirmation = LoopCommands.confirming(asked.graph, asked.params, also = asked.confirmation))
        val runnable = modelsFor(ask)
        val fallback = runnable.firstOrNull()
        val jobId = container.backgroundJobs.start(ask.name.ifBlank { "Loop" }, TAG)
        GenerationService.start(app, TAG)
        val budget = ask.budget
        val record = LoopRunRecording(
            container.runRecords.begin(
                RunStart(
                    id = UUID.randomUUID().toString(), kind = RunKind.LOOP, title = ask.name.ifBlank { "Untitled loop" },
                    objective = ask.objective.takeIf { it.isNotBlank() }?.let { Words.of(it) },
                    app = "Fonebrew", appVersion = container.appVersion, startedAt = System.currentTimeMillis(),
                    limits = buildMap {
                        budget?.maxSteps?.let { put("max_steps", it.toLong()) }; budget?.maxTokensTotal?.let { put("max_tokens", it) }
                        budget?.maxWallMs?.let { put("max_ms", it) }; budget?.maxSpendMinor?.let { put("max_cost_minor", it) }
                    },
                ),
            ),
            identify = { id -> container.identify(runnable.of(id)) },
            currency = { container.pricingStore.currencyCode.value },
        )
        record.allowed(ask.confirmation)

        suspend fun hold(q: LoopQuestion): Boolean {
            container.backgroundJobs.waiting(jobId, true)
            return try { lettingGo({ on -> if (on) GenerationService.start(app, TAG) else GenerationService.stop(app, TAG) }) { work.ask(q) } } finally { container.backgroundJobs.waiting(jobId, false) }
        }

        return try {
            val policy = RecordingGatewayPolicy()
            val settled = chooseModels(ask, record, ::hold)
            val result = walk(settled, runnable, fallback, policy, record, ::hold)
            // A run the person stopped is kept like any other.
            withContext(NonCancellable) {
                record.finish(result)
                work.result = result
                work.ranNodeIds = result.steps.map { it.nodeId }.toSet()
                work.steps = result.steps
                keep(ask, result, runnable, fallback)
                for (choice in policy.recorded) {
                    container.delegationRecorder.record(kind = DelegationKind.GATEWAY_AUTO, chosenRef = choice.chosenEdgeRef, alternatives = choice.alternativeRefs)
                }
            }
            container.backgroundJobs.finish(jobId, failed = !result.reachedEnd)
            result
        } catch (e: CancellationException) {
            record.stopped()
            work.error = "You stopped it."
            keepWhatRan(ask, "stopped", runnable, fallback)
            container.backgroundJobs.finish(jobId, failed = true)
            null
        } catch (e: Throwable) {
            record.failed(e.message)
            work.error = dev.fonebrew.domain.net.Trouble.of(e, "It stopped because of a mistake inside Fonebrew. Try again.")
            keepWhatRan(ask, "error: ${e.message}", runnable, fallback)
            container.backgroundJobs.finish(jobId, failed = true)
            null
        }
    }

    private suspend fun walk(
        ask: LoopAsk, runnable: List<ModelSpec>, fallback: ModelSpec?, policy: RecordingGatewayPolicy, record: LoopRunRecording,
        hold: suspend (LoopQuestion) -> Boolean,
    ): GraphRunResult {
        // One engine for each model in a run: a cloud engine holds the usage of its own last answer.
        val engines = HashMap<String, InferenceEngine>()
        fun engineOf(spec: ModelSpec) = engines.getOrPut(spec.id) { container.engineProvider.engineFor(spec)!! }
        val generators = HashMap<String, EngineGenerator>()
        fun generatorOf(spec: ModelSpec) = generators.getOrPut(spec.id) { EngineGenerator(engineOf(spec), spec.modelPath, spec.contextWindow, whenFree = if (spec.isOnDevice) container::modelIsFree else null, markCut = true) }
        // How long the run stood still because Android had stopped work out of sight. It isn't the run's own time.
        var stood = 0L

        // Every document the steps work from, found before the first step: a run that would have to stop
        // halfway for a missing one does not start.
        val sources = HashMap<String, DocSearch>()
        for (n in ask.graph.nodes) {
            val docId = n.ext[DocLoopKeys.DOC_ID]?.takeIf { it !in sources } ?: continue
            sources[docId] = container.documentStore.search(docId)
                ?: error("This loop works from ${n.ext[DocLoopKeys.DOC_TITLE] ?: "a document"}, which isn't on this phone any more. Add it again and run it then.")
        }

        // Set when a step's model is chosen. The runner walks one step at a time, so these still name the
        // right one when it asks what the step used and cost.
        var engine: InferenceEngine? = null
        var spec: ModelSpec? = null
        val till = dev.fonebrew.domain.cost.Till()
        fun usage() = (engine as? CloudEngine)?.lastUsage?.takeIf { it.totalTokens > 0 }

        val course = LoopCourse(
            ask.objective,
            gate = if (ask.attended) CourseGate { hold(LoopQuestion.Course(it)) } else CourseGate.STOP,
            note = record::note,
            judge = { spec?.takeIf { container.agentChoices.state.value.askJudge }?.let { container.judgeFor(it, engineOf(it)) } },
        )

        return GraphRunner(
            generatorFor = { node ->
                val s = runnable.of(node.ext["model"]) ?: error("There is no model to run this step.")
                engine = engineOf(s); spec = s
                // A step made from a document answers from it: the passages it needs are looked up each time it runs.
                node.ext[DocLoopKeys.DOC_ID]?.let(sources::get)?.let { doc ->
                    GroundedGenerator(generatorOf(s), doc, DocLoopKeys.sections(node.ext), Grounding.budget(s.contextWindow, used = 900), ask.objective)
                } ?: generatorOf(s)
            },
            // The only way out to the network is OkHttp behind LoopHttpTransport (docs/design/loop-tools.md).
            tools = LoopTools.registry(
                transport = OkHttpLoopTransport(),
                searcher = { q, limit ->
                    val now = System.currentTimeMillis()
                    container.searchRepository.search(QueryParser.parse(q, now), now, limit).map { WorkspaceHit(it.doc.kind.name.lowercase(), it.doc.title, it.doc.snippet) }
                },
                commands = container.commandService.forLoop(allowed(ask)),
            ),
            // A cloud step costs what its provider says it used at the price the person set. Without a price it is unknown, never a guess.
            stepCost = StepCostResolver { _, _ -> StepPricing.price(isCloud = engine is CloudEngine, usage = usage(), tokenizerId = spec?.tokenizerId, book = container.pricingStore.book.value, till = till) },
            gatewayPolicy = policy,
            tokenCounter = { system, user, output ->
                val e = engine
                val said = usage()
                when {
                    e == null -> null
                    said != null -> StepTokens(said.inputTokens, said.outputTokens, estimated = false)
                    else -> {
                        val into = runCatching { e.countTokens("$system\n$user") }.getOrNull()
                        val out = runCatching { e.countTokens(output) }.getOrNull()
                        if (into != null && out != null) StepTokens(into.toLong(), out.toLong(), estimated = true) else null
                    }
                }
            },
            course = { step -> course.after(step, nameOf(ask.graph.node(step.nodeId), step.role)) },
            // Nobody saw a run sheet for a run that started by itself, so it asks when it gets there.
            now = { System.currentTimeMillis() - stood },
            mayGoOn = {
                // A run that started by itself has nobody to open the app for it, so it goes on for as long as it is let.
                if (ask.attended && container.backgroundTime.usedUp.value) {
                    val from = System.currentTimeMillis()
                    container.backgroundTime.whenAllowed()
                    stood += System.currentTimeMillis() - from
                }
            },
            reads = { node -> reads(node, runnable) },
            away = { node -> runnable.of(node.ext["model"])?.takeIf { !it.isOnDevice }?.displayName?.removePrefix("☁")?.trim() },
            // What a command prints or a search finds isn't known before the run, so no sheet can have asked about it.
            mayLeave = if (!ask.attended) null else { found ->
                hold(LoopQuestion.Key(found)).also { yes -> record.note(RunEvent.Approval("show_what_it_gave_back", "network", "${found.step}, to ${found.model}", if (yes) ApprovalDecision.ALLOWED_FOR_RUN else ApprovalDecision.REFUSED)) }
            },
            mayUse = if (ask.attended) null else { use -> hold(LoopQuestion.Step(use)).also { record.asked(use, it) } },
        ).run(
            graph = ask.graph, objective = ask.objective, params = ask.params, budget = ask.budget,
            onStep = { step -> work.steps = work.steps + step; record.step(step) },
            onEvent = follow(),
            confirmation = ask.confirmation,
        )
    }

    private fun nameOf(node: BpmnNode?, role: String) = node?.name?.ifBlank { null } ?: role

    /** Shows the run as it goes. Words arrive many times a second, so they are drawn at most every 80 ms and always before what follows. */
    private fun follow(): suspend (RunProgress) -> Unit {
        var pending: RunProgress.StepDelta? = null
        var drawn = 0L
        fun draw() {
            pending?.let { work.view = RunViewReducer.reduce(work.view, it) }
            pending = null
            drawn = System.currentTimeMillis()
        }
        return { ev ->
            if (ev is RunProgress.StepDelta) {
                val p = pending
                pending = if (p != null && p.stepIndex == ev.stepIndex) p.copy(text = p.text + ev.text, t = ev.t) else { draw(); ev }
                if (System.currentTimeMillis() - drawn >= 80) draw()
            } else {
                draw()
                work.view = RunViewReducer.reduce(work.view, ev)
            }
        }
    }

    /** The steps before the one that broke off were run and paid for, so they are kept and counted like any others. */
    private suspend fun keepWhatRan(ask: LoopAsk, why: String, runnable: List<ModelSpec>, fallback: ModelSpec?) = withContext(NonCancellable) {
        val steps = work.steps
        if (steps.isNotEmpty()) runCatching { keep(ask, GraphRunResult(steps, why, reachedEnd = false), runnable, fallback) }
    }

    /** Keeps the run in the tree with every step, and what it used in the ledger. */
    private suspend fun keep(ask: LoopAsk, result: GraphRunResult, runnable: List<ModelSpec>, fallback: ModelSpec?) {
        if (result.steps.isEmpty()) return
        val runId = UUID.randomUUID().toString()
        val nodes = GraphRunLog.toNodes(
            objective = ask.objective, result = result, loopRunId = runId, loopId = ask.loopId,
            now = System.currentTimeMillis(), idGen = { UUID.randomUUID().toString() },
        )
        nodes.forEach { container.repository.insert(it) }
        GraphRunLedger.toEntries(
            result = result, treeNodes = nodes, loopId = ask.loopId, runId = runId, projectId = null, timestampMillis = System.currentTimeMillis(),
            pricingBook = container.pricingStore.book.value, till = container.pricingStore.till("loop"),
            // A step that names no model ran on [fallback], and is priced as that one.
            resolveTokenizerId = { id -> (runnable.of(id) ?: fallback)?.tokenizerId },
        ).forEach { container.ledgerStore.append(it) }
        work.note = "Kept in Tree, with every step"
    }

    private companion object { const val TAG = "loop" }
}
