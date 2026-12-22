package dev.fonebrew.domain.device.flipper

import dev.fonebrew.domain.device.usb.SerialLink
import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull

/** A transport-level classification. Both STM32 IDs are shared with unrelated devices. */
data class FlipperUsbDescriptor(
    val vendorId: Int,
    val productId: Int,
    val manufacturer: String?,
    val hasCdcAcm: Boolean,
    val hasDfuMode: Boolean,
) {
    val mode: Mode
        get() = when {
            vendorId == 0x0483 && productId == 0x5740 && hasCdcAcm &&
                manufacturer == "Flipper Devices Inc." -> Mode.NORMAL_CANDIDATE
            vendorId == 0x0483 && productId == 0xdf11 && hasDfuMode -> Mode.SHARED_DFU
            else -> Mode.OTHER
        }

    enum class Mode { NORMAL_CANDIDATE, SHARED_DFU, OTHER }
}

/** New instance for each attachment, regardless of whether the USB address gets reused. */
class FlipperAttachment(
    val descriptor: FlipperUsbDescriptor,
    private val isCurrent: () -> Boolean,
) {
    /** Inspection takes place over the same leased connection that supplied these descriptors. */
    suspend fun identify(link: SerialLink?): FlipperIdentity {
        if (!isCurrent()) return FlipperIdentity.Uncertain(DISCONNECTED)
        when (descriptor.mode) {
            FlipperUsbDescriptor.Mode.OTHER -> return FlipperIdentity.Other
            FlipperUsbDescriptor.Mode.SHARED_DFU ->
                return FlipperIdentity.Uncertain("Shared STM32 DFU interface")
            FlipperUsbDescriptor.Mode.NORMAL_CANDIDATE -> Unit
        }
        if (link == null) return FlipperIdentity.Uncertain("USB permission or serial link unavailable")
        val info = try {
            withTimeoutOrNull(2_000L) {
                link.setDtr(true)
                link.drain()
                link.write("device_info\r".encodeToByteArray())
                readDeviceInfo(link)
            }
        } catch (_: IOException) {
            null
        }
        return when {
            !isCurrent() -> FlipperIdentity.Uncertain(DISCONNECTED)
            info == null -> FlipperIdentity.Uncertain("Flipper device info could not be verified")
            else -> FlipperIdentity.Normal(info)
        }
    }

    /** Check freshness again at use time, so an earlier identity cannot authorize a new session. */
    fun allows(identity: FlipperIdentity, operation: FlipperOperation, api: FlipperVersion? = null): Boolean {
        if (!isCurrent() || identity !is FlipperIdentity.Normal || identity.info.attachment !== this) return false
        val info = identity.info
        val knownRpc = info.firmware == "1.5.1" && info.rpc == RPC_VERSION
        return when (operation) {
            FlipperOperation.SERIAL_CONSOLE -> true
            FlipperOperation.RPC_INSPECTION -> knownRpc
            FlipperOperation.APP_DEPLOYMENT -> knownRpc && info.appApi == SDK_VERSION &&
                api != null && api.major == info.appApi.major && api.minor in 0..info.appApi.minor
            FlipperOperation.FIRMWARE_UPDATE -> knownRpc
            FlipperOperation.DFU_RECOVERY -> false
        }
    }

    private suspend fun readDeviceInfo(link: SerialLink): FlipperFirmware? {
        val fields = mutableMapOf<String, String>()
        val line = StringBuilder()
        repeat(MAX_REPLY_BYTES) {
            val value = link.read(1).single().toInt() and 0xff
            if (value == '\n'.code) {
                val separator = line.indexOf(":")
                if (separator > 0) {
                    val key = line.substring(0, separator).trim()
                    if (key in INFO_FIELDS) {
                        if (fields.put(key, line.substring(separator + 1).trim()) != null) return null
                        if (key == "protobuf_version_minor") return firmware(fields)
                    }
                }
                line.clear()
            } else if (value != '\r'.code) {
                if (line.length == MAX_LINE_BYTES) return null
                line.append(value.toChar())
            }
        }
        return null
    }

    private fun firmware(fields: Map<String, String>): FlipperFirmware? {
        if (fields["device_info_major"] != "2" || fields["hardware_target"] != "7" ||
            fields["firmware_target"] != "7"
        ) return null
        val version = fields["firmware_version"]?.takeIf(VERSION::matches) ?: return null
        val rpc = fields.version("protobuf_version") ?: return null
        val api = fields.version("firmware_api") ?: return null
        return FlipperFirmware(this, version, rpc, api)
    }

    private fun Map<String, String>.version(prefix: String): FlipperVersion? {
        val major = get("${prefix}_major")?.toIntOrNull()?.takeIf { it in 0..65535 } ?: return null
        val minor = get("${prefix}_minor")?.toIntOrNull()?.takeIf { it in 0..65535 } ?: return null
        return FlipperVersion(major, minor)
    }

    private companion object {
        val RPC_VERSION = FlipperVersion(0, 25)
        val SDK_VERSION = FlipperVersion(88, 2)
        const val DISCONNECTED = "USB attachment changed"
        const val MAX_REPLY_BYTES = 8192
        const val MAX_LINE_BYTES = 256
        val VERSION = Regex("[0-9][A-Za-z0-9._+-]{0,39}")
        val INFO_FIELDS = setOf(
            "device_info_major", "hardware_target", "firmware_target", "firmware_version",
            "firmware_api_major", "firmware_api_minor", "protobuf_version_major", "protobuf_version_minor",
        )
    }
}

enum class FlipperOperation { SERIAL_CONSOLE, RPC_INSPECTION, APP_DEPLOYMENT, FIRMWARE_UPDATE, DFU_RECOVERY }

data class FlipperVersion(val major: Int, val minor: Int)

class FlipperFirmware internal constructor(
    internal val attachment: FlipperAttachment,
    val firmware: String,
    val rpc: FlipperVersion,
    val appApi: FlipperVersion,
)

sealed interface FlipperIdentity {
    data class Normal internal constructor(val info: FlipperFirmware) : FlipperIdentity
    data class Uncertain(val reason: String) : FlipperIdentity
    data object Other : FlipperIdentity
}
