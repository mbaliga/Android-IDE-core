package dev.fonebrew.data.record

import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.cloud.ProviderKind
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.record.ModelIdentity
import dev.fonebrew.domain.record.Place

/** Who a record says answered: the model by name, and for a cloud one the provider and the host it was asked at. */
object ModelIdentities {
    fun of(spec: ModelSpec?, provider: CloudProvider?): ModelIdentity = when {
        spec == null -> ModelIdentity("unknown", null, Place.UNKNOWN)
        spec.isOnDevice -> ModelIdentity(spec.displayName, null, Place.DEVICE)
        else -> {
            val host = provider?.baseUrl?.let(::host)
            ModelIdentity(provider?.model ?: spec.displayName, provider?.let { name(it.kind, host) }, Place.CLOUD, host)
        }
    }

    internal fun host(url: String): String? = url.substringAfter("://").substringBefore('/').substringAfter('@').ifBlank { null }

    /** OpenTelemetry's name for a provider where it has one, else the host. */
    private fun name(kind: ProviderKind, host: String?): String? = when (kind) {
        ProviderKind.ANTHROPIC -> "anthropic"
        ProviderKind.GEMINI -> "gcp.gemini"
        ProviderKind.OPENAI_COMPATIBLE -> NAMES[host?.substringBefore(':')] ?: host
    }

    private val NAMES = mapOf(
        "api.openai.com" to "openai", "api.deepseek.com" to "deepseek", "api.groq.com" to "groq", "api.mistral.ai" to "mistral_ai",
        "api.x.ai" to "x_ai", "api.perplexity.ai" to "perplexity",
    )
}
