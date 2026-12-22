package dev.fonebrew.data.device

import java.io.IOException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CdcSerialTransportTest {
    @Test
    fun fragmentedAndCoalescedReadsKeepEveryByte() = runTest {
        val usb = FakeConnection()
        usb.packets.add(byteArrayOf(1))
        usb.packets.add(byteArrayOf(2, 3, 4, 5))
        val link = CdcSerialTransport.open(usb, 0, 1, 115200)
        assertArrayEquals(byteArrayOf(1, 2), link.read(2))
        assertArrayEquals(byteArrayOf(3), link.read(1))
        assertArrayEquals(byteArrayOf(4, 5), link.read(2))
        assertEquals(2, usb.readTimeouts.size)
    }

    @Test
    fun deadlineLimitsNativePollingAndPreservesPartialRead() = runTest {
        val usb = FakeConnection()
        usb.packets.add(byteArrayOf(21))
        val link = CdcSerialTransport.open(usb, 0, 1, 115200) { testScheduler.currentTime }
        val failure = expectIoFailure { link.read(2, 5) }
        assertTrue(failure.message.orEmpty().contains("timed out (1/2 bytes)"))
        assertEquals(listOf(5, 5, 3, 1), usb.readTimeouts)
        usb.packets.add(byteArrayOf(22))
        assertArrayEquals(byteArrayOf(21, 22), link.read(2))
    }

    @Test
    fun partialWritesAdvanceByAcceptedBytesAndZeroProgressIsBounded() = runTest {
        val usb = FakeConnection()
        usb.writeResults.addAll(listOf(1, 0, 2, 2))
        val link = CdcSerialTransport.open(usb, 0, 1, 115200) { testScheduler.currentTime }
        link.write(byteArrayOf(1, 2, 3, 4, 5))
        assertEquals(listOf(1, 2, 3, 4, 5).map(Int::toByte), usb.written)
        repeat(8) { usb.writeResults.add(0) }
        assertTrue(expectIoFailure { link.write(byteArrayOf(9)) }.message.orEmpty().contains("stalled"))
        assertEquals(12, usb.writeCalls)
    }

    @Test
    fun failedClaimAndShortLineCodingReleaseOnlyAcquiredInterfaces() {
        val cannotClaim = FakeConnection().apply { refusedClaim = 1 }
        val claimFailure = runCatching { CdcSerialTransport.open(cannotClaim, 0, 1, 115200) }.exceptionOrNull()
        assertTrue(claimFailure is IOException)
        assertEquals(listOf(0), cannotClaim.released)
        assertTrue(cannotClaim.closed)
        assertEquals(emptyList<Int>(), cannotClaim.controlRequests)

        val shortCoding = FakeConnection().apply { controlResult = 6 }
        val codingFailure = runCatching { CdcSerialTransport.open(shortCoding, 0, 1, 115200) }.exceptionOrNull()
        assertTrue(codingFailure is IOException)
        assertEquals(listOf(1, 0), shortCoding.released)
        assertTrue(shortCoding.closed)
    }

    @Test
    fun checksDtrResultAndCloseIsIdempotent() = runTest {
        val usb = FakeConnection()
        val link = CdcSerialTransport.open(usb, 0, 1, 115200)
        usb.controlResult = -1
        assertTrue(expectIoFailure { link.setDtr(true) }.message.orEmpty().contains("SET_CONTROL_LINE_STATE"))
        assertEquals(listOf(0x20, 0x22), usb.controlRequests)
        link.close()
        link.close()
        assertEquals(listOf(1, 0), usb.released)
        assertTrue(expectIoFailure { link.read(1) }.message.orEmpty().contains("closed"))
    }

    @Test
    fun drainClearsBufferedBytesAndCancellationStopsPolling() = runTest {
        val usb = FakeConnection()
        usb.packets.add(byteArrayOf(1, 2))
        val link = CdcSerialTransport.open(usb, 0, 1, 115200) { testScheduler.currentTime }
        assertArrayEquals(byteArrayOf(1), link.read(1))
        link.drain()
        val job = launch {
            link.read(1)
            fail("Expected the empty read to be cancelled")
        }
        runCurrent()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        usb.packets.add(byteArrayOf(3))
        assertArrayEquals(byteArrayOf(3), link.read(1))
    }

    private suspend fun expectIoFailure(block: suspend () -> Unit): IOException {
        try {
            block()
        } catch (failure: IOException) {
            return failure
        }
        throw AssertionError("Expected an I/O failure")
    }

    private class FakeConnection : CdcConnection {
        override val readPacketSize = 4
        override val writePacketSize = 4
        val packets = ArrayDeque<ByteArray>()
        val writeResults = ArrayDeque<Int>()
        val readTimeouts = mutableListOf<Int>()
        val written = mutableListOf<Byte>()
        val released = mutableListOf<Int>()
        val controlRequests = mutableListOf<Int>()
        var writeCalls = 0
        var refusedClaim: Int? = null
        var controlResult: Int? = null
        var closed = false

        override fun claim(interfaceId: Int): Boolean = interfaceId != refusedClaim
        override fun release(interfaceId: Int) {
            released.add(interfaceId)
        }

        override fun control(request: Int, value: Int, interfaceId: Int, data: ByteArray?, timeoutMs: Int): Int {
            controlRequests.add(request)
            return controlResult ?: (data?.size ?: 0)
        }

        override fun read(buffer: ByteArray, timeoutMs: Int): Int {
            readTimeouts.add(timeoutMs)
            val packet = packets.removeFirstOrNull() ?: return 0
            packet.copyInto(buffer)
            return packet.size
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
            writeCalls++
            val count = writeResults.removeFirstOrNull() ?: length
            written.addAll(buffer.slice(offset until offset + count))
            return count
        }

        override fun close() {
            closed = true
        }
    }
}
