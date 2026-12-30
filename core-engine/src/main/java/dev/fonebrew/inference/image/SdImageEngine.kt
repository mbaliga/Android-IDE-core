package dev.fonebrew.inference.image

import dev.fonebrew.data.ImageStore
import dev.fonebrew.domain.image.ImageEngine
import dev.fonebrew.domain.image.ImageParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * On-device image generation via stable-diffusion.cpp (§4c). Runs a quantized SD
 * GGUF on CPU and writes a PNG. CPU-only — slow (tens of seconds to minutes per
 * image). One model resident at a time; the LLM should be unloaded first since
 * the image model contends for RAM.
 *
 * Backed by libfonebrew_sd.so from the :sdengine module — sd.cpp with its OWN ggml,
 * built separately so it never collides with llama.cpp's ggml in :app.
 */
class SdImageEngine(
    private val modelPath: String,
    private val store: ImageStore,
    private val threads: Int = 4,
) : ImageEngine {

    override val id = "sd-local:${modelPath.substringAfterLast('/')}"
    override val displayName = "On-device · ${modelPath.substringAfterLast('/')}"
    override val onDevice = true

    @Volatile
    private var handle = 0L

    override suspend fun generate(prompt: String, params: ImageParams): String = withContext(Dispatchers.Default) {
        // Typed UnsupportedCpuException (or the loader's own error) — never reach a native method
        // when the library was refused or failed to load.
        loadFailure?.let { throw it }
        if (handle == 0L) {
            handle = nativeSdLoad(modelPath, threads)
            check(handle != 0L) { "That image model couldn't be opened. Its file may be damaged, or the phone is short of memory. Get it again, or use a smaller one." }
        }
        val out = store.newPath("png")
        val ok = nativeSdTxt2Img(
            handle, prompt, params.negativePrompt, params.steps,
            params.size, params.size, params.seed ?: -1L, params.guidance ?: -1f, out,
        )
        check(ok) { "image generation failed" }
        out
    }

    fun release() {
        if (handle != 0L) {
            nativeSdFree(handle)
            handle = 0L
        }
    }

    private external fun nativeSdLoad(modelPath: String, threads: Int): Long
    private external fun nativeSdFree(handle: Long)
    private external fun nativeSdTxt2Img(
        handle: Long,
        prompt: String,
        negative: String?,
        steps: Int,
        width: Int,
        height: Int,
        seed: Long,
        guidance: Float,
        outPath: String,
    ): Boolean

    companion object {
        // CpuFeatureCheck runs before System.loadLibrary (see SdNativeLoader). Recorded, not thrown:
        // a throwing static init would poison the class; generate() rethrows it where callers
        // already show load errors.
        private val loadFailure: Throwable? = SdNativeLoader.attempt()
    }
}
