package dev.fonebrew.flavor

import android.content.Context
import dev.fonebrew.inference.InferenceEngine

/** FOSS: Gemini Nano is only reachable through Google's closed library, so this build doesn't offer it. */
object GeminiNano {
    const val IN_THIS_BUILD: Boolean = false
    fun engine(@Suppress("UNUSED_PARAMETER") context: Context): InferenceEngine? = null
    suspend fun worksHere(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = false
}
