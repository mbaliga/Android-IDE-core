package dev.fonebrew.flavor

import android.content.Context
import dev.fonebrew.inference.AiCoreEngine
import dev.fonebrew.inference.InferenceEngine
import dev.fonebrew.ui.onboarding.AiCoreAvailability

/** The phone's own Gemini Nano, in the builds that carry Google's library for it (full and play). */
object GeminiNano {
    const val IN_THIS_BUILD: Boolean = true
    fun engine(context: Context): InferenceEngine? = AiCoreEngine(context)
    suspend fun worksHere(context: Context): Boolean = AiCoreAvailability.probe(context)
}
