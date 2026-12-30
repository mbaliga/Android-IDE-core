// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.domain.agent.PrivateFiles
import dev.fonebrew.domain.choose.WhoAnswers
import dev.fonebrew.domain.docs.Grounding
import dev.fonebrew.domain.docs.roughTokens

/** What a tool step gave back that looks like it holds a key, before a model in the cloud reads it. */
data class KeyLeaves(val step: String, val text: String, val model: String)

/** The same inside a run, with what the person has said about it. */
internal class KeyFound(val step: String, val text: String) {
    var keptHere = false
    /** The cloud models that may read it. */
    val sentTo = HashSet<String>()

    /** Its lines, and the words in it that could be the key. */
    private val marks by lazy {
        (text.lineSequence().map { it.trim() } + text.split(BETWEEN).filter { w -> w.any(Char::isDigit) && w.any(Char::isLetter) }).filter { it.length >= 8 }.toSet()
    }

    /** An answer can carry the key on by quoting it, and then it is no safer to send than the thing itself. */
    fun isIn(answer: String): Boolean = PrivateFiles.byText(answer) || WhoAnswers.holdsSecret(answer) || marks.any { it in answer }

    companion object {
        private val BETWEEN = Regex("[\\s=:;,\"']+")

        /** A find of [tool] at [step], or null when nothing in it looks like a key. What was written in chats says such things in sentences. */
        fun of(tool: LoopTool, step: String, text: String): KeyFound? =
            if (PrivateFiles.byText(text) || (tool.sideEffect == ToolSideEffect.READ_LOCAL && WhoAnswers.holdsSecret(text))) KeyFound(step, text) else null
    }
}

/** What one step said, as the steps after it are given it. [body] is the part that may be shortened. */
internal class Heard(val by: String, private val head: String, private val body: String, private val foot: String, val keys: List<KeyFound> = emptyList()) {
    var at = 0
    fun whole() = head + body + foot
    fun kept() = "$head$KEPT_HERE\n"
    /** Its beginning and its end, where the point of an answer usually is, in about [tokens]. */
    fun shortened(tokens: Int): String {
        val room = tokens - roughTokens(head) - roughTokens(foot) - roughTokens(MIDDLE_GONE)
        val cost = roughTokens(body)
        if (cost <= room) return whole()
        var n = (body.length.toLong() * room.coerceAtLeast(0) / cost).toInt()
        while (n > 0 && roughTokens(body.take(n / 2)) + roughTokens(body.takeLast(n / 2)) > room) n = n * 9 / 10
        return head + body.take(n / 2) + MIDDLE_GONE + body.takeLast(n / 2) + foot
    }

    companion object {
        private const val KEPT_HERE = "[This stays on the phone, because it may hold a key or a password. Go on without it.]"
        private const val MIDDLE_GONE = "\n[The middle is left out here, because it was more than you can read at once.]\n"

        fun answer(by: String, role: String, output: String, keys: List<KeyFound>) = Heard(by, "\n$role:\n", output, "\n", keys)

        /** A tool's own marks around what it gave back stay on, however short it is made. */
        fun tool(by: String, role: String, wrapped: String, key: KeyFound?): Heard {
            val open = wrapped.substringBefore('\n') + "\n"
            val close = "\n" + wrapped.substringAfterLast('\n')
            return Heard(by, "\n$role:\n$open", wrapped.removePrefix(open).removeSuffix(close), "$close\n", listOfNotNull(key))
        }
    }
}

/**
 * What the steps of a run hand on to the next one. In rounds that the loop counts, a step's new answer takes the
 * place of its last one, and once a round is over only that round goes on: a judge weighs where each side ended up,
 * and what was said before the rounds stays. The run's own record keeps everything; this is only what is read again.
 */
internal class LoopTranscript(objective: String, private val inRounds: Set<String>) {
    /** [fresh] is what was said last: one answer, or what each branch of a fork ended with. */
    class Held(val heard: List<Heard>, val fresh: List<Heard>)

    var held = Held(emptyList(), emptyList())
    private val opening = "Objective:\n$objective\n"
    private var said = 0
    private val began = HashMap<String, Int>()

    fun say(h: Heard) {
        h.at = said++
        held = Held(held.heard.filterNot { h.by in inRounds && it.by == h.by } + h, listOf(h))
    }

    /** The branches of a fork have come together: [ends] is what each of them held, and [before] what they all began with. */
    fun join(before: Held, ends: List<Held>) {
        val new = ends.flatMap { e -> e.heard.filter { it !in before.heard } }
        val fresh = ends.flatMap { e -> e.fresh.filter { it in new } }
        held = Held(before.heard.filter { h -> ends.all { h in it.heard } } + new, fresh.ifEmpty { before.fresh })
    }

    /** A round that [gate] counts is over. Of its steps, [round], only what they said in it goes on. */
    fun roundOver(gate: String, round: Set<String>, again: Boolean) {
        val from = began[gate] ?: 0
        held = Held(held.heard.filterNot { it.by in round && it.at < from }, held.fresh)
        if (again) began[gate] = said else began.remove(gate)
    }

    /** What a step is given: [text], the [keys] that are in it, and those of them that nobody has said may go to its model. */
    class Given(val text: String, val keys: List<KeyFound>, val open: List<KeyFound>)

    /**
     * What goes to a step that is told [system] and asked [ask], in [room] tokens at most, or all of it without one. [away] is the cloud model
     * that reads it, or null for one on this phone. The oldest answers are left out first, and what was said last is shortened when even that is too much.
     */
    fun given(system: String, ask: String, room: Int?, away: String?): Given {
        fun keptBack(h: Heard) = away != null && h.keys.any { it.keptHere }
        fun words(h: Heard) = if (keptBack(h)) h.kept() else h.whole()
        var goes = held.heard
        var note = ""
        var texts = goes.map(::words)
        if (room != null) {
            val left = room - roughTokens(system) - roughTokens(opening) - roughTokens(ask)
            val cost = goes.associateWith { roughTokens(words(it)) }
            var sum = cost.values.sum()
            if (sum > left) {
                val free = left - NOTE_TOKENS
                val out = goes.filter { it !in held.fresh }.takeWhile { h -> (sum > free).also { if (it) sum -= cost.getValue(h) } }.toSet()
                goes = goes.filter { it !in out }
                if (out.isNotEmpty()) note = "\n[${if (out.size == 1) "1 earlier answer is" else "${out.size} earlier answers are"} left out here, because that would be more than you can read at once.]\n"
                val share = if (sum > free) share(goes.map(cost::getValue), free) else Int.MAX_VALUE
                texts = goes.map { if (keptBack(it) || cost.getValue(it) <= share) words(it) else it.shortened(share) }
            }
        }
        val keys = goes.filterNot(::keptBack).flatMap { it.keys }.distinct()
        return Given(opening + note + texts.joinToString("") + ask, keys, if (away == null) emptyList() else keys.filter { away !in it.sentTo })
    }

    /** The most each may take for all of [costs] to fit in [room]. A short one leaves what it doesn't need to the others. */
    private fun share(costs: List<Int>, room: Int): Int {
        var left = room; var n = costs.size
        for (c in costs.sorted()) { if (c * n > left) return maxOf(left / n, LEAST); left -= c; n-- }
        return Int.MAX_VALUE
    }

    companion object {
        private const val NOTE_TOKENS = 40
        private const val LEAST = 60

        /** How much of a run a model can be given, by what it reads at once: the rest is for its answer, and for the passages that a step made [fromDocument] looks up. */
        fun room(window: Int, fromDocument: Boolean): Int {
            val reads = if (window <= 0) 4_096 else window
            return reads - minOf(reads / 4, 2_048) - if (fromDocument) Grounding.budget(reads, used = 900) else 0
        }
    }
}
