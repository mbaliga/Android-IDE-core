// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.flavor

import android.content.Context
import dev.fonebrew.inference.InferenceEngine

object GeminiNano { const val IN_THIS_BUILD = false; fun engine(c: Context): InferenceEngine? = null }
/** Apple's rules on what a model may be used for match Google's, so the list of models is the same as on Play. */
object InvocationFeatures { const val CATALOG_POLICY_SAFE_ONLY = true }
