package dev.fonebrew.data.device

import dev.fonebrew.domain.device.usb.SerialLink
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.TimeSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal interface CdcConnection {
    val readPacketSize: Int
    val writePacketSize: Int

    fun claim(interfaceId: Int): Boolean
    fun release(interfaceId: Int)
    fun control(request: Int, value: Int, interfaceId: Int, data: ByteArray?, timeoutMs: Int): Int
    fun read(buffer: ByteArray, timeoutMs: Int): Int
    fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int
    fun close()
}

internal class CdcSerialTransport private constructor(
    private val connection: CdcConnection,
    private val controlId: Int,
    private val claimed: List<Int>,
    private val nowMs: () -> Long,
) : SerialLink {
    private val closed = AtomicBoolean()
    private val reading = Mutex()
    private val writing = Mutex()
    private val packet = ByteArray(connection.readPacketSize)
    private var pending = ByteArray(0)
    private var pendingOffset = 0

    override suspend fun read(n: Int): ByteArray = read(n, 5_000)

    override suspend fun read(n: Int, timeoutMs: Long): ByteArray = reading.withLock {
        require(n >= 0 && timeoutMs >= 0)
        checkActive()
        val started = nowMs()
        val result = ByteArray(n)
        var received = 0
        try {
            while (received < n) {
                checkActive()
                if (pendingOffset == pending.size) {
                    val wait = remaining(started, timeoutMs)
                    if (wait <= 0) throw IOException("USB read timed out ($received/$n bytes)")
                    val count = connection.read(packet, wait)
                    if (count <= 0) {
                        delay(2)
                        continue
                    }
                    if (count > packet.size) throw IOException("Invalid USB read length: $count")
                    pending = packet.copyOf(count)
                    pendingOffset = 0
                    checkActive()
                }
                val take = minOf(n - received, pending.size - pendingOffset)
                pending.copyInto(result, received, pendingOffset, pendingOffset + take)
                pendingOffset += take
                received += take
            }
        } catch (failure: Exception) {
            if (received > 0) {
                pending = result.copyOf(received) + pending.copyOfRange(pendingOffset, pending.size)
                pendingOffset = 0
            }
            throw failure
        }
        result
    }

    override suspend fun write(bytes: ByteArray) = writing.withLock {
        checkActive()
        var offset = 0
        var stalled = 0
        var lastProgress = nowMs()
        while (offset < bytes.size) {
            checkActive()
            val wait = remaining(lastProgress, WRITE_TIMEOUT_MS)
            if (wait <= 0) throw IOException("USB write timed out at offset $offset")
            val length = minOf(connection.writePacketSize, bytes.size - offset)
            val count = connection.write(bytes, offset, length, wait)
            checkActive()
            if (count !in 0..length) throw IOException("USB write failed at offset $offset ($count)")
            if (count == 0) {
                if (++stalled == MAX_ZERO_WRITES) throw IOException("USB write stalled at offset $offset")
                delay(2)
            } else {
                offset += count
                stalled = 0
                lastProgress = nowMs()
            }
        }
    }

    override suspend fun drain() = reading.withLock {
        checkActive()
        pending = ByteArray(0)
        pendingOffset = 0
        repeat(8) {
            checkActive()
            if (connection.read(packet, 20) <= 0) return@withLock
        }
    }

    override suspend fun setDtr(asserted: Boolean) = writing.withLock {
        checkActive()
        val value = if (asserted) 1 else 0
        val count = connection.control(SET_CONTROL_LINE_STATE, value, controlId, null, POLL_MS)
        checkActive()
        if (count != 0) throw IOException("USB SET_CONTROL_LINE_STATE failed ($count)")
    }

    fun close() {
        if (closed.compareAndSet(false, true)) release(connection, claimed)
    }

    private suspend fun checkActive() {
        currentCoroutineContext().ensureActive()
        if (closed.get()) throw IOException("USB connection closed")
    }

    private fun remaining(started: Long, budget: Long): Int =
        (budget - (nowMs() - started)).coerceIn(0, POLL_MS.toLong()).toInt()

    companion object {
        private const val POLL_MS = 100
        private const val WRITE_TIMEOUT_MS = 2_000L
        private const val MAX_ZERO_WRITES = 8
        private const val SET_LINE_CODING = 0x20
        private const val SET_CONTROL_LINE_STATE = 0x22

        fun open(
            connection: CdcConnection,
            controlId: Int,
            dataId: Int,
            baud: Int,
            nowMs: (() -> Long)? = null,
        ): CdcSerialTransport {
            val claimed = mutableListOf<Int>()
            try {
                require(baud > 0 && connection.readPacketSize > 0 && connection.writePacketSize > 0)
                for (id in listOf(controlId, dataId).distinct()) {
                    if (!connection.claim(id)) throw IOException("Could not claim USB interface $id")
                    claimed.add(id)
                }
                val lineCoding = ByteArray(7)
                for (index in 0..3) lineCoding[index] = (baud ushr (8 * index)).toByte()
                lineCoding[6] = 8 // 8N1
                val count = connection.control(SET_LINE_CODING, 0, controlId, lineCoding, POLL_MS)
                if (count != lineCoding.size) throw IOException("USB SET_LINE_CODING failed ($count)")
                val clock = TimeSource.Monotonic.markNow()
                return CdcSerialTransport(connection, controlId, claimed, nowMs ?: { clock.elapsedNow().inWholeMilliseconds })
            } catch (failure: Throwable) {
                release(connection, claimed)
                throw failure
            }
        }

        private fun release(connection: CdcConnection, claimed: List<Int>) {
            claimed.asReversed().forEach { runCatching { connection.release(it) } }
            connection.close()
        }
    }
}
