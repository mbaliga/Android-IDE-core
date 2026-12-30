package dev.fonebrew.domain

/**
 * One streamed token from a local inference engine.
 *
 * [logprob] and [entropy] are carried from day one even though the Phase 0 UI
 * ignores them: per-token log-probabilities are the entire reason llama.cpp was
 * chosen over Ollama (handoff §3), and they feed the token-quality instrumentation
 * (entropy/confidence coloring, base-vs-instruct diff) in later phases (§5a).
 *
 * Both are nullable because not every source reports them: the Anthropic Messages
 * API and Gemini Nano give none, some cloud models refuse the question, and a
 * local engine may be configured not to emit them.
 */
data class GeneratedToken(
    val text: String,
    val logprob: Float? = null,
    val entropy: Float? = null,
    /** True when [entropy] was worked out from the likeliest few choices a cloud provider reported. */
    val estimated: Boolean = false,
    /** On an empty piece at the very end: why the answer stops here although it wasn't finished. Null on every other. */
    val cut: String? = null,
)
