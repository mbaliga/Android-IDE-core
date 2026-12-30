package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind

/**
 * The free-form editing model behind the visual editor's Bricks palette (docs/build-plan.md,
 * Sprint 4): add/remove nodes, connect/disconnect edges, on an arbitrary graph — the pure
 * transforms the canvas drives, plus validation so an un-runnable graph is caught *materially*
 * before a run (THE LAW), not after. Each transform returns a new [BpmnGraph] (immutable; the
 * editor keeps undo for free). JVM-tested.
 */
object GraphEdit {

    /** Add a node; ids must be unique. */
    fun addNode(
        graph: BpmnGraph,
        id: String,
        kind: BpmnNodeKind,
        name: String = "",
        bounds: Bounds = Bounds(0.0, 0.0),
        ext: Map<String, String> = emptyMap(),
    ): BpmnGraph {
        require(graph.node(id) == null) { "duplicate node id: $id" }
        return graph.copy(nodes = graph.nodes + BpmnNode(id, kind, name, bounds, ext))
    }

    /** Remove a node and every edge touching it. */
    fun removeNode(graph: BpmnGraph, id: String): BpmnGraph = graph.copy(
        nodes = graph.nodes.filterNot { it.id == id },
        edges = graph.edges.filterNot { it.sourceId == id || it.targetId == id },
    )

    /** Connect two existing nodes with a (optionally labelled/conditioned) edge. */
    fun connect(
        graph: BpmnGraph,
        edgeId: String,
        sourceId: String,
        targetId: String,
        name: String? = null,
        condition: String? = null,
    ): BpmnGraph {
        require(graph.node(sourceId) != null) { "no such source: $sourceId" }
        require(graph.node(targetId) != null) { "no such target: $targetId" }
        require(graph.edges.none { it.id == edgeId }) { "duplicate edge id: $edgeId" }
        return graph.copy(edges = graph.edges + BpmnEdge(edgeId, sourceId, targetId, name, condition))
    }

    /** Remove an edge by id. */
    fun disconnect(graph: BpmnGraph, edgeId: String): BpmnGraph =
        graph.copy(edges = graph.edges.filterNot { it.id == edgeId })

    /**
     * [step] put last, so that a run gets to it just before it ends. Every way into the end goes through it from now on, each with its own
     * name and test, and a way that leads back stays as it is. With no end it follows wherever the steps run out, and in a loop that
     * only goes round it comes in before the way back.
     */
    fun addLast(graph: BpmnGraph, step: BpmnNode): BpmnGraph {
        require(graph.node(step.id) == null) { "duplicate node id: ${step.id}" }
        val start = graph.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }
        val order = if (start == null) graph.nodes else LoopForks.reach(graph, listOf(start.id), emptySet()).keys.mapNotNull(graph::node)
        val end = order.lastOrNull { it.kind == BpmnNodeKind.END_EVENT } ?: graph.nodes.lastOrNull { it.kind == BpmnNodeKind.END_EVENT }
        val into = if (end == null) emptyList() else graph.incoming(end.id).filter { way -> order.any { it.id == way.sourceId } }
        val loose = if (into.isNotEmpty()) emptyList() else order.filter { it.kind != BpmnNodeKind.END_EVENT && graph.outgoing(it.id).isEmpty() }
        // Nothing runs out and nothing ends, so the last step with one way on is where it turns back.
        val back = if (into.isNotEmpty() || loose.isNotEmpty()) null else order.lastOrNull { graph.outgoing(it.id).size == 1 }?.let { graph.outgoing(it.id).single() }
        val moved = into.map { it.id }.toSet() + listOfNotNull(back?.id)
        val ways = graph.edges.map { if (it.id in moved) it.copy(targetId = step.id) else it } +
            loose.map { BpmnEdge("e-${it.id}-${step.id}", it.id, step.id) } +
            listOfNotNull((back?.targetId ?: end?.id)?.let { BpmnEdge("e-${step.id}-$it", step.id, it) })
        return graph.copy(nodes = graph.nodes + step, edges = ways)
    }

    /** Where [from] has several ways on for when nothing else fits: a run only ever takes [taken], and [never] the others. */
    data class NeverTaken(val from: BpmnNode, val taken: BpmnEdge, val never: List<BpmnEdge>)

    /** Every place in [graph] with ways out that no run will take, as [ConditionGatewayPolicy] chooses. A fork takes all of its ways. */
    fun neverTaken(graph: BpmnGraph): List<NeverTaken> = graph.nodes.filter { it.kind != BpmnNodeKind.PARALLEL_GATEWAY }.mapNotNull { n ->
        val open = graph.outgoing(n.id).filter { it.condition.isNullOrBlank() && it.name?.trim()?.lowercase() !in ConditionGatewayPolicy.JUDGED }
        if (open.size < 2) return@mapNotNull null
        val taken = open.firstOrNull { it.condition == null } ?: open.first()
        NeverTaken(n, taken, open.filter { it !== taken })
    }

    /** Replace a node (e.g. after editing its name/prompt/model in a dialog). */
    fun updateNode(graph: BpmnGraph, node: BpmnNode): BpmnGraph {
        require(graph.node(node.id) != null) { "no such node: ${node.id}" }
        return graph.copy(nodes = graph.nodes.map { if (it.id == node.id) node else it })
    }

    /**
     * Validate a graph is runnable. Returns the problems (empty = runnable) so the editor can
     * show each one materially against the offending brick.
     */
    fun validate(graph: BpmnGraph): List<String> {
        val problems = ArrayList<String>()
        val starts = graph.nodes.count { it.kind == BpmnNodeKind.START_EVENT }
        val ends = graph.nodes.count { it.kind == BpmnNodeKind.END_EVENT }
        if (starts != 1) problems += "need exactly one start event (have $starts)"
        if (ends < 1) problems += "need at least one end event"

        // Dangling edges.
        for (e in graph.edges) {
            if (graph.node(e.sourceId) == null) problems += "edge ${e.id} has unknown source ${e.sourceId}"
            if (graph.node(e.targetId) == null) problems += "edge ${e.id} has unknown target ${e.targetId}"
        }

        // Tasks with no way in or out can never run / never complete.
        val taskKinds = setOf(
            BpmnNodeKind.TASK, BpmnNodeKind.USER_TASK, BpmnNodeKind.SERVICE_TASK,
            BpmnNodeKind.SCRIPT_TASK, BpmnNodeKind.BUSINESS_RULE_TASK, BpmnNodeKind.MANUAL_TASK,
            BpmnNodeKind.SEND_TASK, BpmnNodeKind.RECEIVE_TASK,
        )
        for (n in graph.nodes.filter { it.kind in taskKinds }) {
            if (graph.incoming(n.id).isEmpty()) problems += "task '${n.name.ifBlank { n.id }}' has no incoming flow"
            if (graph.outgoing(n.id).isEmpty()) problems += "task '${n.name.ifBlank { n.id }}' has no outgoing flow"
        }

        // The end must be reachable from the start.
        val start = graph.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }
        if (start != null && ends >= 1 && !reachesEnd(graph, start.id)) {
            problems += "no end event is reachable from the start"
        }
        return problems
    }

    fun isRunnable(graph: BpmnGraph): Boolean = validate(graph).isEmpty()

    private fun reachesEnd(graph: BpmnGraph, startId: String): Boolean {
        val seen = HashSet<String>()
        val stack = ArrayDeque<String>().apply { add(startId) }
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (!seen.add(id)) continue
            val node = graph.node(id) ?: continue
            if (node.kind == BpmnNodeKind.END_EVENT) return true
            graph.outgoing(id).forEach { stack.add(it.targetId) }
        }
        return false
    }
}

/**
 * The Bricks palette — the BPMN kinds the editor offers, with plain labels. (Aeon styling is
 * design-gated; this is just the vocabulary + ordering.) Mirrors the owner's Bricks cheat-sheet.
 */
object Bricks {
    data class Brick(val kind: BpmnNodeKind, val label: String)

    val palette: List<Brick> = listOf(
        Brick(BpmnNodeKind.START_EVENT, "Start"),
        Brick(BpmnNodeKind.TASK, "Expert"),
        Brick(BpmnNodeKind.EXCLUSIVE_GATEWAY, "Choice"),
        Brick(BpmnNodeKind.PARALLEL_GATEWAY, "Fan-out"),
        Brick(BpmnNodeKind.USER_TASK, "Ask you"),
        Brick(BpmnNodeKind.SERVICE_TASK, "Run a tool"),
        Brick(BpmnNodeKind.END_EVENT, "End"),
    )

    fun labelFor(kind: BpmnNodeKind): String =
        palette.firstOrNull { it.kind == kind }?.label ?: kind.element
}
