package dev.fonebrew.inference

import android.content.Context
import dev.fonebrew.data.ProviderStore
import dev.fonebrew.domain.cloud.ServerAddress
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.flavor.GeminiNano
import dev.fonebrew.inference.cloud.CloudEngineFactory

/**
 * Resolves the runtime [InferenceEngine] for a [ModelSpec]. Decoupling the model
 * (identity) from the engine (what executes) is what makes switching legible.
 *
 *  - ECHO_DEV    → the shared echo stand-in.
 *  - LOCAL_GGUF  → the native engine once built; null until then.
 *  - AICORE_NANO → the on-device Gemini Nano engine; only ever listed by
 *                  [ModelRegistry] once [GeminiNano.worksHere] confirmed
 *                  it, but real device support is only proven on first load — surfaced through
 *                  the normal load-error path, same as a GGUF that turns out corrupt.
 *  - CLOUD       → a provider engine, but only when an API key is stored; without
 *                  a key it is not runnable (the UI prompts to add one in Settings).
 */
class EngineProvider(
    private val echo: InferenceEngine,
    private val providers: ProviderStore,
    private val appContext: Context,
    private val meterFor: (dev.fonebrew.domain.cloud.CloudProvider) -> dev.fonebrew.domain.cost.UseMeter? = { null },
    /** Whether the owner has the confidence view on; cloud models are asked how sure they were only then. */
    private val wantsLogprobs: () -> Boolean = { false },
) {

    // Lazily constructed so the native library is only loaded when a local model
    // is actually used; if libfonebrew_llama.so is missing/broken, this stays null
    // and local models report unavailable instead of crashing the app.
    // It also stays null when the CPU lacks the extensions the native build assumes
    // ([CpuFeatureCheck]) — loading would SIGILL — and the reason says so. No cloud fallback.
    private val cpuSupport: CpuSupport by lazy { CpuFeatureCheck.ofThisDevice() }

    private val llama: LlamaCppEngine? by lazy {
        if (cpuSupport.blockReason != null) null else runCatching { LlamaCppEngine() }.getOrNull()
    }

    // Lazily constructed for the same reason — AICore is only touched once a chat actually
    // needs it, so a device without the SDK/service never pays for it.
    private val aiCore: InferenceEngine? by lazy {
        runCatching { GeminiNano.engine(appContext) }.getOrNull()
    }

    /**
     * [webSearchEnabled] threads the W2 per-turn search opt-in (`daily-driver.md` W2) down to
     * [CloudEngineFactory]; defaults to `false` so every existing caller of [engineFor] keeps
     * building the same engine it does today. Wired: the composer's globe-chip toggle lives in
     * `ChatViewModel`'s private `Transient.webSearchOn` (surfaced read-only on `ChatUiState` as
     * `webSearchOn`/`activeSupportsSearch`); `ChatViewModel.send()`/`regenerate()` AND it against
     * the active spec's `supportsSearch` and pass the result here before calling `runTurn`.
     */
    fun engineFor(spec: ModelSpec, webSearchEnabled: Boolean = false): InferenceEngine? = when (spec.runtime) {
        Runtime.ECHO_DEV -> echo
        Runtime.LOCAL_GGUF -> spec.modelPath?.let { llama?.only(it, spec.contextWindow) }
        Runtime.AICORE_NANO -> aiCore
        Runtime.CLOUD -> {
            val pid = spec.providerId
            val provider = pid?.let { providers.byId(it) }
            val key = pid?.let { providers.apiKey(it) }
            if (provider != null && (!key.isNullOrBlank() || ServerAddress.keyOptional(provider.baseUrl))) {
                CloudEngineFactory.create(provider, key.orEmpty(), webSearchEnabled, meterFor(provider), wantsLogprobs)
            } else {
                null
            }
        }
    }

    /** The same answer as [engineFor] would give, without making an engine: screens ask this for every model, many times over. */
    fun isRunnable(spec: ModelSpec): Boolean = when (spec.runtime) {
        Runtime.ECHO_DEV -> true
        Runtime.LOCAL_GGUF -> spec.modelPath != null && llama != null
        Runtime.AICORE_NANO -> aiCore != null
        Runtime.CLOUD -> spec.providerId?.let { providers.byId(it) }?.let { ServerAddress.keyOptional(it.baseUrl) || providers.canReadKey(it.id) } ?: false
    }

    /** Free the resident local LLM so an on-device image model can use the RAM (§4c). */
    suspend fun unloadLocalModel() {
        llama?.let { if (it.isLoaded) it.unload() }
    }

    private val _putAway = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** While a picture is made here outside a chat: there is no room for a language model beside it. */
    val putAway: kotlinx.coroutines.flow.StateFlow<Boolean> get() = _putAway
    fun makingPicture(on: Boolean) { _putAway.value = on }

    /** Why a spec is not runnable, for the UI. Null when it is runnable. */
    fun unavailableReason(spec: ModelSpec): String? = when {
        isRunnable(spec) -> null
        spec.runtime == Runtime.LOCAL_GGUF && llama == null ->
            cpuSupport.blockReason ?: "This phone can't run models itself. Use a cloud model."
        spec.runtime == Runtime.LOCAL_GGUF -> "Its file isn't on this phone any more. Download it again."
        spec.runtime == Runtime.AICORE_NANO -> 
            if (GeminiNano.IN_THIS_BUILD) "This phone has no Gemini Nano."
            else "This version of Fonebrew can't use Gemini Nano."
        spec.runtime == Runtime.CLOUD -> "It needs its key. Add it in Settings, Models."
        else -> "It can't run on this phone."
    }
}
