// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.thread

/**
 * **WP9** — turns a [ThreadGraph] (or a [ThreadDeltas.Diff] between two of them) into short,
 * descriptive remark strings: what the graph *is*, structurally, never what it *means*.
 *
 * THREAD_TOPOLOGY_PLAN.md's WP9 bullet calls this "descriptive tone — Orrery's anti-'overseer'
 * ruling." That ruling isn't itself restated anywhere in this repo (grepped `docs/` — no other
 * hit), so this file applies it as the plain-language reading, consistent with every other
 * "descriptive only" boundary this plan already enforces in code (binding constraint 3 /
 * CLAUDE.md rule 4, [DelegationEvent.outcome]'s KDoc, [ThreadChains]'s counts, [DelegationCounts]):
 * a remark states a **count or a structural fact** ("3 forks this session," "1 marker added") and
 * never a judgment, a "why," an imperative, or second-person framing that casts the observer as
 * watching *over* the user rather than reporting *back to* them ("you should," "you failed to,"
 * "you strayed") — that framing is exactly what "anti-overseer" reads as ruling out. If the
 * owner's actual Orrery ruling differs, this is flagged here as an assumption to revisit, not a
 * silent guess (CLAUDE.md rule 6).
 *
 * Pure string formatting, JVM-tested for both correctness (right counts) and tone (no banned
 * words) — [ObserverScriptTest] asserts the banned-word list holds structurally, not just by eye.
 * Callers ([dev.fonebrew.data.ThreadObserver] today; a future WP10 remark card) present these **on
 * request only** — this object has no push/notification surface of its own, matching the plan's
 * "remarks presented on request, never pushed."
 *
 * **Graph-wave lane B**: [describe] additionally reports [ThreadGraphAnalytics]'s decision-outcome
 * rollup, recorded branch-point ("hot path"), and orphaned-branch counts — the exact same
 * count-or-structural-fact discipline as every remark above, never a judgment about the branch
 * point's or the orphaned turn's significance. [ThreadObserver] stays inert by default and
 * change-no-defaults (see that class's own KDoc); this file's own defaults didn't change either.
 */
object ObserverScript {

    /** Second-person imperative/judgment words a remark must never contain (case-insensitive
     *  substring check) — the "anti-overseer" guard [ObserverScriptTest] enforces mechanically. */
    private val BANNED_WORDS = listOf(
        "you should", "you must", "you failed", "you strayed", "you need to", "you forgot",
        "warning", "alert", "overseer", "watching you", "why did you", "should have",
    )

    /** A snapshot description: structural counts only, oldest-to-newest order implied by nothing
     *  here (this is a summary, not a timeline — [describeDelta] is the timeline-flavored one). */
    fun describe(graph: ThreadGraph): List<String> {
        if (graph.nodes.isEmpty() && graph.edges.isEmpty()) {
            return listOf("No chats yet.")
        }
        val remarks = ArrayList<String>()
        val byKind = graph.nodes.groupingBy { it.kind }.eachCount()
        val messageCount = byKind[ThreadNodeKind.MESSAGE] ?: 0
        val forkCount = byKind[ThreadNodeKind.FORK_ROOT] ?: 0
        val spawnCount = byKind[ThreadNodeKind.SPAWN_ROOT] ?: 0
        val markerCount = byKind[ThreadNodeKind.MARKER] ?: 0
        val delegationCount = byKind[ThreadNodeKind.DELEGATION] ?: 0

        remarks += "${GraphWords.count(messageCount, "message")} in all your chats."
        if (forkCount > 0) remarks += "${GraphWords.count(forkCount, "chat")} forked from another."
        if (spawnCount > 0) remarks += "${GraphWords.count(spawnCount, "chat")} started from a message."
        if (markerCount > 0) remarks += "${GraphWords.count(markerCount, "marker")} placed: chapters, fresh starts and shortened chats."

        // Graph-wave lane B: the new descriptive facts ThreadGraphAnalytics computes — counts and
        // structure only, same anti-"overseer" tone as every remark above (no judgment, no "why").
        val rollup = ThreadGraphAnalytics.decisionOutcomeRollup(graph)
        if (rollup.decided > 0) remarks += GraphWords.leftToApp(rollup)
        else if (delegationCount > 0) remarks += "${GraphWords.count(delegationCount, "choice")} left to the app."
        val hotPathCount = ThreadGraphAnalytics.hotPaths(graph).size
        if (hotPathCount > 0) remarks += GraphWords.waysOn(hotPathCount)
        val orphanedCount = ThreadGraphAnalytics.orphanedBranches(graph).size
        if (orphanedCount > 0) remarks += GraphWords.ended(orphanedCount)
        return remarks
    }

    /** A between-two-snapshots description: only what actually changed, degree changes folded
     *  into one summary line rather than one line per node (a remark stays short). */
    fun describeDelta(delta: ThreadDeltas.Diff): List<String> {
        if (delta.isEmpty) return listOf("Nothing has changed since last time.")
        val remarks = ArrayList<String>()
        if (delta.addedNodes.isNotEmpty()) {
            remarks += "New: " + delta.addedNodes.groupingBy { it.kind }.eachCount().entries
                .joinToString(", ") { (kind, count) -> "$count ${GraphWords.kind(kind).lowercase()}" } + "."
        }
        if (delta.removedNodes.isNotEmpty()) remarks += "${GraphWords.count(delta.removedNodes.size, "thing")} no longer here."
        if (delta.addedEdges.isNotEmpty()) remarks += "${GraphWords.count(delta.addedEdges.size, "new link")}."
        if (delta.removedEdges.isNotEmpty()) remarks += "${GraphWords.count(delta.removedEdges.size, "link")} gone."
        if (delta.nodeDegreeChanges.isNotEmpty()) {
            remarks += "${GraphWords.count(delta.nodeDegreeChanges.size, "thing")} linked differently than before."
        }
        return remarks
    }
}
