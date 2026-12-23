package dev.fonebrew.domain.inspect

import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.model.Runtime

/** What the confidence view says about where its figures come from, or why there are none. */
object ConfidenceWords {
    /**
     * [who] is the model's own name. Null only for a model on this phone that reports everything, where
     * there is nothing to explain.
     */
    fun note(availability: Availability, runtime: Runtime?, provider: ProviderKind?, who: String?): String? {
        val name = who ?: "This model"
        return when {
            availability == Availability.FULL -> null
            availability == Availability.TOPK_ONLY ->
                "Estimated from the ${ProviderLogprobs.TOP} likeliest choices $name reported for each word. The real uncertainty is at least this."
            runtime == null -> "Nothing has been answered since this chat was opened."
            runtime == Runtime.AICORE_NANO -> "Gemini Nano doesn't say how sure it was, so there is nothing to show."
            runtime == Runtime.ECHO_DEV -> "The stand-in only repeats what you type, so there is nothing to show."
            provider == ProviderKind.ANTHROPIC -> "Anthropic doesn't say how sure its models were, so there is nothing to show."
            runtime == Runtime.CLOUD -> "$name didn't say how sure it was. Some cloud models refuse the question."
            else -> "There are no figures for the last answer."
        }
    }
}
