// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNodeKind

/** Where a parallel fork's branches come together again, read off the drawing. */
internal object LoopForks {
    /**
     * The first place that the branches out of [fork] have in common, or null when they never meet. It needn't be a
     * gateway: a step that two branches lead to waits for both. A branch may miss it and end by itself. [until] are the
     * places where the walk around this fork stops, so nothing past them is looked at.
     */
    fun join(graph: BpmnGraph, fork: String, until: Set<String>): String? {
        val branches = graph.outgoing(fork).map { reach(graph, listOf(it.targetId), until + fork) }
        return graph.nodes.filter { it.kind != BpmnNodeKind.END_EVENT && it.id != fork }
            .associate { n -> n.id to branches.mapNotNull { it[n.id] } }
            .filterValues { it.size > 1 }
            .entries.minWithOrNull(compareBy({ -it.value.size }, { it.value.sum() }))?.key
    }

    /** Everything that can be got to from [from], and how many ways on it is. Nothing is followed past [until]. */
    fun reach(graph: BpmnGraph, from: List<String>, until: Set<String>): Map<String, Int> {
        val far = LinkedHashMap<String, Int>()
        val todo = ArrayDeque(from.distinct())
        todo.forEach { far[it] = 0 }
        while (todo.isNotEmpty()) {
            val id = todo.removeFirst()
            if (id in until) continue
            for (e in graph.outgoing(id)) if (e.targetId !in far) { far[e.targetId] = far.getValue(id) + 1; todo += e.targetId }
        }
        return far
    }
}
