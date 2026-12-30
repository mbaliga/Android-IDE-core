// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.Till
import dev.fonebrew.domain.cost.UsageReport
import dev.fonebrew.domain.docs.DocLoopKeys
import dev.fonebrew.domain.docs.roughTokens
import dev.fonebrew.domain.council.Generator

/** What a trial needs to know about the model a step would use. */
data class TrialModel(val name: String, val onDevice: Boolean, val tokenizerId: String?)

/**
 * A run with nothing real in it: the same walk, the same words to each step, but stand-in answers instead
 * of a model and no tool called. It shows where the loop would go and what each step would be told.
 */
data class LoopTrial(
    val steps: List<Step>,
    /** How the walk ended, in the runner's own words, and whether that was the loop's end. */
    val ended: String,
    val reachedEnd: Boolean,
    val worst: Worst,
) {
    data class Step(
        val name: String,
        /** Null for a tool. */
        val model: TrialModel?,
        /** What the model would be told to be and to do, and what it would be given. */
        val instructions: String = "",
        val given: String = "",
        val tool: ToolUse? = null,
        /** The document this step would look things up in. */
        val document: String? = null,
    )

    /** The longest it can go, taking every way back it is offered. */
    data class Worst(
        val steps: Int,
        val cloudSteps: Int,
        /** In the smallest unit of the person's currency; null when a model's price isn't known. */
        val costMinor: Long?,
        /** True when nothing but the limit on steps would end it. */
        val endsOnlyAtLimit: Boolean,
    )

    companion object {
        const val HARD_CAP = 24
        /** How long an answer is taken to be when a cost is worked out: about 700 words. */
        const val ANSWER_TOKENS = 1_000

        suspend fun of(
            graph: BpmnGraph,
            objective: String,
            filled: Map<String, String>,
            tools: LoopToolRegistry,
            modelOf: (BpmnNode) -> TrialModel?,
            prices: PricingBook,
            /** Tokens of a document a step reads besides what it is given. */
            readsBesides: (BpmnNode) -> Int = { 0 },
            maxSteps: Int? = null,
            /** How much of the run so far a step's model can be given; null for all of it. */
            reads: (BpmnNode) -> Int? = { null },
        ): LoopTrial {
            val cap = minOf(maxSteps ?: HARD_CAP, HARD_CAP)
            // What isn't filled in yet is shown by its name, so a trial can come before the answers.
            val params = LoopParams.missing(graph, objective, filled).associateWith { it } + filled
            val plan = RunPlan.of(graph, tools, params)
            val told = HashMap<Int, Pair<String, String>>()
            val good = walk(graph, objective, params, tools, plan, Ways(graph, longest = false), cap, reads, { "APPROVE\n[what ${it.name.ifBlank { it.id }} answers]" }) { i, _, s, u -> told[i] = s to u }
            val steps = good.steps.map { s ->
                val node = graph.node(s.nodeId)
                Step(
                    name = node?.name?.ifBlank { null } ?: s.role,
                    model = if (s.isTool) null else node?.let(modelOf),
                    instructions = told[s.index]?.first.orEmpty(), given = told[s.index]?.second.orEmpty(),
                    tool = if (s.isTool) plan.toolUses.firstOrNull { it.nodeId == s.nodeId } else null,
                    document = node?.ext?.get(DocLoopKeys.DOC_TITLE),
                )
            }

            var cloud = 0
            var cost: Long? = 0
            val till = Till()
            val filler = "x".repeat((ANSWER_TOKENS * 3.6).toInt())
            val long = walk(graph, objective, params, tools, plan, Ways(graph, longest = true), cap, reads, { filler }) { _, node, s, u ->
                val m = modelOf(node)
                if (m != null && !m.onDevice) {
                    cloud++
                    val id = m.tokenizerId
                    cost = cost?.let { sum ->
                        if (id == null || !prices.isExplicit(id)) null
                        else sum + till.take(UsageReport((roughTokens(s) + roughTokens(u) + readsBesides(node)).toLong(), ANSWER_TOKENS.toLong()), prices.priceFor(id))
                    }
                }
            }
            // It is the most it can cost, so a part of a cent counts as a whole one.
            if (till.hasOver) cost = cost?.plus(1)
            return LoopTrial(steps, good.stoppedBecause, good.reachedEnd, Worst(long.steps.size, cloud, cost, !long.reachedEnd && long.steps.size >= cap))
        }

        private suspend fun walk(
            graph: BpmnGraph, objective: String, params: Map<String, String>, tools: LoopToolRegistry, plan: RunPlan, ways: GatewayPolicy, cap: Int, reads: (BpmnNode) -> Int?,
            answer: (BpmnNode) -> String, told: (Int, BpmnNode, String, String) -> Unit,
        ): GraphRunResult {
            var n = 0
            return GraphRunner(
                generatorFor = { node -> Generator { system, user -> told(n, node, system, user); answer(node) } },
                gatewayPolicy = ways,
                tools = LoopToolRegistry(tools.all.map(::StandIn)),
                reads = reads,
            ).run(graph, objective, hardCap = cap, params = params, onStep = { n++ }, confirmation = RunConfirmation.accepting(plan))
        }
    }

    /** The tool's own words and addresses, without ever calling it. */
    private class StandIn(tool: LoopTool) : LoopTool by tool {
        override suspend fun invoke(args: Map<String, String>): ToolOutcome = ToolOutcome.Ok("[what it finds]")
    }

    /**
     * Picks a way on where the loop forks. A stand-in answer can't be judged, so the short walk takes the way
     * that ends soonest, and the long one goes back whenever it can.
     */
    private class Ways(private val graph: BpmnGraph, private val longest: Boolean) : GatewayPolicy {
        override fun choose(node: BpmnNode, lastOutput: String, outgoing: List<BpmnEdge>): BpmnEdge? {
            if (outgoing.size < 2) return outgoing.firstOrNull()
            if (!longest) return outgoing.minByOrNull { toEnd(it.targetId) }
            return outgoing.firstOrNull { leadsBack(it.targetId, node.id) } ?: outgoing.maxByOrNull { furthest(it.targetId, HashSet()) }
        }

        private fun next(id: String) = graph.outgoing(id).map { it.targetId }

        private fun toEnd(from: String): Int {
            val seen = hashSetOf(from)
            var ring = listOf(from)
            var steps = 0
            while (ring.isNotEmpty()) {
                if (ring.any { graph.node(it)?.kind == BpmnNodeKind.END_EVENT }) return steps
                ring = ring.flatMap(::next).filter(seen::add)
                steps++
            }
            return Int.MAX_VALUE
        }

        private fun leadsBack(from: String, to: String): Boolean {
            val seen = HashSet<String>()
            val todo = ArrayDeque(listOf(from))
            while (todo.isNotEmpty()) {
                val id = todo.removeFirst()
                if (id == to) return true
                if (seen.add(id)) todo += next(id)
            }
            return false
        }

        private fun furthest(from: String, on: HashSet<String>): Int {
            if (!on.add(from)) return 0
            val far = next(from).maxOfOrNull { furthest(it, on) } ?: 0
            on.remove(from)
            return far + 1
        }
    }
}
