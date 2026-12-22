// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.device.DeviceSpec
import dev.fonebrew.phone.Phone

object DeviceInfo { fun read(c: Context): DeviceSpec = Phone.device().let { DeviceSpec(totalRamBytes = it.ram, availRamBytes = it.free, abis = listOf(it.abi)) } }
