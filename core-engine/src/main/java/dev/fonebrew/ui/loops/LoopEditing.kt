// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.GraphEdit
import dev.fonebrew.domain.loop.KeptDraft
import dev.fonebrew.domain.loop.printOf
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopPurpose
import dev.fonebrew.domain.loop.ToolNodes
import java.util.UUID

/* What the loop editor holds, and how it gets there from a saved loop or a draft that was kept. */

/** An editor node: a BPMN kind + free position + (for tasks) its own instructions and model. */
internal data class LoopNode(
    val id: String,
    val kind: BpmnNodeKind,
    val label: String,
    val role: String = "",
    val xPx: Float,
    val yPx: Float,
    val systemPrompt: String = "",
    val modelId: String? = null,
    /** Whatever else the file said about it, chiefly where the loop came from. Carried through untouched,
     *  so changing and saving a loop never drops it. */
    val provenanceExt: Map<String, String> = emptyMap(),
)

internal val LoopNode.isTool: Boolean get() = kind == BpmnNodeKind.SERVICE_TASK && !provenanceExt[ToolNodes.EXT_TOOL].isNullOrBlank()

/** A way from one step to another. [label] names the way out of a choice, [condition] says when it is taken:
 *  one of the tests [dev.fonebrew.domain.loop.ConditionSyntax] knows, or nothing. */
internal data class LoopEdge(val from: String, val to: String, val label: String? = null, val condition: String? = null) {
    val accent: Boolean get() = label != null && !label.equals("else", ignoreCase = true)
}

/** Everything about a loop that editing can change. */
internal data class LoopDraft(val nodes: List<LoopNode>, val edges: List<LoopEdge>, val objective: String)

/** Where a saved loop keeps what it is for: the start event, beside its provenance. */
internal const val EXT_OBJECTIVE = LoopPurpose.KEY

/** Saved positions carry no screen size, so a loop drawn elsewhere can land with its steps on top of
 *  each other. Spreads them until none overlap and leaves a loop that already fits alone. */
internal fun spaced(nodes: List<LoopNode>, density: Float): List<LoopNode> {
    val factor = LoopSpacing.factor(nodes.map { it.xPx to it.yPx }, 172f * density, 88f * density)
    return if (factor == 1f) nodes else nodes.map { it.copy(xPx = it.xPx * factor, yPx = it.yPx * factor) }
}

/** Editor graph → BPMN (positions + per-node prompt/model travel in extension elements). */
internal val NAMED_EXT_KEYS = setOf("systemPrompt", "model", "role")

internal fun toBpmnGraph(id: String, name: String, nodes: List<LoopNode>, edges: List<LoopEdge>): BpmnGraph =
    BpmnGraph(
        id = id, name = name,
        nodes = nodes.map { n ->
            BpmnNode(
                id = n.id, kind = n.kind, name = n.label,
                bounds = Bounds(n.xPx.toDouble(), n.yPx.toDouble()),
                // Named fields first, then whatever carried through unrecognised (a distilled
                // loop's provenance) — named fields win if a key somehow collides.
                ext = n.provenanceExt + buildMap {
                    if (n.systemPrompt.isNotBlank()) put("systemPrompt", n.systemPrompt)
                    n.modelId?.let { put("model", it) }
                    if (n.role.isNotBlank()) put("role", n.role)
                },
            )
        },
        edges = edges.mapIndexed { i, e -> BpmnEdge(id = "edge-$i", sourceId = e.from, targetId = e.to, name = e.label, condition = e.condition) },
    )

internal fun fromBpmnNodes(g: BpmnGraph): List<LoopNode> = g.nodes.map { b ->
    LoopNode(
        id = b.id, kind = b.kind, label = b.name, role = b.ext["role"].orEmpty(),
        xPx = b.bounds.x.toFloat(), yPx = b.bounds.y.toFloat(),
        systemPrompt = b.ext["systemPrompt"].orEmpty(), modelId = b.ext["model"],
        provenanceExt = b.ext.filterKeys { it !in NAMED_EXT_KEYS },
    )
}

internal fun fromBpmnEdges(g: BpmnGraph): List<LoopEdge> =
    g.edges.map { LoopEdge(it.sourceId, it.targetId, it.name, it.condition) }

internal fun isEvent(kind: BpmnNodeKind) = kind == BpmnNodeKind.START_EVENT || kind == BpmnNodeKind.END_EVENT

/** What a step is called before anyone names it. */
internal fun newStepName(kind: BpmnNodeKind): String = when (kind) {
    BpmnNodeKind.START_EVENT -> "Start"
    BpmnNodeKind.END_EVENT -> "End"
    BpmnNodeKind.EXCLUSIVE_GATEWAY -> "Choice"
    BpmnNodeKind.SERVICE_TASK -> "Tool"
    else -> "New step"
}

/** A new loop: what goes in, one step, what comes out. */
internal fun blankDraft(density: Float, modelId: String?) = LoopDraft(
    listOf(
        LoopNode("start", BpmnNodeKind.START_EVENT, "Start", xPx = 40f * density, yPx = 150f * density),
        LoopNode("step-1", BpmnNodeKind.TASK, "First step", "worker", 170f * density, 120f * density, "", modelId),
        LoopNode("end", BpmnNodeKind.END_EVENT, "End", xPx = 420f * density, yPx = 150f * density),
    ),
    listOf(LoopEdge("start", "step-1"), LoopEdge("step-1", "end")), "",
)

/** [d] with a new step [id] just before its end, joined up as [GraphEdit.addLast] does it. The end, and what is beside it, makes room. */
internal fun withLast(d: LoopDraft, id: String, density: Float): LoopDraft {
    val step = LoopNode(id, BpmnNodeKind.TASK, newStepName(BpmnNodeKind.TASK), xPx = 0f, yPx = 0f)
    val graph = GraphEdit.addLast(toBpmnGraph("", "", d.nodes, d.edges), BpmnNode(id, step.kind, step.label))
    val end = graph.outgoing(id).mapNotNull { way -> d.nodes.firstOrNull { it.id == way.targetId && it.kind == BpmnNodeKind.END_EVENT } }.firstOrNull()
    val apart = 190f * density
    val last = d.nodes.maxByOrNull { it.xPx }
    val nodes = if (end == null) d.nodes + step.copy(xPx = last?.let { it.xPx + apart } ?: (40f * density), yPx = last?.yPx ?: (150f * density))
    else d.nodes.map { if (it.xPx >= end.xPx) it.copy(xPx = it.xPx + apart) else it } + step.copy(xPx = end.xPx, yPx = end.yPx - 7f * density)
    return d.copy(nodes = nodes, edges = fromBpmnEdges(graph))
}

private fun read(xml: String?): BpmnGraph? = xml?.let { runCatching { BpmnArchive.read(it) }.getOrNull() }

/** A saved loop as the editor shows it, or null when it can't be read. */
internal fun Loop.toDraft(density: Float): LoopDraft? = read(bpmnXml)?.let { g ->
    LoopDraft(
        spaced(fromBpmnNodes(g), density), fromBpmnEdges(g),
        g.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext?.get(EXT_OBJECTIVE).orEmpty(),
    )
}

private fun KeptDraft.toDraft(): LoopDraft? = read(bpmnXml)?.let { LoopDraft(fromBpmnNodes(it), fromBpmnEdges(it), objective) }

/** The other way: what is on screen, to be kept. */
internal fun LoopDraft.keep(key: String, loopId: String?, name: String, asSaved: LoopDraft?, at: Long, base: String? = null) =
    KeptDraft(key, loopId, name, objective, BpmnArchive.write(toBpmnGraph(key, name, nodes, edges)), this != asSaved, at, base)

/** A loop placed in the editor. [before] is what undo goes back to, and what Save would change; null for one that came from outside. */
internal class Placed(
    val loopId: String?,
    /** Stands in for an id until the loop is saved. */
    val token: String,
    val name: String,
    val now: LoopDraft,
    val before: LoopDraft?,
    /** [printOf] the saved loop as it was when this was opened from it. */
    val base: String? = null,
) {
    val changed: Boolean get() = now != before

    companion object {
        fun blank(density: Float, modelId: String?) = blankDraft(density, modelId).let { Placed(null, UUID.randomUUID().toString(), "New loop", it, it) }

        fun saved(loop: Loop, density: Float): Placed? = loop.toDraft(density)?.let { Placed(loop.id, UUID.randomUUID().toString(), loop.name, it, it, printOf(loop.bpmnXml)) }

        /** [kept] as it was left, with the saved loop, or a blank one, a single undo away. [saved] finds the loop it is a change to. */
        fun kept(kept: KeptDraft, saved: (String) -> Loop?, density: Float, modelId: String?): Placed? {
            val loop = kept.loopId?.let(saved)
            if (loop != null && !kept.changed) return saved(loop, density)
            val now = kept.toDraft() ?: return null
            val before = when {
                loop != null -> loop.toDraft(density)
                kept.changed -> blankDraft(density, modelId)
                else -> now
            }
            return Placed(loop?.id, if (loop == null) kept.key else UUID.randomUUID().toString(), kept.name, now, before, kept.base ?: printOf(loop?.bpmnXml))
        }
    }
}
