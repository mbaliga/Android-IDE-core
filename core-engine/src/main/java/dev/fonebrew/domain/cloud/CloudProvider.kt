package dev.fonebrew.domain.cloud

/**
 * A user-configured cloud model endpoint (handoff §3, generalized at the owner's
 * request to any provider). Every cloud provider is a **watched object**: opt-in,
 * isolated, never a hidden default — the app always defaults to on-device models.
 *
 * The three [ProviderKind]s cover the field generically:
 *  - [ProviderKind.OPENAI_COMPATIBLE] — OpenAI, DeepSeek, Alibaba/Qwen
 *    compatible-mode, and any self-hosted OpenAI-compatible server.
 *  - [ProviderKind.ANTHROPIC] — Claude (Messages API; no logprobs, and Opus 4.7+
 *    rejects sampling knobs, so those controls are hidden, §3).
 *  - [ProviderKind.GEMINI] — Google Generative Language API.
 *
 * The API key is NOT stored here; it lives encrypted (Android Keystore) and is
 * referenced by [id].
 */
data class CloudProvider(
    val id: String,
    val displayName: String,
    val kind: ProviderKind,
    val baseUrl: String,
    val model: String,
    val contextWindow: Int,
    /** Per-configured-instance, not per-kind: model ids are user-typed free text
     *  (`SettingsRoom.kt` `ProviderForm`), so vision support can't be inferred from
     *  a catalog. Default on for cloud; the owner unchecks it for a blind model. */
    val supportsVision: Boolean = true,
) {
    companion object {
        /** What a server is taken to read at once when neither it nor the owner says. */
        const val SMALL_WINDOW = 8192
    }
}

/** Which way the length and the free choices of an answer are asked for: the one word most servers know, OpenAI's own, or not at all. */
enum class AskingStyle {
    USUAL, OPENAI, PLAIN;

    companion object {
        /** OpenAI's own models have moved on from the words that everyone else copied: some refuse `max_tokens`, and any `temperature`. */
        fun of(baseUrl: String): AskingStyle = if (baseUrl.substringAfter("://").substringBefore('/').substringBefore(':').lowercase() == "api.openai.com") OPENAI else USUAL

        private val WORDS = listOf("max_tokens", "max_completion_tokens", "temperature", "top_p", "unsupported_parameter")
        /** True when a request looks refused for how it asked, so it is worth asking [PLAIN]. */
        fun refused(status: Int?, detail: String?): Boolean = (status == 400 || status == 422) && WORDS.any { detail?.contains(it, ignoreCase = true) == true }
    }
}

enum class ProviderKind(
    val label: String,
    val defaultBaseUrl: String,
    /** Sampling knobs apply? Anthropic Opus 4.7+ rejects them (§3). */
    val supportsSampling: Boolean,
    /** Server-side web search tool exists for this kind? OpenAI-compatible has no
     *  standard server-side search, so it's false there (W2). */
    val supportsSearch: Boolean,
) {
    OPENAI_COMPATIBLE("OpenAI-compatible", "https://api.openai.com/v1", true, false),
    ANTHROPIC("Anthropic (Claude)", "https://api.anthropic.com", false, true),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com", true, true),
}
