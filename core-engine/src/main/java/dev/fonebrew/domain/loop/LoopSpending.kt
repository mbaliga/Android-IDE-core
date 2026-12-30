// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind

/** The rule that no loop reaches a cloud model without a limit on what it may spend, or "No limit" said in words. */
object LoopSpending {
    /** The steps a model carries out. */
    fun modelSteps(graph: BpmnGraph): List<BpmnNode> = graph.nodes.filter {
        when (it.kind) {
            BpmnNodeKind.START_EVENT, BpmnNodeKind.END_EVENT,
            BpmnNodeKind.EXCLUSIVE_GATEWAY, BpmnNodeKind.INCLUSIVE_GATEWAY, BpmnNodeKind.PARALLEL_GATEWAY -> false
            else -> !ToolNodes.isToolNode(it)
        }
    }

    /**
     * With nobody watching, why [graph] would use a cloud model that nobody named for the step, or null. A step
     * whose own model is gone falls to another one, and one that names none takes the first there is.
     * [askFirst]: the person wants to be asked before a cloud model is chosen for them. [runsOn] is the model a
     * step would run on by its id, and whether that is in the cloud.
     */
    fun unnamedCloud(graph: BpmnGraph, askFirst: Boolean, runsOn: (BpmnNode) -> Pair<String, Boolean>?): String? {
        for (n in modelSteps(graph)) {
            val (id, cloud) = runsOn(n) ?: continue
            val named = n.ext["model"]?.takeIf { it.isNotBlank() }
            if (!cloud || named == id) continue
            val step = n.name.ifBlank { "A step" }
            if (named != null) return "$step was set to a model that isn't here any more. Choose another for it, since nobody is there to ask before the cloud is used."
            if (askFirst) return "$step names no model. Choose one for it, since you want to be asked before the cloud is used and nobody is there to ask."
        }
        return null
    }

    /** Why a run may not start, or null. [cloudModels] are the names of the cloud models its steps would use. */
    fun refusal(cloudModels: Collection<String>, limitMinor: Long?, noLimit: Boolean): String? =
        if (cloudModels.isEmpty() || limitMinor != null || noLimit) null
        else "This loop uses ${cloudModels.distinct().joinToString(" and ")} in the cloud. Set the most it may spend, or choose No limit."
}
