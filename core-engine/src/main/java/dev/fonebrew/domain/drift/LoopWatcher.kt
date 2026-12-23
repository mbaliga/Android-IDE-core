// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.drift

import java.util.Locale

/** How many times is too many, for a loop. Chosen by hand, like [WatchLimits], and not measured on real loops. */
data class LoopWatchLimits(
    /** One step giving the same answer this many times in a row. */
    val sameAnswer: Int = 3,
    /** One step returning to an answer it had already left, this many times. */
    val returns: Int = 2,
    /** This many model steps in a row that add nothing new. */
    val idleSteps: Int = 6,
    /** Two answers count as the same when they share this much of their wording. */
    val alike: Double = 0.9,
    /** An answer adds something when at least this much of its wording hasn't been seen in the run. */
    val fresh: Double = 0.1,
)

/**
 * Watches a loop for signs that it goes round without getting anywhere, from what its steps answered: no
 * model, no network, the same result every time. It says nothing about whether an answer is good.
 *
 * Only model steps count. A step that looks something up is meant to find the same thing each time round.
 */
class LoopWatcher(private val limits: LoopWatchLimits = LoopWatchLimits()) {
    private class Seen { val answers = ArrayList<Set<String>>(); var returns = 0 }

    private val steps = HashMap<String, Seen>()
    private val wording = HashSet<String>()
    private var idle = 0

    /** What [answer] from the step [name] shows, or null. After a sign the count starts again. */
    fun see(step: Int, node: String, name: String, answer: String): DriftSign? {
        val now = pieces(answer)
        val seen = steps.getOrPut(node, ::Seen)
        val last = seen.answers.lastOrNull()
        if (last != null && !alike(last, now) && seen.answers.any { alike(it, now) }) seen.returns++
        seen.answers += now

        val new = now.count { it !in wording }
        idle = if (new > 0 && new >= now.size * limits.fresh) 0 else idle + 1
        wording += now

        val run = seen.answers.takeLast(limits.sameAnswer)
        return when {
            run.size == limits.sameAnswer && run.all { alike(it, now) } -> {
                seen.answers.clear()
                DriftSign(SignKind.REPEATING, step, "$name gave the same answer ${limits.sameAnswer} times")
            }
            seen.returns >= limits.returns -> {
                seen.returns = 0; seen.answers.clear()
                DriftSign(SignKind.BACK_AND_FORTH, step, "$name keeps going back to an answer it had already changed")
            }
            idle >= limits.idleSteps -> {
                idle = 0
                DriftSign(SignKind.GOING_NOWHERE, step, "${limits.idleSteps} steps in a row added nothing new")
            }
            else -> null
        }
    }

    private fun alike(a: Set<String>, b: Set<String>): Boolean {
        if (a == b) return true
        if (a.isEmpty() || b.isEmpty()) return false
        val shared = a.count { it in b }
        return shared.toDouble() / (a.size + b.size - shared) >= limits.alike
    }

    /** The answer as overlapping runs of three words, so case, spacing and full stops don't matter. */
    private fun pieces(text: String): Set<String> {
        val words = WORD.findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
        return if (words.size < 3) setOf(words.joinToString(" ")) else words.windowed(3).mapTo(LinkedHashSet()) { it.joinToString(" ") }
    }

    private companion object { val WORD = Regex("[\\p{L}\\p{N}]+") }
}
