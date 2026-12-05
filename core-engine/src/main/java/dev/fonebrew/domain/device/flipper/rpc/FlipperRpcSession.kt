package dev.fonebrew.domain.device.flipper.rpc

import dev.fonebrew.domain.device.usb.SerialLink
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Exclusive CLI-to-RPC session for official firmware 1.5.1. The caller holds the current device's
 * USB lease throughout [use], after checking device identity and firmware on that lease.
 */
class FlipperRpcSession private constructor(private val link: SerialLink) : FlipperDeviceRpc {
    data class Version(val major: UInt, val minor: UInt)

    class CommandFailed(val commandId: UInt, val status: UInt) :
        IOException("Flipper RPC request $commandId returned status $status")

    private val mutex = Mutex()
    private var nextId = 1u
    @Volatile private var closed = false

    suspend fun ping(bytes: ByteArray): ByteArray {
        require(bytes.size <= 512)
        val reply = exchange(5, 6, encodeBytes(1, bytes)).singleMessage()
        val echo = decodeProto(reply).payload(1) ?: ByteArray(0)
        if (!bytes.contentEquals(echo)) throw IOException("Flipper RPC ping reply did not match")
        return echo
    }

    /** Only firmware and build metadata leaves this API. Hardware UIDs and network IDs stay private. */
    suspend fun deviceInfo(): Map<String, String> {
        val info = mutableMapOf<String, String>()
        for (response in exchange(32, 33)) {
            val fields = decodeProto(response)
            val key = fields.payload(1)?.decodeToString(throwOnInvalidSequence = true)
                ?: throw IOException("Flipper device info is missing a key")
            if (key !in PUBLIC_INFO_FIELDS) continue
            val value = fields.payload(2)?.decodeToString(throwOnInvalidSequence = true).orEmpty()
            if (info.put(key, value) != null) throw IOException("Duplicate Flipper device info field")
        }
        if (info.isEmpty()) throw IOException("Flipper returned no supported device info")
        return info.toMap()
    }


    // ---- Storage (flipperzero-protobuf 0.25, storage.proto; Main tags from flipper.proto) ----

    override suspend fun stat(path: String): FlipperFileStat? {
        val reply = try {
            exchange(24, 25, encodeString(1, path)).singleMessage()
        } catch (failure: CommandFailed) {
            if (failure.status == STATUS_STORAGE_NOT_EXIST) return null
            throw failure
        }
        val file = decodeProto(reply).payload(1) ?: return FlipperFileStat(isDirectory = false, size = 0)
        val fields = decodeProto(file)
        return FlipperFileStat(isDirectory = fields.uint(1) == 1u, size = fields.uint(3).toLong())
    }

    /** Creating a directory that already exists is not an error; any other failure is. */
    override suspend fun mkdir(path: String) {
        try {
            exchange(13, 4, encodeString(1, path)).singleMessage()
        } catch (failure: CommandFailed) {
            if (failure.status != STATUS_STORAGE_EXIST) throw failure
        }
    }

    override suspend fun writeFile(path: String, data: ByteArray) {
        require(data.size <= MAX_WRITE_BYTES) { "file too large for one RPC write" }
        val timeout = EXCHANGE_MS + 7_000L + data.size / 8L
        exchangeFrames(4, timeout) { id ->
            val chunks = if (data.isEmpty()) listOf(ByteArray(0)) else (0 until data.size step WRITE_CHUNK).map { data.copyOfRange(it, minOf(it + WRITE_CHUNK, data.size)) }
            chunks.mapIndexed { index, chunk ->
                // Every frame names the path; the file message carries this chunk's bytes (field 4 of File).
                val file = encodeMessage(2, if (chunk.isEmpty()) ByteArray(0) else encodeBytes(4, chunk))
                requestFrame(id, 11, concat(encodeString(1, path), file), hasNext = index != chunks.lastIndex)
            }
        }.singleMessage()
    }

    /** Device-computed MD5 as lowercase hex. The device protocol offers nothing stronger; the host checks SHA-256 before sending. */
    override suspend fun md5(path: String): String {
        val reply = exchange(14, 15, encodeString(1, path)).singleMessage()
        return decodeProto(reply).payload(1)?.decodeToString(throwOnInvalidSequence = true)?.lowercase()
            ?: throw IOException("Flipper returned no MD5")
    }

    override suspend fun delete(path: String, recursive: Boolean) {
        exchange(12, 4, concat(encodeString(1, path), encodeBool(2, recursive))).singleMessage()
    }

    override suspend fun rename(oldPath: String, newPath: String) {
        exchange(30, 4, concat(encodeString(1, oldPath), encodeString(2, newPath))).singleMessage()
    }

    // ---- Application ----

    override suspend fun startApp(path: String) {
        exchange(16, 4, encodeString(1, path)).singleMessage()
    }

    override suspend fun appLocked(): Boolean {
        val reply = exchange(17, 18).singleMessage()
        return decodeProto(reply).uint(1) == 1u
    }

    override suspend fun exitApp() {
        exchange(47, 4).singleMessage()
    }

    override suspend fun appError(): FlipperAppError {
        val fields = decodeProto(exchange(63, 64).singleMessage())
        return FlipperAppError(fields.uint(1), fields.payload(2)?.decodeToString(throwOnInvalidSequence = true).orEmpty())
    }

    // ---- System update ----

    /** Asks the device to apply the staged package. The device reboots; callers must re-identify afterwards. */
    override suspend fun startUpdate(manifestPath: String): UInt {
        val reply = exchange(41, 46, encodeString(1, manifestPath)).singleMessage()
        return decodeProto(reply).uint(1)
    }

    private suspend fun version(): Version {
        val fields = decodeProto(exchange(39, 40).singleMessage())
        return Version(fields.uint(1), fields.uint(2))
    }

    private suspend fun exchange(
        requestTag: Int,
        responseTag: Int,
        payload: ByteArray = ByteArray(0),
        timeoutMs: Long = EXCHANGE_MS,
    ): List<ByteArray> = exchangeFrames(responseTag, timeoutMs) { id -> listOf(requestFrame(id, requestTag, payload)) }

    /** One command ID, any number of request frames (a has_next stream), then the answer. */
    private suspend fun exchangeFrames(
        responseTag: Int,
        timeoutMs: Long,
        frames: (UInt) -> List<ByteArray>,
    ): List<ByteArray> = mutex.withLock {
        if (closed) throw IOException("Flipper RPC session closed")
        try {
            withTimeoutOrNull(timeoutMs) { sendAndReceive(responseTag, frames) }
                ?: throw IOException("Flipper RPC response timed out")
        } catch (failure: Throwable) {
            if (failure !is CommandFailed) closed = true
            throw failure
        }
    }

    private suspend fun sendAndReceive(
        requestTag: Int,
        responseTag: Int,
        payload: ByteArray,
    ): List<ByteArray> = sendAndReceive(responseTag) { id -> listOf(requestFrame(id, requestTag, payload)) }

    private suspend fun sendAndReceive(
        responseTag: Int,
        frames: (UInt) -> List<ByteArray>,
    ): List<ByteArray> {
        if (nextId == 0u) throw IOException("Flipper RPC command IDs exhausted")
        val id = nextId++
        for (frame in frames(id)) link.write(frame)
        var totalBytes = 0
        val answers = mutableListOf<ByteArray>()
        repeat(MAX_FRAMES) {
            val frame = readFrame()
            totalBytes += frame.size
            if (totalBytes > MAX_RESPONSE_BYTES) throw IOException("Flipper RPC response exceeded byte limit")
            val fields = decodeProto(frame)
            if (fields.uint(1) != id) throw IOException("Unexpected Flipper RPC command ID")
            val hasNext = fields.uint(3)
            if (hasNext > 1u) throw IOException("Invalid Flipper RPC continuation flag")
            val status = fields.uint(2)
            if (status != 0u) {
                if (hasNext == 1u) throw IOException("Flipper RPC error was marked as a continuation")
                throw CommandFailed(id, status)
            }
            answers.add(fields.payload(responseTag) ?: throw IOException("Unexpected Flipper RPC response"))
            if (hasNext == 0u) return answers
        }
        throw IOException("Flipper RPC response exceeded frame limit")
    }

    private suspend fun readFrame(): ByteArray {
        var length = 0
        repeat(3) { index ->
            val value = link.read(1).single().toInt() and 0xff
            length = length or ((value and 127) shl (index * 7))
            if (length > MAX_RPC_FRAME) throw IOException("Flipper RPC frame too large")
            if (value < 128) {
                if (length == 0 || (index != 0 && value == 0)) throw IOException("Invalid Flipper RPC frame length")
                return link.read(length)
            }
        }
        throw IOException("Overlong Flipper RPC frame length")
    }

    private suspend fun awaitCliToken(token: String) {
        val target = token.encodeToByteArray()
        var matched = 0
        repeat(8192) {
            val byte = link.read(1).single()
            matched = when (byte) {
                target[matched] -> matched + 1
                target[0] -> 1
                else -> 0
            }
            if (matched == target.size) return
        }
        throw IOException("Flipper CLI handshake exceeded byte limit")
    }

    private suspend fun close() = withContext(NonCancellable) {
        try {
            withTimeoutOrNull(500L) {
                mutex.withLock {
                    if (!closed) sendAndReceive(19, 4, ByteArray(0))
                }
            }
        } catch (_: IOException) {
            // The scoped caller still releases the underlying USB link.
        } finally {
            closed = true
            try {
                withTimeoutOrNull(500L) { link.setDtr(false) }
            } catch (_: IOException) {
                // USB detach can race DTR reset.
            }
        }
    }

    private fun List<ByteArray>.singleMessage(): ByteArray =
        singleOrNull() ?: throw IOException("Expected one Flipper RPC response")

    companion object {
        private const val EXCHANGE_MS = 3_000L
        private const val STATUS_STORAGE_EXIST = 6u
        private const val STATUS_STORAGE_NOT_EXIST = 7u
        private const val WRITE_CHUNK = 512
        internal const val MAX_WRITE_BYTES = 64 * 1024 * 1024
        private const val MAX_FRAMES = 256
        private const val MAX_RESPONSE_BYTES = 131_072
        private const val START_COMMAND = "start_rpc_session\r"
        private val PINNED_VERSION = Version(0u, 25u)
        private val PUBLIC_INFO_FIELDS = setOf(
            "device_info_major", "device_info_minor", "hardware_model", "hardware_target",
            "firmware_version", "firmware_target", "firmware_commit",
            "firmware_api_major", "firmware_api_minor", "protobuf_version_major", "protobuf_version_minor",
        )

        suspend fun <T> use(link: SerialLink, block: suspend (FlipperRpcSession) -> T): T {
            val session = FlipperRpcSession(link)
            var ready = false
            try {
                withTimeoutOrNull(EXCHANGE_MS) {
                    link.setDtr(true)
                    session.awaitCliToken("\r\n>: ")
                    link.write(START_COMMAND.encodeToByteArray())
                    session.awaitCliToken(START_COMMAND + "\n")
                    true
                } ?: throw IOException("Flipper CLI handshake timed out")
                val actual = session.version()
                if (actual != PINNED_VERSION) throw IOException("Unsupported Flipper RPC version ${actual.major}.${actual.minor}")
                ready = true
                return block(session)
            } finally {
                if (!ready) session.closed = true
                session.close()
            }
        }
    }
}

data class FlipperFileStat(val isDirectory: Boolean, val size: Long)

data class FlipperAppError(val code: UInt, val text: String)

/** What deploy and update logic needs from a live RPC session; tests substitute a fake. */
interface FlipperDeviceRpc {
    suspend fun stat(path: String): FlipperFileStat?
    suspend fun mkdir(path: String)
    suspend fun writeFile(path: String, data: ByteArray)
    suspend fun md5(path: String): String
    suspend fun delete(path: String, recursive: Boolean = false)
    suspend fun rename(oldPath: String, newPath: String)
    suspend fun startApp(path: String)
    suspend fun appLocked(): Boolean
    suspend fun exitApp()
    suspend fun appError(): FlipperAppError
    suspend fun startUpdate(manifestPath: String): UInt
}
