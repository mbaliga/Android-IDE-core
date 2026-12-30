// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import dev.fonebrew.contracts.loops.SideEffectClass
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.loop.ConditionSyntax
import dev.fonebrew.domain.loop.GraphRunner
import dev.fonebrew.domain.loop.LoopBudget
import dev.fonebrew.domain.loop.LoopCondition
import dev.fonebrew.domain.loop.LoopProvenance
import dev.fonebrew.domain.loop.RoundCount
import dev.fonebrew.domain.loop.StepPricing
import dev.fonebrew.domain.loop.ToolSideEffect
import dev.fonebrew.domain.loop.ToolWords

/** One way between two steps, as the sheet of either of them lists it. [canChange] is false where nothing decides when it is taken. */
internal data class StepWay(val edge: LoopEdge, val words: String, val canChange: Boolean)

/** What the loop pages say, kept apart from them so that it can be tested. */
internal object LoopWords {
    /** What a fork is, where a choice would say that it is one. */
    const val ALL_OF_THESE = "All of these"

    /** Why a run ended, from the runner's own note. */
    fun ended(reason: String): String = when {
        reason == "reached end" -> "✓ Reached the end"
        reason == "cancelled" -> "You stopped it"
        reason.startsWith("hit step cap") -> "Stopped at the most steps a run may take"
        reason == "budget:tokens" -> "Stopped at your limit on tokens"
        reason == "budget:steps" -> "Stopped at your limit on steps"
        reason == "budget:wall" -> "Stopped at your limit on time"
        reason == "budget:spend" -> "Stopped at your limit on spending"
        reason == StepPricing.UNKNOWN_STOP_REASON -> "Stopped, because what a step cost isn't known and you had set a limit on spending"
        reason == "no outgoing edge" -> "Stopped where the steps ran out"
        reason.startsWith("unsupported in this version") -> "Not run. A step needs something this version can't do"
        reason.startsWith("egress not confirmed") -> "Not run. It would have reached something you hadn't said yes to"
        reason.startsWith("missing params:") -> "Not run. It still needs ${reason.removePrefix("missing params:").trim()}"
        reason.startsWith(GraphRunner.OFF_COURSE) -> "Left its course: ${reason.removePrefix(GraphRunner.OFF_COURSE).trim()}"
        reason.startsWith(GraphRunner.REFUSED) -> "You said no to ${reason.removePrefix(GraphRunner.REFUSED).trim()}"
        reason.startsWith(GraphRunner.KEPT_HERE) -> "Stopped. What ${reason.removePrefix(GraphRunner.KEPT_HERE).trim()} gave back may hold a key or a password, and nobody was there to say whether the cloud may read it"
        reason.startsWith("tool error") -> "A step failed" + reason.substringAfter(": ", "").let { if (it.isEmpty()) "" else ": $it" }
        else -> reason.replaceFirstChar { it.uppercase() }
    }

    /** What a step is noted to change, best first. The keys are what a loop's file holds. */
    val MAY_CHANGE: List<Pair<String?, String>> = listOf(
        null to "Not said",
        SideEffectClass.NONE.name to "Nothing",
        SideEffectClass.REVERSIBLE_LOCAL.name to "Things here, and it can be undone",
        SideEffectClass.PERSISTENT_LOCAL.name to "Things here, for good",
        SideEffectClass.EXTERNAL_VISIBLE.name to "Things other people can see",
        SideEffectClass.DESTRUCTIVE.name to "It deletes or overwrites",
    )

    fun mayChange(key: String?): String = MAY_CHANGE.firstOrNull { it.first == key }?.second ?: key.orEmpty()

    /** "At most 10 steps, 5 minutes", from the limits a run was given. [money] writes an amount in the smallest unit. */
    fun limits(b: LoopBudget, money: (Long) -> String): String {
        val parts = listOfNotNull(
            b.maxSteps?.let { if (it == 1) "1 step" else "$it steps" },
            b.maxWallMs?.let { ms -> (ms / 60_000).let { if (it < 1) "${ms / 1_000} seconds" else if (it == 1L) "1 minute" else "$it minutes" } },
            b.maxTokensTotal?.let { "%,d tokens".format(java.util.Locale.US, it) },
            b.maxSpendMinor?.let(money),
        )
        return if (parts.isEmpty()) "The last run had none" else "At most ${ToolWords.list(parts)} in the last run"
    }

    /** A test on the last answer, in words that finish "when". */
    fun test(c: LoopCondition): String = when (c) {
        LoopCondition.Approved -> "the answer is approved"
        LoopCondition.NotApproved -> "the answer isn't approved"
        is LoopCondition.Contains -> "the answer ${if (c.negated) "doesn't have" else "has"} “${c.text}” in it"
        is LoopCondition.Equals -> "the answer is exactly “${c.text}”"
        is LoopCondition.StartsWith -> "the answer starts with “${c.text}”"
        is LoopCondition.LengthGreater -> "the answer is longer than ${c.n} characters"
        is LoopCondition.LengthLess -> "the answer is shorter than ${c.n} characters"
        LoopCondition.IsEmpty -> "there is no answer"
        LoopCondition.IsNotEmpty -> "there is an answer"
    }

    /** The same test as a name short enough for the line it is drawn on. */
    fun shortTest(c: LoopCondition): String = when (c) {
        LoopCondition.IsEmpty -> "no answer"
        LoopCondition.IsNotEmpty -> "any answer"
        LoopCondition.Approved -> "approve"
        LoopCondition.NotApproved -> "refine"
        else -> test(c).removePrefix("the answer ").removePrefix("is ").let { if (it.length > 28) it.take(27).trimEnd() + "…" else it }
    }

    /** What to show for a way out's name: the runner's own three in plain words, any other as it is. */
    fun wayName(label: String?): String = when (label?.trim()?.lowercase()) {
        "approve", "approved" -> "Approved"
        "refine", "reject" -> "Not approved"
        null, "", "else" -> "Otherwise"
        else -> label.trim()
    }

    /** When a way out of a choice is taken, by its name and its test. [counts] is false where a run doesn't count by the test, whatever it looks like. */
    fun way(label: String?, condition: String?, counts: Boolean = true): String {
        if (!condition.isNullOrBlank()) {
            if (counts) RoundCount.parse(condition)?.let { return counted(it) }
            val c = ConditionSyntax.parse(condition) ?: return "${named(label)}. Its own test, “$condition”, can't be checked"
            return "when ${test(c)}"
        }
        return named(label)
    }

    private fun named(label: String?): String {
        return when (label?.trim()?.lowercase()) {
            "approve", "approved", "yes" -> "when the answer is approved"
            "refine", "reject", "no" -> "when the answer isn't approved"
            else -> "when nothing else fits"
        }
    }

    /** A way out that goes by how often the loop has been round. */
    private fun counted(c: RoundCount): String {
        val times = when (val n = c.limit.toIntOrNull()) { null -> "as often as “${c.limit}” says"; 1 -> "once"; 2 -> "twice"; else -> "$n times" }
        return if (c.again) "until it has gone round $times" else "when it has gone round $times"
    }

    /** Where a loop opened from a file came from, and what its signature is worth now. [who] names a key. */
    fun fromFile(start: Map<String, String>, signed: LoopProvenance.Signed, who: (String) -> String): String {
        val version = start["importedSemanticVersion"]?.let { ", version $it" }.orEmpty()
        val worth = when (signed) {
            is LoopProvenance.Signed.By -> "signed by ${who(signed.key)}"
            LoopProvenance.Signed.ChangedSince -> "changed here since it was signed"
            LoopProvenance.Signed.No -> "not signed"
        }
        return "From a file, ${start["importedLoopId"]}$version, $worth" + start["importedOn"]?.substringBefore('T')?.let { ", opened $it" }.orEmpty() + "."
    }

    /** What a loop was made from, by which model and when; null for one nobody made that way. */
    fun madeFrom(start: Map<String, String>): String? = start["distilledBy"]?.let { by ->
        "Made from ${start["source"] ?: "a document"} by $by" + start["distilledOn"]?.let { " on $it" }.orEmpty() + ". Read the steps before you run it."
    }

    /** What comes before and after a step, one line each. [given] is what the loop's start keeps, where a limit on rounds can be. */
    fun ways(id: String, edges: List<LoopEdge>, given: Map<String, String>, kindOf: (String) -> BpmnNodeKind?, nameOf: (String) -> String): List<StepWay> {
        fun line(e: LoopEdge, words: String): StepWay {
            val beside = edges.filter { it.from == e.from }
            // A fork takes all of its ways, so there is no when.
            if (kindOf(e.from) == BpmnNodeKind.PARALLEL_GATEWAY) return StepWay(e, words, canChange = false)
            val plain = e.label == null && e.condition == null
            return StepWay(
                e, if (plain) words else "$words, ${way(e.label, e.condition, RoundCount.counts(e.condition, beside.map { it.condition }, given))}",
                canChange = !plain || beside.size > 1 || kindOf(e.from)?.name?.contains("GATEWAY") == true,
            )
        }
        return edges.filter { it.to == id && it.from != id }.map { line(it, "After ${nameOf(it.from)}") } + edges.filter { it.from == id }.map { line(it, "Then ${nameOf(it.to)}") }
    }

    /** What a run does with several ways on that are all for when nothing else fits. */
    fun neverTaken(from: String, taken: String, never: List<String>, opens: Boolean = true): String =
        "$from leads to ${ToolWords.list(listOf(taken) + never)}, but a run only ever goes to $taken. " +
            "Open ${if (opens) from else never.first()} to remove a way, or to say when ${if (never.size == 1) "each of the two" else "each of them"} is taken."

    /** What deleting a step takes with it, and that it can be undone. */
    fun deleting(connections: Int, cutOff: List<String>): List<String> = listOfNotNull(
        when (connections) { 0 -> null; 1 -> "Its connection goes with it."; else -> "Its $connections connections go with it." },
        if (cutOff.isEmpty()) null else "Nothing would lead to ${ToolWords.list(cutOff)} any more.",
        "Undo brings it all back.",
    )

    /** Why a file can't be opened as a loop, from the reader's own message. A sentence already meant for people is left alone. */
    fun refused(message: String?): String = when {
        message == null -> "It couldn't be opened."
        "safety limit" in message -> "It is too large to be a loop."
        "inventory" in message -> "It holds things a loop has no use for."
        "safety scan" in message -> "It holds something that shouldn't travel in a loop."
        message.startsWith("Package") || message.startsWith("Not a valid") || message.startsWith("Import stopped") -> "It isn't a loop this version can read."
        else -> message
    }

    /** One thing a file was found to hold. [code] is the check's own. */
    fun finding(code: String, message: String): String = when (code) {
        "LOOP-PKG-001" -> "It holds something that looks like a password or a key."
        "LOOP-PKG-002" -> "It holds a program, and a loop needs none."
        "LOOP-PKG-003" -> "Its parts don't fit together the way a loop's do."
        "LOOP-PKG-006" -> "It holds hidden characters, which can carry words you wouldn't see."
        "LOOP-PKG-008" -> "Some of its words read like orders to a model that aren't part of a step. Look for them before you run it."
        else -> message.replace(Regex("\\s*\\([A-Z]{2,}-[^)]*\\)"), "")
    }

    private val ASKS = mapOf(
        "fb.workspace.observe" to "See what is open here", "fb.repo.read" to "Read your projects", "fb.marketplace.import" to "Bring in other loops",
        "fb.repo.propose_change" to "Suggest changes to a project", "fb.device.usb_permission" to "Ask to use a plugged-in device", "fb.repo.write_draft" to "Write drafts in a project",
        "fb.repo.commit" to "Commit to a project", "fb.exec.local_process" to "Run commands on this phone", "fb.device.serial_read" to "Read from a plugged-in device",
        "fb.model.local_inference" to "Use a model on this phone", "fb.repo.push_remote" to "Send commits to your Git host", "fb.exec.ssh_remote" to "Run commands on another computer",
        "fb.ci.dispatch" to "Start builds on your Git host", "fb.network.egress" to "Reach the web", "fb.secret.use" to "Use a key you have kept here",
        "fb.model.cloud_inference" to "Use a cloud model", "fb.repo.history_rewrite" to "Rewrite a project's history", "fb.device.flash" to "Write to a plugged-in device",
        "fb.marketplace.publish" to "Publish loops", "fb.release.publish" to "Publish a release",
    )

    /** What a loop from a file asks to be allowed, by the name its file gives it. */
    fun asks(id: String): String = ASKS[id] ?: "Something this version doesn't know, “$id”"

    /** What a loop could do with it at worst. [bucket] is the review's own. */
    fun atWorst(bucket: String): String = when (bucket) {
        "Observe", "Read" -> "It only looks."
        "Propose" -> "It suggests, and you decide."
        "Write" -> "It changes things on this phone."
        "External" -> "What it does leaves this phone."
        "Publish" -> "It can make something public."
        else -> "It can delete or overwrite things."
    }

    /** What a tool step touches, in one line, and more on request. */
    fun reach(e: ToolSideEffect): Pair<String, String> = when (e) {
        ToolSideEffect.READ_LOCAL -> "${e.glyph} Reads what is on this phone and sends nothing" to "It looks through your chats, loops and to-dos here. What it finds goes on to the steps after it, and to a cloud model if one of them uses one."
        ToolSideEffect.NETWORK -> "${e.glyph} Reaches the address you give it" to "It asks with no sign-in, waits 15 seconds and takes in up to 256 KB. What comes back is somebody else's text, so the steps after it are told to treat it as something to read and not to obey. You say yes to the address before a run."
        ToolSideEffect.EXECUTE -> "${e.glyph} Runs a command" to "It runs in a project on this phone, or in Termux. You say yes to the command before the loop first runs it, and again when it changes."
    }

    /** What to call a blank a tool asks for, and what goes in it. */
    fun blank(name: String): Pair<String, String?> = when (name) {
        "query" -> "Look for" to null
        "limit" -> "How many to give back" to "5 when left empty, 10 at most"
        "url" -> "Address" to "It starts with https"
        "body" -> "What to send" to null
        "command" -> "Command" to null
        "project" -> "Project" to "The first one when left empty"
        else -> name to null
    }
}
