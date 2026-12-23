package dev.fonebrew.domain.agent

import dev.fonebrew.domain.model.ModelSpec
import dev.fonebrew.domain.model.Runtime

/**
 * Which model the agent starts with. Binding rule 2: on-device is always the default and cloud is
 * opt-in per use, never preselected. So the default is the biggest runnable ON-DEVICE model, since size
 * is what decides whether a small coding job gets done (docs/phone-proof.md has the counts); if only
 * cloud models are runnable the default is `null` and the user must tap a cloud model explicitly
 * (the Run button stays disabled until they do), which is the opt-in.
 */
object AgentModelDefault {
    /** [bytes] is the size of a model's file, 0 where it has none. */
    fun defaultModelId(runnable: List<ModelSpec>, bytes: (ModelSpec) -> Long = { 0L }): String? =
        runnable.filter { it.isOnDevice }
            .maxWithOrNull(compareBy({ rank(it.runtime) }, { bytes(it) }))?.id

    /** A model below about 4B: in our tries it finished one small coding job in ten. */
    fun seldomFinishes(bytes: Long): Boolean = bytes in 1 until ABOUT_4B

    // The stand-in that only repeats what you say comes last: it can't do any of this.
    private fun rank(runtime: Runtime) = when (runtime) {
        Runtime.LOCAL_GGUF -> 2
        Runtime.AICORE_NANO -> 1
        else -> 0
    }

    private const val ABOUT_4B = 2_300_000_000L

    /** True when there are runnable models but none is on-device, so the screen must say that
     *  choosing a model means choosing a cloud (watched) one. */
    fun needsExplicitCloudChoice(runnable: List<ModelSpec>): Boolean =
        runnable.isNotEmpty() && runnable.none { it.isOnDevice }
}
