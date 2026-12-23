// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference.image

import dev.fonebrew.data.ImageStore
import dev.fonebrew.domain.image.ImageEngine
import dev.fonebrew.domain.image.ImageParams

/** Making pictures on the phone itself is Android only for now; the iPhone lists no model for it, so nothing gets here. */
class SdImageEngine(modelPath: String, store: ImageStore) : ImageEngine {
    override val id = "sd-local"; override val displayName = "On this phone"; override val onDevice = true
    override suspend fun generate(prompt: String, params: ImageParams): String = throw IllegalStateException("This build can't make pictures on the phone.")
    fun release() {}
}
