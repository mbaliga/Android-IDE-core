// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.thread

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the graph of chats says to the person reading it. [ThreadGraphEdge.because] is written for
 * the record and names fields of it; here each kind of thing, and each link between two of them,
 * has plain words instead, and a message is called by how it begins and never by its id.
 */
object GraphWords {

    fun kind(kind: ThreadNodeKind): String = when (kind) {
        ThreadNodeKind.MESSAGE -> "Message"
        ThreadNodeKind.FORK_ROOT -> "Forked chat"
        ThreadNodeKind.SPAWN_ROOT -> "Chat started from a message"
        ThreadNodeKind.RUN_ROOT -> "Loop run"
        ThreadNodeKind.MARKER -> "Marker"
        ThreadNodeKind.DECISION -> "Decision"
        ThreadNodeKind.DELEGATION -> "Left to the app"
        ThreadNodeKind.COMMIT -> "Commit"
    }

    /** What the thing itself says. A message's words aren't in the graph, so [said] brings them. */
    fun says(node: ThreadGraphNode, said: String? = null): String? {
        val own = if (node.kind == ThreadNodeKind.DELEGATION) node.label?.let(::choice) else node.label
        return (own?.takeIf { it.isNotBlank() } ?: said)?.replace(WHITESPACE, " ")?.trim()?.ifEmpty { null }
    }

    /** A name to use in the middle of a sentence: how it begins, or what it is and when. */
    fun name(node: ThreadGraphNode?, said: String? = null, zone: ZoneId = ZoneId.systemDefault()): String {
        if (node == null) return "something no longer here"
        val words = says(node, said) ?: return "the ${kind(node.kind).replaceFirstChar { it.lowercase() }} of ${time(node.at, zone)}"
        return "\u201C${if (words.length > NAME_LENGTH) words.take(NAME_LENGTH).trimEnd() + "\u2026" else words}\u201D"
    }

    fun time(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault()).format(at.atZone(zone))

    /** One link, as a sentence about the two things it joins. */
    fun link(kind: ThreadEdgeKind, from: String, to: String): String = when (kind) {
        ThreadEdgeKind.REPLY -> "$to follows $from"
        ThreadEdgeKind.FORK -> "$to was forked from $from"
        ThreadEdgeKind.SPAWN -> "$to was started from $from"
        ThreadEdgeKind.LINEAGE -> "$from shows that its chat came from $to"
        ThreadEdgeKind.MARKER_ANCHOR -> "$from marks $to"
        ThreadEdgeKind.DECISION_ANCHOR -> "$from was decided at $to"
        ThreadEdgeKind.DELEGATION_ANCHOR -> "$from was left to the app at $to"
        ThreadEdgeKind.COMMIT_ANCHOR -> "$to was committed from $from"
        ThreadEdgeKind.HOT_PATH -> "$from and $to both follow the same message"
    }.replaceFirstChar { it.uppercase() }

    fun linkKind(kind: ThreadEdgeKind): String = when (kind) {
        ThreadEdgeKind.REPLY -> "Next message"
        ThreadEdgeKind.FORK -> "Fork"
        ThreadEdgeKind.SPAWN -> "New chat from a message"
        ThreadEdgeKind.LINEAGE -> "Where a chat came from"
        ThreadEdgeKind.MARKER_ANCHOR -> "Marker"
        ThreadEdgeKind.DECISION_ANCHOR -> "Decision"
        ThreadEdgeKind.DELEGATION_ANCHOR -> "Left to the app"
        ThreadEdgeKind.COMMIT_ANCHOR -> "Commit"
        ThreadEdgeKind.HOT_PATH -> "Two ways on"
    }

    /** How the app knows about a link: it was kept as it happened, or worked out afterwards. */
    fun known(derivation: EdgeDerivation?): String = when (derivation) {
        EdgeDerivation.EXTRACTED -> "Kept when it happened."
        EdgeDerivation.INFERRED -> "Worked out from the shape of the chat, not kept when it happened."
        null -> "From before the app noted how it knows a link."
    }

    fun outcome(outcome: DelegationOutcome): String = when (outcome) {
        DelegationOutcome.PENDING -> "Not settled yet"
        DelegationOutcome.KEPT -> "You kept it"
        DelegationOutcome.REVERTED -> "You undid it"
    }

    /** The graph in numbers. A count of nothing is left out, so an empty list means nothing to count. */
    fun numbers(rollup: ThreadGraphAnalytics.DecisionOutcomeRollup, waysOn: Int, ended: Int): List<String> = buildList {
        if (rollup.decided > 0) add(leftToApp(rollup))
        if (waysOn > 0) add(waysOn(waysOn))
        if (ended > 0) add(ended(ended))
    }

    fun leftToApp(r: ThreadGraphAnalytics.DecisionOutcomeRollup): String =
        "${count(r.decided, "choice")} left to the app: ${r.kept} kept, ${r.reverted} undone, ${r.pending} not settled."

    fun waysOn(n: Int): String = "${count(n, "message")} went on in more than one way."

    fun ended(n: Int): String = "${count(n, "branch", "branches")} ended with no answer and no decision marked."

    fun count(n: Int, one: String, many: String = one + "s"): String = "$n ${if (n == 1) one else many}"

    /** A choice left to the app is kept under a code name. One this version doesn't know has no words. */
    private fun choice(code: String): String? = when (code) {
        DelegationKind.MODEL_PICK_BRANCH.name -> "Which model answers"
        DelegationKind.COUNCIL_AUTOMERGE.name -> "Joining several answers into one"
        DelegationKind.GATEWAY_AUTO.name -> "Which way a loop goes"
        DelegationKind.AUTO_DEFAULT.name -> "Going with what was suggested"
        else -> null
    }

    private const val NAME_LENGTH = 48
    private val WHITESPACE = Regex("\\s+")
}
