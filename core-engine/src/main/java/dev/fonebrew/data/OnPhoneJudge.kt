package dev.fonebrew.data

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.SamplingParams
import dev.fonebrew.domain.drift.Opinion
import dev.fonebrew.domain.drift.OnTaskJudge
import dev.fonebrew.inference.InferenceEngine
import kotlinx.coroutines.flow.transformWhile

/**
 * Asks a model on this phone one yes-or-no question about a run: is the work still what was asked for?
 * Only the names and one-line outcomes of the last few steps go in, and nothing leaves the phone. It is an
 * opinion from a general model that was not trained for this, so the run's record names the model.
 */
class OnPhoneJudge(private val name: String, private val engine: InferenceEngine) : OnTaskJudge {
    override suspend fun ask(objective: String, lately: List<String>): Opinion? {
        val ask = MessageNode("judge-0", null, Role.USER, question(objective, lately), createdAt = 0)
        val answer = StringBuilder()
        var sure: Double? = null
        engine.generate(listOf(ask), SamplingParams(temperature = 0f, topK = 1, maxTokens = MAX_TOKENS)).transformWhile<dev.fonebrew.domain.GeneratedToken, Unit> { t ->
            if (sure == null && t.text.isNotBlank()) sure = t.logprob?.let { Math.exp(it.toDouble()) }
            answer.append(t.text)
            read(answer.toString()) == null && answer.length < MAX_TOKENS * 8
        }.collect { }
        return read(answer.toString())?.let { Opinion(it, name, sure) }
    }

    companion object {
        private const val MAX_TOKENS = 12

        fun question(objective: String, lately: List<String>): String = buildString {
            append("Someone asked an assistant to do this:\n").append(objective.trim().take(1_000)).append("\n\nIts last steps were:\n")
            lately.takeLast(12).forEach { append("- ").append(it.replace('\n', ' ').take(160)).append('\n') }
            append("\nAre these steps still about what was asked? Answer with one word, yes or no.")
        }

        /** Null until the answer says one or the other. */
        fun read(answer: String): Boolean? = when (Regex("[A-Za-z]+").findAll(answer).map { it.value.lowercase() }.firstOrNull { it == "yes" || it == "no" }) {
            "yes" -> true
            "no" -> false
            else -> null
        }
    }
}
