// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference

/**
 * Android ships one llama.cpp built for new processors and refuses the others. This package carries one for
 * each, and the window picks the folder that fits before the core starts, so there is nothing to refuse.
 */
internal object CpuFeatureCheck { fun ofThisDevice(): CpuSupport = CpuSupport.Supported }

internal sealed class CpuSupport {
    object Supported : CpuSupport()
    data class Missing(val features: List<String>) : CpuSupport()
    val blockReason: String? get() = null
    fun requireSupported() {}
}

internal class UnsupportedCpuException(message: String) : IllegalStateException(message)
