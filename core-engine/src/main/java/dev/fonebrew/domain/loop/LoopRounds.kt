// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNodeKind

/**
 * A way out that counts how often the loop has been round. `round < rounds` goes round again while there are rounds
 * left, and `round == rounds` goes on once there are none. What is counted is called whatever the loop calls it. The
 * limit is a number, or the name of one that the loop keeps on its start.
 */
data class RoundCount(val name: String, val limit: String, val again: Boolean) {
    /** The limit as a number: written out, given for this run, or kept on the start. */
    fun most(given: Map<String, String>): Int? = (limit.toIntOrNull() ?: given[limit]?.trim()?.toIntOrNull())?.coerceAtLeast(1)

    companion object {
        /** How often to go round when the loop names a limit that is nowhere to be found. */
        const val USUAL = 3

        fun parse(raw: String?): RoundCount? {
            // `length<5` is a test on the answer, and those come first.
            if (raw == null || ConditionSyntax.parse(raw) != null) return null
            val again = '<' in raw
            val parts = if (again) raw.split('<') else raw.split("==")
            if (parts.size != 2) return null
            val (name, limit) = parts.map { it.trim() }
            if (!isName(name) || name == "length" || !(isName(limit) || (limit.length in 1..4 && limit.all { it in '0'..'9' }))) return null
            return RoundCount(name, limit, again)
        }

        /**
         * Whether a run counts by [condition], one of the ways out of a step whose conditions are [among]. `==` alone counts nothing: `evaluation == success`
         * compares two words. It takes a way that goes round by the same limit, or by one that is a number or [given].
         */
        fun counts(condition: String?, among: List<String?>, given: Map<String, String> = emptyMap()): Boolean {
            val c = parse(condition) ?: return false
            val again = among.mapNotNull(::parse).filter { it.again }
            return c.again || again.any { c.most(given) != null || it.limit == c.limit }
        }

        private fun isName(s: String) = s.length in 1..40 && s[0].isLetter() && s.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    }
}

/** Counts the rounds of one run, at each step that has a way out which goes by them. */
internal class LoopRounds(private val graph: BpmnGraph, params: Map<String, String>) {
    private val given = graph.nodes.firstOrNull { it.kind == BpmnNodeKind.START_EVENT }?.ext.orEmpty() + params
    private val been = HashMap<String, Int>()

    /** The ways [open] now that a round is over, and [because] for when the count alone decides. */
    class Round(val open: List<BpmnEdge>, val limit: Int, private val again: Set<String>, private val counted: Set<String>, private val done: String) {
        fun goesAgain(e: BpmnEdge?) = e != null && e.id in again
        fun because(e: BpmnEdge): String? = if (e.id !in counted && open.size > 1) null else "$done was done, so it ${if (goesAgain(e)) "went round again" else "went on"}."
    }

    /** Called each time the run comes to [id]; null when none of its [ways] goes round by a count. */
    fun at(id: String, ways: List<BpmnEdge>): Round? {
        val limits = limits(ways) ?: return null
        val k = (been[id] ?: 0) + 1
        been[id] = k
        val (first, most) = limits.values.first { it.first.again }
        val holds = limits.filterValues { (c, n) -> if (c.again) k < n else k >= n }.keys.mapTo(HashSet()) { it.id }
        val counted = limits.keys.mapTo(HashSet()) { it.id }
        val open = ways.filter { it.id !in counted || it.id in holds }
            // One whose count holds is what is left when no test on the answer fits, so it takes the place of "otherwise".
            .filterNot { holds.isNotEmpty() && it.id !in counted && isOtherwise(it) }
            .map { if (it.id in holds) it.copy(condition = null) else it }
        val one = if (first.name.endsWith("s") && !first.name.endsWith("ss")) first.name.dropLast(1) else first.name
        return Round(open, most, limits.filterValues { it.first.again }.keys.mapTo(HashSet()) { it.id }, counted, "$one ${minOf(k, most)} of $most")
    }

    /** The loop has gone on from [id], so if it ever comes back there it counts from the start. */
    fun leave(id: String) { been.remove(id) }

    private fun limits(ways: List<BpmnEdge>): Map<BpmnEdge, Pair<RoundCount, Int>>? {
        val counts = ways.mapNotNull { e -> RoundCount.parse(e.condition)?.let { e to it } }
        val again = counts.filter { it.second.again }.associate { (_, c) -> c.limit to (c.most(given) ?: RoundCount.USUAL) }
        if (again.isEmpty()) return null
        return counts.mapNotNull { (e, c) -> (c.most(given) ?: again[c.limit])?.let { e to (c to it) } }.toMap()
    }

    // A fork takes all of its ways, so it counts nothing.
    private val rounds = graph.nodes.filter { n -> graph.outgoing(n.id).let { (n.kind != BpmnNodeKind.PARALLEL_GATEWAY || it.size < 2) && limits(it) != null } }.associate { gate ->
        val back = graph.outgoing(gate.id).filter { RoundCount.parse(it.condition)?.again == true }.map { it.targetId }
        gate.id to LoopForks.reach(graph, back, setOf(gate.id)).keys.filterTo(HashSet()) { gate.id in LoopForks.reach(graph, listOf(it), emptySet()) }
    }

    /** The steps of the round that [gate] counts. */
    fun of(gate: String): Set<String> = rounds[gate].orEmpty()

    /** Every step that is in a round some way counts. */
    val counted: Set<String> = rounds.values.flatten().toSet()

    private fun isOtherwise(e: BpmnEdge) = e.condition.isNullOrBlank() && e.name?.trim()?.lowercase() !in ConditionGatewayPolicy.JUDGED

    /** The steps that go round as often as the count says, whatever they answer. Saying the same twice there is no sign of being lost. */
    val planned: Set<String> by lazy {
        fun byCountAlone(id: String) = graph.outgoing(id).let { ways -> limits(ways)?.size == ways.size }
        val out = HashSet<String>()
        for ((gate, round) in rounds) {
            if (!byCountAlone(gate)) continue
            // A choice inside the round that goes by the answers may still go in circles, so that one is watched.
            if (round.all { id -> id == gate || graph.outgoing(id).size < 2 || graph.node(id)?.kind == BpmnNodeKind.PARALLEL_GATEWAY || byCountAlone(id) }) out += round
        }
        out
    }
}
