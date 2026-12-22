package dev.fonebrew.domain.inspect

import dev.fonebrew.domain.GeneratedToken
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.ln

/**
 * How sure a cloud model was of each token, for the providers that say. Two documented shapes:
 *
 *  - OpenAI's chat completions, and servers that copy it: ask with `logprobs` and `top_logprobs`
 *    (0 to 20); each streamed choice then carries `logprobs.content[]` of `{token, logprob,
 *    top_logprobs[]}`. A logprob of -9999 is that API's way of writing "very unlikely".
 *  - Gemini: ask with `responseLogprobs` and `logprobs` (1 to 20) in `generationConfig`; a candidate then
 *    carries `logprobsResult` with `chosenCandidates[]` and `topCandidates[].candidates[]`, each
 *    `{token, logProbability}`.
 *
 * Neither gives the whole spread of choices, only the likeliest few, so the entropy worked out here is an
 * estimate and every token says so ([GeneratedToken.estimated]). Not every model answers: some refuse the
 * question with a 400, and [refusesLogprobs] is how the engine knows to ask again without it.
 */
object ProviderLogprobs {
    /** Enough to estimate the spread without swelling every reply. */
    const val TOP = 5

    private class Scored(val text: String, val logprob: Float, val top: List<Double>)

    fun askOpenAi(body: JSONObject): JSONObject = body.put("logprobs", true).put("top_logprobs", TOP)

    fun askGemini(generationConfig: JSONObject): JSONObject = generationConfig.put("responseLogprobs", true).put("logprobs", TOP)

    /** The tokens of one OpenAI-style event whose text is [text]; one unscored token when it says nothing. */
    fun fromOpenAi(data: String, text: String): List<GeneratedToken> {
        val list = JSONObject(data).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("logprobs")?.optJSONArray("content")
        return tokens(text, list?.objects().orEmpty().mapNotNull { t ->
            scored(t.optString("token"), t.optDouble("logprob"), t.optJSONArray("top_logprobs")?.objects().orEmpty().map { it.optDouble("logprob") })
        })
    }

    /** The same for one Gemini event. */
    fun fromGemini(data: String, text: String): List<GeneratedToken> {
        val result = JSONObject(data).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("logprobsResult")
        val top = result?.optJSONArray("topCandidates")
        return tokens(text, result?.optJSONArray("chosenCandidates")?.objects().orEmpty().mapIndexedNotNull { i, t ->
            val others = top?.optJSONObject(i)?.optJSONArray("candidates")?.objects().orEmpty().map { it.optDouble("logProbability") }
            scored(t.optString("token"), t.optDouble("logProbability"), others)
        })
    }

    /**
     * Entropy in nats from the likeliest few. What they leave over is counted as one more choice, which
     * can only make the figure too low, never too high. Null when there is nothing to work from.
     */
    fun entropyFromTop(logprobs: List<Double>): Float? {
        val p = logprobs.filter { !it.isNaN() }.map { exp(it.coerceAtMost(0.0)) }.filter { it > 0.0 }
        if (p.isEmpty()) return null
        val rest = (1.0 - p.sum()).coerceAtLeast(0.0)
        return (p + rest).filter { it > 1e-12 }.sumOf { -it * ln(it) }.coerceAtLeast(0.0).toFloat()
    }

    /** True when a failed request looks refused because of the question itself, so it is worth asking without it. */
    fun refusesLogprobs(status: Int?, detail: String?): Boolean =
        (status == 400 || status == 422) && detail?.contains("logprob", ignoreCase = true) == true

    private fun scored(token: String, logprob: Double, top: List<Double>): Scored? =
        if (logprob.isNaN()) null else Scored(token, logprob.toFloat(), top.ifEmpty { listOf(logprob) })

    /**
     * One token each when the pieces add up to the text that arrived. When they don't (half a character
     * split across tokens, say) the text stays whole and carries their average.
     */
    private fun tokens(text: String, scored: List<Scored>): List<GeneratedToken> {
        if (scored.isEmpty()) return listOf(GeneratedToken(text))
        if (scored.joinToString("") { it.text } == text) {
            return scored.filter { it.text.isNotEmpty() }.map { GeneratedToken(it.text, it.logprob, entropyFromTop(it.top), estimated = true) }
        }
        val entropies = scored.mapNotNull { entropyFromTop(it.top) }
        return listOf(
            GeneratedToken(
                text, scored.map { it.logprob }.average().toFloat(),
                entropies.takeIf { it.isNotEmpty() }?.average()?.toFloat(), estimated = true,
            ),
        )
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
}
