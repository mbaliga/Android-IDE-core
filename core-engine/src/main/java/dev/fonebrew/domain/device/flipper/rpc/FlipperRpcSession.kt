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
class FlipperRpcSession private constructor(private val link: SerialLink) {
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

    private suspend fun version(): Version {
        val fields = decodeProto(exchange(39, 40).singleMessage())
        return Version(fields.uint(1), fields.uint(2))
    }

    private suspend fun exchange(
        requestTag: Int,
        responseTag: Int,
        payload: ByteArray = ByteArray(0),
    ): List<ByteArray> = mutex.withLock {
        if (closed) throw IOException("Flipper RPC session closed")
        try {
            withTimeoutOrNull(EXCHANGE_MS) { sendAndReceive(requestTag, responseTag, payload) }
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
    ): List<ByteArray> {
        if (nextId == 0u) throw IOException("Flipper RPC command IDs exhausted")
        val id = nextId++
        link.write(requestFrame(id, requestTag, payload))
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
