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

    /** Why a run may not start, or null. [cloudModels] are the names of the cloud models its steps would use. */
    fun refusal(cloudModels: Collection<String>, limitMinor: Long?, noLimit: Boolean): String? =
        if (cloudModels.isEmpty() || limitMinor != null || noLimit) null
        else "This loop uses ${cloudModels.distinct().joinToString(" and ")} in the cloud. Set the most it may spend, or choose No limit."
}
