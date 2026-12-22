// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.device.DeviceSpec
import java.io.File

object DeviceInfo {
    fun read(context: Context): DeviceSpec {
        val m = runCatching { File("/proc/meminfo").readLines() }.getOrDefault(emptyList())
        fun kb(name: String) = m.firstOrNull { it.startsWith("$name:") }?.filter(Char::isDigit)?.toLongOrNull() ?: 0L
        return DeviceSpec(
            totalRamBytes = kb("MemTotal") * 1024, availRamBytes = kb("MemAvailable") * 1024,
            abis = listOf(if (System.getProperty("os.arch") == "aarch64") "arm64-v8a" else "x86_64"),
        )
    }
}
