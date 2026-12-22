// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.record.Sha

/**
 * Where a loop came from, kept in its start event. Whether somebody signed it is only ever this phone's own
 * finding: a file that claims it is not believed, and it holds for exactly the loop that was signed, so the
 * first change made here ends it.
 */
object LoopProvenance {
    const val KEY = "importedKey"
    const val SEAL = "importedSeal"
    private const val STATE = "importedSignatureState"
    private fun ours(key: String) = key.startsWith("imported")

    /** [graph] without anything it says about where it came from. For whatever arrives from outside, and whatever is sent out. */
    fun cleaned(graph: BpmnGraph): BpmnGraph = without(graph, ::ours)

    /** [graph] without a claim to be signed, and the rest left. For a copy of one's own loops that comes back. */
    fun unsigned(graph: BpmnGraph): BpmnGraph = without(graph) { it == KEY || it == SEAL || it == STATE }

    private fun without(graph: BpmnGraph, drop: (String) -> Boolean) =
        if (graph.nodes.none { n -> n.ext.keys.any(drop) }) graph
        else graph.copy(nodes = graph.nodes.map { n -> if (n.ext.keys.any(drop)) n.copy(ext = n.ext.filterKeys { !drop(it) }) else n })

    /** Stands for everything the loop does. Not where its steps are drawn, nor what is noted about its origin. */
    fun seal(graph: BpmnGraph, objective: String): String = Sha.hex(
        buildString {
            fun put(s: String?) { append(s?.length ?: -1).append(':').append(s.orEmpty()) }
            put(objective)
            for (n in graph.nodes.sortedBy { it.id }) {
                put(n.id); put(n.kind.name); put(n.name)
                for ((k, v) in n.ext.toSortedMap()) if (!ours(k) && k != "objective" && !k.startsWith("__autosave")) { put(k); put(v) }
            }
            for (e in graph.edges.sortedWith(compareBy({ it.sourceId }, { it.targetId }, { it.name.orEmpty() }))) { put(e.sourceId); put(e.targetId); put(e.name); put(e.condition) }
        },
    )

    sealed interface Signed {
        data class By(val key: String) : Signed
        data object ChangedSince : Signed
        data object No : Signed
    }

    fun signed(graph: BpmnGraph, objective: String): Signed {
        val ext = graph.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext.orEmpty()
        val key = ext[KEY] ?: return Signed.No
        return if (ext[SEAL] == seal(graph, objective)) Signed.By(key) else Signed.ChangedSince
    }
}
