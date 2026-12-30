package dev.fonebrew.domain.cost

import dev.fonebrew.domain.cloud.CloudProvider

/**
 * Which published free allowance a [CloudProvider] falls under, so that its use can be held against the right numbers.
 * Only the server's own address says that. A name is anybody's to choose, and a model of one company is sold by many.
 * A miss means that no allowance is known, and then nothing counts as free.
 */
object FreeTierMatch {

    private val SERVERS = mapOf(
        "groq.com" to "groq",
        "deepseek.com" to "deepseek",
        "openrouter.ai" to "openrouter",
        "together.ai" to "together", "together.xyz" to "together",
        "cerebras.ai" to "cerebras",
        "mistral.ai" to "mistral",
        "cohere.com" to "cohere", "cohere.ai" to "cohere",
        "githubcopilot.com" to "github_models", "models.github.ai" to "github_models", "models.inference.ai.azure.com" to "github_models",
        "generativelanguage.googleapis.com" to "google_gemini",
        "anthropic.com" to "anthropic",
        "api.openai.com" to "openai",
    )

    fun match(provider: CloudProvider, catalog: FreeTierCatalog): FreeTierProvider? {
        val server = provider.baseUrl.trim().ifEmpty { provider.kind.defaultBaseUrl }.substringAfter("://").substringBefore('/').substringAfter('@').substringBefore(':').trimEnd('.').lowercase()
        return SERVERS.entries.firstOrNull { server == it.key || server.endsWith("." + it.key) }?.let { catalog.byId(it.value) }
    }
}
