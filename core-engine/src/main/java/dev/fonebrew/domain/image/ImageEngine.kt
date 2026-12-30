package dev.fonebrew.domain.image

/**
 * Image-generation engine — the visual counterpart to text [InferenceEngine].
 * Implementations are cloud providers (OpenAI, Google, Stability's models through Comfy) and
 * on-device stable-diffusion.cpp. Used by the §4a fan-out primitive: offer
 * a choice of models, fan out, preview, select (§4c).
 *
 * [generate] returns the path to a saved image file, or throws on failure.
 */
interface ImageEngine {
    val id: String
    val displayName: String

    /** Whether this engine runs on-device (vs a watched cloud provider). */
    val onDevice: Boolean

    suspend fun generate(prompt: String, params: ImageParams): String
}

data class ImageParams(
    val size: Int = 1024,
    val negativePrompt: String? = null,
    val steps: Int = 8,
    val seed: Long? = null,
    /** How hard a model on this phone holds to the words. Null leaves it at the engine's own setting. */
    val guidance: Float? = null,
) {
    companion object {
        private val quick = Regex("(^|[^a-z])(turbo|lightning|lcm|hyper)([^a-z]|$)")

        /** What a model file on this phone wants: the quick ones are made for a few steps and no guidance, and spoil the picture with more. */
        fun onPhone(fileName: String): ImageParams =
            if (quick.containsMatchIn(fileName.substringAfterLast('/').lowercase())) ImageParams(size = 512, steps = 4, guidance = 1f)
            else ImageParams(size = 512, steps = 20)
    }
}
