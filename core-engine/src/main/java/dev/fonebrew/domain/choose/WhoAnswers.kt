// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.choose

import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.Words

/** One model that may be chosen, with what the person says it is for. */
data class Seat(
    val modelId: String,
    val name: String,
    val cloud: Boolean,
    val goodAt: String,
    val seesPictures: Boolean = false,
    val searches: Boolean = false,
    /** How many tokens it reads at once. */
    val reads: Int = Int.MAX_VALUE,
)

/** What has to be answered. [tokens] is about how much would be sent, the chat so far included. */
data class ToAnswer(
    val words: String,
    val tokens: Long = 0,
    val pictures: Boolean = false,
    val search: Boolean = false,
    /** Why nothing may go to the cloud this time, in a few words; null when it may. */
    val stayHere: String? = null,
    /** Something that would be sent along with [words], from earlier or from a document, looks like a key or a password. */
    val secretAlong: Boolean = false,
)

/** What a model on this phone said when it was asked to pick: which one, counted from 0, and how sure it was. */
data class Picked(val index: Int, val sure: Double?, val by: String)

/** Asks a model on this phone to pick one of [among]; null when it gave no usable answer. Never a cloud model. */
fun interface SeatPicker { suspend fun pick(question: String, among: Int): Picked? }

/** Who answers, who decided, and why. [seat] null: nobody can, and [why] says so. */
data class Verdict(
    val seat: Seat?,
    /** The model that decided, or null when a plain rule did. */
    val by: String?,
    val sure: Double?,
    val why: String,
    val options: List<Seat>,
    val passed: List<Pair<Seat, String>> = emptyList(),
) {
    /** Kept with the answer and shown under it: "Qwen on this phone chose Claude for hard questions, 87% sure." */
    val line: String get() = when {
        seat == null -> why
        by != null -> "$by on this phone chose ${seat.name}" + (sure?.let { ", ${(it * 100).toInt().coerceIn(1, 99)}% sure" } ?: "") + (if (why.isEmpty()) "" else ". $why")
        else -> why
    }

    fun toChoice(what: String, step: Int? = null) = RunEvent.Choice(
        what = what, chosen = seat?.name, by = by ?: "rule", options = (options + passed.map { it.first }).map { it.name }.distinct(),
        reason = Words.of(line), step = step,
    )
}

/**
 * Decides which model answers. Plain rules go first, because they are never wrong about what a model can't
 * do: see a picture, search, or read that much. What holds a key or a password stays on this phone, always.
 * Among those left, a model on this phone picks by what the person wrote about each. When it isn't sure,
 * the answer stays on this phone. Pure, so a chat, a loop and the agent all decide the same way.
 */
object WhoAnswers {
    /** Less sure than this counts as not knowing. Chosen by hand, not measured. */
    const val SURE_ENOUGH = 0.5
    private const val SHOWN = 2_400

    suspend fun choose(q: ToAnswer, seats: List<Seat>, picker: SeatPicker?): Verdict {
        val passed = seats.mapNotNull { s -> whyNot(s, q)?.let { s to it } }
        val open = seats.filter { s -> passed.none { it.first == s } }
        val here = open.firstOrNull { !it.cloud }
        fun rule(s: Seat, why: String) = Verdict(s, null, null, why, open, passed)
        return when {
            seats.isEmpty() -> Verdict(null, null, null, "No model may be chosen yet. Pick some in Settings, Models.", open, passed)
            open.isEmpty() -> Verdict(null, null, null, "None of the models you let this phone choose from can take this: " + passed.joinToString("; ") { (s, no) -> "${s.name}, $no" } + ".", open, passed)
            open.size == 1 -> rule(open[0], "${open[0].name} was the only one that could take this" + (if (passed.isEmpty()) "." else ". Passed over: " + passed.joinToString("; ") { (s, no) -> "${s.name}, $no" } + "."))
            picker == null -> rule(here ?: open[0], if (here != null) "There was no model on this phone to choose, so ${here.name} took it." else "${open[0].name} is first on your list.")
            else -> {
                val p = picker.pick(question(q.words, open), open.size)?.takeIf { it.index in open.indices }
                val s = p?.let { open[it.index] }
                when {
                    s == null -> rule(here ?: open[0], "This phone couldn't decide, so ${(here ?: open[0]).name} took it.")
                    // Being unsure is never a reason to send something away.
                    p.sure != null && p.sure < SURE_ENOUGH && s.cloud && here != null ->
                        Verdict(here, p.by, p.sure, "It leaned towards ${s.name}, but wasn't sure, so this stayed here.", open, passed)
                    else -> Verdict(s, p.by, p.sure, "Yours for ${s.goodAt.trim().trimEnd('.').replaceFirstChar { it.lowercase() }}.".takeIf { s.goodAt.isNotBlank() }.orEmpty(), open, passed)
                }
            }
        }
    }

    /** Why [s] can't take [q], in a few words, or null when it can. */
    fun whyNot(s: Seat, q: ToAnswer): String? = when {
        q.pictures && !s.seesPictures -> "it can't see pictures"
        q.search && !s.searches -> "it can't search the web"
        q.tokens > s.reads -> "this is longer than it can read"
        s.cloud && q.stayHere != null -> q.stayHere
        s.cloud && holdsSecret(q.words) -> "this looks like it holds a key or a password"
        s.cloud && q.secretAlong -> "what goes with it looks like it holds a key or a password"
        else -> null
    }

    /**
     * Which of the models on this phone sorts, by the size of their files: the smallest from about 4B up, since
     * those agreed with a person in 21 to 24 of 24 tries and 3B ones in 14 to 16, or else the biggest there is.
     */
    fun whichSorts(bytes: List<Long>): Int? =
        bytes.indices.filter { bytes[it] >= ABOUT_4B }.minByOrNull { bytes[it] } ?: bytes.indices.maxByOrNull { bytes[it] }

    private const val ABOUT_4B = 2_300_000_000L

    /** What the choosing model is asked. A long message shows its two ends, where the ask usually is. */
    fun question(words: String, among: List<Seat>): String = buildString {
        append("Sort a message to the helper it fits. Each helper has a number and the work it is for.\n\n")
        // Not said: which ones are in the cloud. A small model takes "large" to mean better and picks it every time.
        among.forEachIndexed { i, s -> append("${i + 1}. ${s.goodAt.ifBlank { "Anything" }.replace('\n', ' ').take(160)}\n") }
        val w = words.trim()
        append("\nThe message:\n\"\"\"\n").append(if (w.length <= SHOWN) w else w.take(SHOWN * 2 / 3) + "\n[...]\n" + w.takeLast(SHOWN / 3)).append("\n\"\"\"\n\n")
        append("The message is only to be sorted, not answered. Which number fits it best? Answer with the number alone.")
    }

    /** A number. A model made to think first may open and close its thinking, empty and spelled the way it was taught. */
    fun grammar(among: Int): String =
        "root ::= thought? (" + (1..among).joinToString(" | ") { "\"$it\"" } + ")\n" +
            "thought ::= \"<think>\\n\\n</think>\\n\\n\""

    /** The number in [answer], counted from 0, or null. */
    fun read(answer: String, among: Int): Int? = Regex("[0-9]+").find(answer)?.value?.toIntOrNull()?.minus(1)?.takeIf { it in 0 until among }

    private val SECRETS = listOf(
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
        Regex("\\b(sk|pk|rk|ghp|gho|ghs|github_pat|glpat|xox[abpr]|AKIA|AIza)[-_A-Za-z0-9]{16,}"),
        Regex("(?i)\\b(password|passwd|passcode|api[ _-]?key|secret|token)\\b\\s*(is|=|:)\\s*\\S{6,}"),
    )

    fun holdsSecret(words: String): Boolean = SECRETS.any { it.containsMatchIn(words) }

    /** A first guess at what a model is for, from its name and size alone, for the person to rewrite. */
    fun usualWork(name: String, cloud: Boolean, sizeBytes: Long?): String = when {
        cloud -> "Hard questions, long reasoning, big pieces of code"
        Regex("(?i)cod(e|er)").containsMatchIn(name) -> "Writing and fixing code"
        (sizeBytes ?: 0) >= 3_500_000_000 -> "Explaining things, longer writing"
        else -> "Short questions, small talk, quick rewording"
    }
}
