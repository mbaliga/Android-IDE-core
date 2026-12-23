package dev.fonebrew.inference

import dev.fonebrew.data.FreeAllowanceStore
import dev.fonebrew.data.LocalModel
import dev.fonebrew.data.LocalModelStore
import dev.fonebrew.data.ProviderStore
import dev.fonebrew.domain.cloud.CloudProvider
import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime
import dev.fonebrew.domain.template.TemplateId

/**
 * The set of models a conversation can switch between (handoff §3): downloaded
 * on-device models plus the user's configured cloud providers. **On-device is
 * always the default**; cloud models are marked watched and never selected
 * automatically.
 *
 * [devSpecs] carries the echo stand-ins in debug builds only (release ships no
 * fake engine); which model a session starts with is decided by
 * [dev.fonebrew.domain.model.DefaultModelPolicy], which may resolve to null — the
 * explicit "no model yet" state the first-run setup card renders.
 */
class ModelRegistry(
    private val providers: ProviderStore,
    private val locals: LocalModelStore,
    private val devSpecs: List<ModelSpec> = emptyList(),
    /** True once the onboarding wizard's [dev.fonebrew.flavor.GeminiNano] probe has
     *  confirmed on-device Gemini Nano actually works on this phone — never assumed. */
    private val aiCoreEnabled: () -> Boolean = { false },
    /** Who would answer on a free allowance now: null when that is off, NOBODY's null provider when none has room. */
    private val freeAllowance: () -> FreeSeat? = { null },
    /** Who stands in for "whoever this phone chooses" where one model has to be named. */
    private val standIn: () -> ModelSpec? = { null },
) {
    /** The free allowances, turned on; [provider] is the one that has room now. */
    class FreeSeat(val provider: CloudProvider?)


    fun allSpecs(): List<ModelSpec> =
        locals.models.value.map { it.toSpec() } +
            devSpecs +
            (if (aiCoreEnabled()) listOf(aiCoreNanoSpec()) else emptyList()) +
            providers.providers.value.map { it.toSpec() }

    /** [FreeAllowanceStore.MODEL_ID] gives the model of whoever has room now, or one that can't run when nobody has. */
    fun byId(id: String): ModelSpec? =
        if (id == FreeAllowanceStore.MODEL_ID) freeAllowance()?.let { it.provider?.toSpec() ?: NOBODY_FREE }
        else if (id == dev.fonebrew.data.Chooser.MODEL_ID) standIn()
        else allSpecs().firstOrNull { it.id == id }

    val models: List<ModelSpec> get() = allSpecs()
}

private val NOBODY_FREE = ModelSpec(
    id = FreeAllowanceStore.MODEL_ID, displayName = "Free allowances", family = "cloud", contextWindow = 8192,
    tokenizerId = "cloud:none", templateId = TemplateId.PLAIN, runtime = Runtime.CLOUD, watched = true,
)

/** The echo dev stand-ins (debug builds only): run the chat loop with no native lib. */
fun echoDevSpecs(): List<ModelSpec> = listOf(
    ModelSpec(
        id = "echo-chatml",
        displayName = "Echo · ChatML · 8k (dev)",
        family = "echo",
        contextWindow = 8192,
        tokenizerId = "echo:chatml",
        templateId = TemplateId.CHATML,
        runtime = Runtime.ECHO_DEV,
    ),
    ModelSpec(
        id = "echo-tiny",
        displayName = "Echo · tiny · 64-tok ctx (dev)",
        family = "echo",
        contextWindow = 64,
        tokenizerId = "echo:tiny",
        templateId = TemplateId.PLAIN,
        runtime = Runtime.ECHO_DEV,
    ),
)

/** Stable id for the on-device Gemini Nano spec — referenced by the onboarding wizard. */
const val AICORE_NANO_ID = "aicore:gemini-nano"

/** The on-device Gemini Nano spec, listed only while [SessionStore.aiCoreEnabled] is true. */
fun aiCoreNanoSpec(): ModelSpec = ModelSpec(
    id = AICORE_NANO_ID,
    displayName = "Gemini Nano (on-device)",
    family = "aicore",
    contextWindow = InferenceEngine.DEFAULT_CONTEXT,
    tokenizerId = "aicore:gemini-nano",
    // AiCoreEngine formats its own prompt (a flattened transcript), same posture as a cloud
    // spec — PLAIN means "the engine handles templating, not domain/template".
    templateId = TemplateId.PLAIN,
    runtime = Runtime.AICORE_NANO,
)

fun LocalModel.toSpec(): ModelSpec = ModelSpec(
    id = "local:$name",
    // The raw filename minus the extension: short enough for the top bar, and
    // on-device needs no marker — only cloud is special (watched, rule 2).
    displayName = name.removeSuffix(".gguf"),
    family = "gguf",
    contextWindow = 8192, // default; the native loader reads the real value at load
    tokenizerId = "llama.cpp:$name",
    templateId = TemplateId.CHATML, // default; future: detect from GGUF metadata
    runtime = Runtime.LOCAL_GGUF,
    modelPath = path,
    // Local GGUF vision (mmproj) and search (app-side SearchProvider) are both out
    // of scope this pass — see docs/design/daily-driver.md §Not-in-this-pass.
    supportsVision = false,
    supportsSearch = false,
)

fun CloudProvider.toSpec(): ModelSpec = ModelSpec(
    id = "cloud:$id",
    displayName = "☁ $displayName · $model",
    family = kind.name.lowercase(),
    contextWindow = contextWindow,
    tokenizerId = "cloud:$model",
    templateId = TemplateId.PLAIN, // unused: cloud engines format payloads natively
    runtime = Runtime.CLOUD,
    providerId = id,
    watched = true,
    // Per-instance (model ids are free-typed, no catalog to infer from).
    supportsVision = supportsVision,
    // Per-kind (server-side search only exists for some providers).
    supportsSearch = kind.supportsSearch,
)
