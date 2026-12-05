package dev.fonebrew.domain.device.flipper

import dev.fonebrew.domain.builds.BuildArtifactEntry
import dev.fonebrew.domain.builds.BuildArtifactRequest
import dev.fonebrew.domain.builds.BuildArtifactType
import dev.fonebrew.domain.device.flipper.rpc.FlipperAppError
import dev.fonebrew.domain.device.flipper.rpc.FlipperDeviceRpc
import dev.fonebrew.domain.device.flipper.rpc.FlipperRpcSession
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.delay

/**
 * A `.fap` that already passed the I08 manifest and SHA-256 check, plus what the build says it targets.
 * Construction re-derives every claim from the bytes, so a caller cannot hand over bytes that disagree
 * with the digest it names. Integrity is not publisher identity: nothing here proves who built it.
 */
class FlipperAppPackage(
    val fileName: String,
    val bytes: ByteArray,
    val sha256: String,
    val sdkApi: FlipperVersion,
    val firmware: String,
    val category: String = "Tools",
) {
    init {
        require(FILE_NAME.matches(fileName)) { "unsafe app file name" }
        require(CATEGORY.matches(category)) { "unsafe app category" }
        require(bytes.size in 4..MAX_FAP) { "app size out of range" }
        require(bytes[0] == 0x7f.toByte() && bytes[1] == 'E'.code.toByte() && bytes[2] == 'L'.code.toByte() && bytes[3] == 'F'.code.toByte()) { "not an ELF" }
        require(sha256 == sha256Hex(bytes)) { "bytes do not match the verified digest" }
    }

    val path: String get() = "/ext/apps/$category/$fileName"

    companion object {
        /**
         * The I08 path: [entry] came out of a verified build artifact and [request] is the correlated run's pin
         * (firmware, SDK). The bytes are re-hashed here so a swap after verification is caught.
         */
        fun fromVerified(entry: BuildArtifactEntry, bytes: ByteArray, request: BuildArtifactRequest): FlipperAppPackage {
            require(entry.type == BuildArtifactType.FLIPPER_APP) { "not a Flipper app artifact" }
            require(request.target == "f7" && request.recipe == "fap") { "not an f7 app build" }
            val firmware = requireNotNull(request.firmwareVersion) { "the build names no firmware" }
            val sdk = requireNotNull(request.sdkApi) { "the build names no SDK API" }.split(".")
            require(sdk.size == 2) { "malformed SDK API" }
            val api = FlipperVersion(requireNotNull(sdk[0].toIntOrNull()), requireNotNull(sdk[1].toIntOrNull()))
            return FlipperAppPackage(entry.name, bytes, entry.sha256, api, firmware)
        }

        const val MAX_FAP = 4 * 1024 * 1024
        private val FILE_NAME = Regex("[a-z0-9_]{1,40}\\.fap")
        private val CATEGORY = Regex("[A-Za-z]{1,24}")
    }
}

sealed interface FlipperCompatibility {
    data object Compatible : FlipperCompatibility
    data class Incompatible(val reasons: List<String>) : FlipperCompatibility
}

class FlipperDeployException(message: String) : IOException(message)

sealed interface FlipperLaunch {
    /** The lock status was observed set after the start request. */
    data object Running : FlipperLaunch
    /** Start was accepted, but the app was gone when checked. [error] is whatever the device would say, if anything. */
    data class ExitedImmediately(val error: FlipperAppError?) : FlipperLaunch
}

sealed interface FlipperStop {
    data object NotRunning : FlipperStop
    /** The lock status was observed cleared after the exit request. */
    data object Stopped : FlipperStop
    /** The app does not take RPC exit commands; nothing was stopped. The user must leave it on the device. */
    data object AppIgnoresRemoteExit : FlipperStop
    data object StillRunning : FlipperStop
}

/** H06. Every device-touching step re-checks that this exact attachment is still the verified one. */
class FlipperDeployer(
    private val attachment: FlipperAttachment,
    private val identity: FlipperIdentity,
    private val rpc: FlipperDeviceRpc,
    private val settle: suspend () -> Unit = { delay(SETTLE_MS) },
) {
    fun compatibility(app: FlipperAppPackage): FlipperCompatibility {
        val reasons = mutableListOf<String>()
        val normal = identity as? FlipperIdentity.Normal
        if (normal == null) {
            reasons += "The device is not a verified Flipper."
        } else {
            val info = normal.info
            if (info.firmware != app.firmware) reasons += "The app was built for firmware ${app.firmware}; the device runs ${info.firmware}."
            if (info.appApi.major != app.sdkApi.major || app.sdkApi.minor > info.appApi.minor) {
                reasons += "The app targets SDK API ${app.sdkApi.major}.${app.sdkApi.minor}; the device offers ${info.appApi.major}.${info.appApi.minor}."
            }
            if (!attachment.allows(identity, FlipperOperation.APP_DEPLOYMENT, app.sdkApi) && reasons.isEmpty()) {
                reasons += "This firmware, RPC or SDK version is not one Fonebrew has verified, or the device was re-plugged."
            }
        }
        return if (reasons.isEmpty()) FlipperCompatibility.Compatible else FlipperCompatibility.Incompatible(reasons)
    }

    /**
     * Writes to a temporary name, compares the device's MD5 with the bytes sent, and only then moves it
     * into place, so a failed transfer never replaces a working app. MD5 is the only digest the device
     * offers; the host already checked SHA-256. Returns the staged path.
     */
    suspend fun stage(app: FlipperAppPackage): String {
        requireCompatible(app)
        val temp = app.path + TEMP_SUFFIX
        rpc.mkdir("/ext/apps")
        rpc.mkdir("/ext/apps/${app.category}")
        if (rpc.stat(temp) != null) rpc.delete(temp)
        rpc.writeFile(temp, app.bytes)
        val onDevice = rpc.md5(temp)
        if (onDevice != md5Hex(app.bytes)) {
            runCatching { rpc.delete(temp) }
            throw FlipperDeployException("The Flipper's copy did not match what was sent; the transfer was discarded and the installed app was not touched.")
        }
        requireCompatible(app)
        if (rpc.stat(app.path) != null) rpc.delete(app.path)
        try {
            rpc.rename(temp, app.path)
        } catch (failure: IOException) {
            throw FlipperDeployException("The verified copy is staged at $temp but could not be moved to ${app.path}: ${failure.message}")
        }
        val placed = rpc.stat(app.path)
        if (placed == null || placed.size != app.bytes.size.toLong()) {
            throw FlipperDeployException("After the move the Flipper does not report ${app.path} with the expected size.")
        }
        return app.path
    }

    suspend fun launch(app: FlipperAppPackage): FlipperLaunch {
        requireCompatible(app)
        if (rpc.appLocked()) throw FlipperDeployException("Another app is already running on the Flipper. Nothing was started.")
        try {
            rpc.startApp(app.path)
        } catch (failure: FlipperRpcSession.CommandFailed) {
            throw FlipperDeployException(describeStartFailure(failure.status))
        }
        settle()
        if (rpc.appLocked()) return FlipperLaunch.Running
        return FlipperLaunch.ExitedImmediately(readErrors())
    }

    /** Stopped is reported only after the lock was seen to clear; a refused exit is never reported as a stop. */
    suspend fun stop(): FlipperStop {
        attachmentMustBeCurrent()
        if (!rpc.appLocked()) return FlipperStop.NotRunning
        try {
            rpc.exitApp()
        } catch (failure: FlipperRpcSession.CommandFailed) {
            if (failure.status == STATUS_APP_NOT_RUNNING) return FlipperStop.AppIgnoresRemoteExit
            throw failure
        }
        repeat(STOP_CHECKS) {
            settle()
            if (!rpc.appLocked()) return FlipperStop.Stopped
        }
        return FlipperStop.StillRunning
    }

    /** The device's own last app error, or null when it has none to give (for instance no app is running). */
    suspend fun readErrors(): FlipperAppError? = try {
        rpc.appError()
    } catch (failure: FlipperRpcSession.CommandFailed) {
        if (failure.status == STATUS_APP_NOT_RUNNING || failure.status == STATUS_APP_CMD_ERROR) null else throw failure
    }

    private fun requireCompatible(app: FlipperAppPackage) {
        val verdict = compatibility(app)
        if (verdict is FlipperCompatibility.Incompatible) throw FlipperDeployException(verdict.reasons.joinToString(" "))
    }

    private fun attachmentMustBeCurrent() {
        if (!attachment.allows(identity, FlipperOperation.RPC_INSPECTION)) {
            throw FlipperDeployException("The device is not the verified, currently attached Flipper.")
        }
    }

    private fun describeStartFailure(status: UInt): String = when (status) {
        STATUS_APP_SYSTEM_LOCKED -> "Another app is running on the Flipper. Nothing was started."
        STATUS_APP_CANT_START -> "The Flipper could not start the app (internal error)."
        STATUS_STORAGE_NOT_EXIST -> "The Flipper cannot find the app file."
        else -> "The Flipper refused to start the app (status $status)."
    }

    private companion object {
        const val SETTLE_MS = 600L
        const val STOP_CHECKS = 5
        const val TEMP_SUFFIX = ".fbstage"
        const val STATUS_APP_CANT_START = 16u
        const val STATUS_APP_SYSTEM_LOCKED = 17u
        const val STATUS_STORAGE_NOT_EXIST = 7u
        const val STATUS_APP_NOT_RUNNING = 21u
        const val STATUS_APP_CMD_ERROR = 22u
    }
}

internal fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
internal fun md5Hex(bytes: ByteArray): String = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
