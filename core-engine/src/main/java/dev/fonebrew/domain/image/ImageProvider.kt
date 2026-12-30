package dev.fonebrew.domain.image

/**
 * A user-configured cloud image provider — a "watched object" like the text
 * providers (opt-in, isolated, key stored encrypted). Best-in-class image models
 * are cloud-only (handoff §4c); on-device (stable-diffusion.cpp) is a separate path.
 */
data class ImageProvider(
    val id: String,
    val displayName: String,
    val kind: ImageProviderKind,
    val baseUrl: String,
    val model: String,
)

enum class ImageProviderKind(
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
) {
    OPENAI_IMAGE("OpenAI", "https://api.openai.com/v1", "gpt-image-2.6-flare"),
    STABILITY("Stable Diffusion 3.5, by Comfy", "https://stability.comfy.org", "sd3.5-large"),
    GEMINI_IMAGE("Google Gemini", "https://generativelanguage.googleapis.com", "gemini-nano-banana-2.1"),
}

private val OLD_NAMES = setOf("OpenAI (gpt-image-1)", "Google Imagen")
private val CLOSED_AT_OPENAI = setOf("dall-e-2", "dall-e-3", "gpt-image-1", "gpt-image-1-mini", "gpt-image-1.5", "gpt-image-1.5-2025-12-16", "chatgpt-image-latest")

/**
 * The same provider with a model it still answers to. OpenAI and Google have shut the ones Fonebrew first came
 * with, so one that was added then can't make a picture any more. The key and the company stay the same.
 * An address of the person's own is left alone: what it calls its models is its own affair.
 */
fun ImageProvider.brought(): ImageProvider {
    if (baseUrl.trimEnd('/') != kind.defaultBaseUrl) return this
    val shut = when (kind) {
        ImageProviderKind.OPENAI_IMAGE -> model in CLOSED_AT_OPENAI
        ImageProviderKind.GEMINI_IMAGE -> model.startsWith("imagen-")
        ImageProviderKind.STABILITY -> false
    }
    if (!shut) return this
    return copy(model = kind.defaultModel, displayName = if (displayName in OLD_NAMES) kind.label else displayName)
}

/** Why this one can't be asked at all, or null. Another company took the service over, so the key isn't sent on to it. */
fun ImageProvider.closed(): String? =
    if (kind == ImageProviderKind.STABILITY && baseUrl.contains("api.stability.ai", ignoreCase = true))
        "Stability AI closed this service on 10 December 2026. Comfy runs its models now and wants its own key. Remove $displayName in Settings, Models, and add Comfy."
    else null
