package dev.fonebrew.domain.cloud

import org.json.JSONObject

/**
 * Providers someone can name without knowing an address. Picking one fills in how to reach it and does
 * nothing else: no key is asked for elsewhere, nothing is contacted, and nothing here is a recommendation.
 */
enum class KnownProvider(
    val label: String, val kind: ProviderKind, val baseUrl: String,
    /** What its models usually read at once, for when its own list doesn't say. The owner can change it. */
    val contextWindow: Int = CloudProvider.SMALL_WINDOW,
) {
    ANTHROPIC("Anthropic", ProviderKind.ANTHROPIC, ProviderKind.ANTHROPIC.defaultBaseUrl, 200_000),
    OPENAI("OpenAI", ProviderKind.OPENAI_COMPATIBLE, "https://api.openai.com/v1", 128_000),
    GOOGLE("Google", ProviderKind.GEMINI, ProviderKind.GEMINI.defaultBaseUrl, 1_000_000),
    OPENROUTER("OpenRouter", ProviderKind.OPENAI_COMPATIBLE, "https://openrouter.ai/api/v1"),
    GROQ("Groq", ProviderKind.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1"),
    MISTRAL("Mistral", ProviderKind.OPENAI_COMPATIBLE, "https://api.mistral.ai/v1", 32_000),
    DEEPSEEK("DeepSeek", ProviderKind.OPENAI_COMPATIBLE, "https://api.deepseek.com/v1", 64_000),

    /** Anything else that speaks the same way, a computer on the owner's own network included. */
    OTHER("Another, or your own computer", ProviderKind.OPENAI_COMPATIBLE, ""),
    ;

    companion object {
        fun of(p: CloudProvider): KnownProvider =
            entries.firstOrNull { it.kind == p.kind && it.baseUrl.isNotEmpty() && it.baseUrl == p.baseUrl.trimEnd('/') } ?: OTHER

        /** [p] as it was kept. The app used to write down the small number for a provider that hadn't said, so that one counts as not said. */
        fun withWindow(p: CloudProvider): CloudProvider =
            if (p.contextWindow != CloudProvider.SMALL_WINDOW) p else p.copy(contextWindow = of(p).contextWindow)
    }
}

/** One model a provider says it has. [contextWindow] is null when it doesn't say. */
data class OfferedModel(val id: String, val name: String, val contextWindow: Int?)

/** Asking a provider for its list of models: the address, and reading the answer. No network here. */
object ModelList {
    fun url(kind: ProviderKind, baseUrl: String): String = baseUrl.trim().trimEnd('/') + when (kind) {
        ProviderKind.OPENAI_COMPATIBLE -> "/models"
        ProviderKind.ANTHROPIC -> "/v1/models?limit=100"
        ProviderKind.GEMINI -> "/v1beta/models?pageSize=200"
    }

    fun headers(kind: ProviderKind, key: String): Map<String, String> = when (kind) {
        // Many servers at home have no key, and some refuse an empty one.
        ProviderKind.OPENAI_COMPATIBLE -> if (key.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $key")
        ProviderKind.ANTHROPIC -> mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")
        ProviderKind.GEMINI -> mapOf("x-goog-api-key" to key)
    }

    /** Unknown fields are ignored and a malformed entry is skipped; only an answer that isn't a list throws. */
    fun read(kind: ProviderKind, body: String): List<OfferedModel> {
        val root = JSONObject(body)
        val list = root.optJSONArray(if (kind == ProviderKind.GEMINI) "models" else "data") ?: error("That answer wasn't a list of models.")
        val out = ArrayList<OfferedModel>()
        for (i in 0 until list.length()) {
            val m = list.optJSONObject(i) ?: continue
            if (kind == ProviderKind.GEMINI) {
                val can = m.optJSONArray("supportedGenerationMethods")
                val chats = can == null || (0 until can.length()).any { can.optString(it) == "generateContent" }
                val id = m.optString("name").removePrefix("models/")
                if (id.isBlank() || !chats) continue
                out += OfferedModel(id, m.optString("displayName").ifBlank { id }, m.optInt("inputTokenLimit").takeIf { it > 0 })
            } else {
                val id = m.optString("id")
                if (id.isBlank()) continue
                val window = listOf("max_input_tokens", "context_length", "context_window", "max_context_length").map { m.optInt(it) }.firstOrNull { it > 0 }
                out += OfferedModel(id, m.optString("display_name").ifBlank { m.optString("name") }.ifBlank { id }, window)
            }
        }
        return out.distinctBy { it.id }.sortedBy { it.name.lowercase() }
    }

    /** What to say when the provider refuses. The key itself is never repeated. */
    fun refusal(code: Int): String = when (code) {
        401, 403 -> "It didn't accept that key."
        404 -> "It has no list of models at that address. You can type the model's name."
        429 -> "It is asking you to slow down. Try again in a minute."
        in 500..599 -> "It isn't answering right now."
        else -> "It answered with an error ($code)."
    }
}
