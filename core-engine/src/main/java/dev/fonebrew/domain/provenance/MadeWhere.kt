// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.provenance

/**
 * Where a turn was made, told from the name kept with it. A picture or an object is made by something that
 * is no chat model, so looking the name up among the models finds nothing, and it would go unmarked.
 */
object MadeWhere {
    /** True for the cloud, false for this phone, null when the name alone doesn't say. */
    fun cloud(modelId: String?): Boolean? = when {
        modelId == null -> null
        modelId.startsWith("cloud:") -> true
        // Pictures were once kept under these names, and only a provider's got the first.
        modelId.startsWith("image:") -> true
        modelId.startsWith("sd:") || modelId == OBJECT_HERE -> false
        modelId.startsWith("object3d:") -> true
        else -> null
    }

    private const val OBJECT_HERE = "object3d:on-device"
}
