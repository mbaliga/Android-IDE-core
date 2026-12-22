package dev.fonebrew.domain.device.flipper.rpc

import dev.fonebrew.domain.device.usb.SerialLink
import java.io.File
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperRpcSessionTest {
    private val vectors = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "fixtures/devices/flipper/rpc/vectors.txt") }
        .first { it.isFile }
        .readLines()
        .associate { line ->
            val (name, hex) = line.split(" ")
            name to hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        }
    private val ping = ByteArray(128) { it.toByte() }

    @Test
    fun goldenRequestsAndCoalescedRepliesAcrossTheCliTransition() = runTest {
        val link = link("version_response", "ping_response", "info_first", "info_last", "stop_response")
        FlipperRpcSession.use(link) {
            assertArrayEquals(ping, it.ping(ping))
            assertEquals(mapOf("firmware_version" to "1.5.1"), it.deviceInfo())
        }
        val expected = listOf("version_request", "ping_request", "info_request", "stop_request")
        assertEquals(expected.size + 1, link.writes.size)
        assertEquals("start_rpc_session\r", link.writes[0].decodeToString())
        expected.forEachIndexed { index, name -> assertArrayEquals(name, vectors.getValue(name), link.writes[index + 1]) }
        assertEquals(listOf(true, false), link.dtr)
        assertTrue(link.remaining.isEmpty())
    }

    @Test
    fun terminalCommandErrorIsDistinctFromTransportFailure() = runTest {
        val link = link("version_response", "busy", "info_first", "info_last", "stop_response")
        FlipperRpcSession.use(link) {
            val error = runCatching { it.ping(ping) }.exceptionOrNull()
            assertTrue(error is FlipperRpcSession.CommandFailed)
            assertEquals(4u, (error as FlipperRpcSession.CommandFailed).status)
            assertEquals(mapOf("firmware_version" to "1.5.1"), it.deviceInfo())
        }
    }

    @Test
    fun wrongIdInvalidLengthAndDroppedRepliesInvalidateTheSession() = runTest {
        val badLinks = listOf(
            link("version_response", "wrong_id"),
            link("version_response").also { it.remaining.addAll(listOf(0x81.toByte(), 0.toByte())) },
            link("version_response").also { it.remaining.addAll(listOf(0x80.toByte(), 0x80.toByte(), 0x02.toByte())) },
            link("version_response"),
        )
        for (link in badLinks) {
            FlipperRpcSession.use(link) {
                assertTrue(runCatching { it.ping(ping) }.exceptionOrNull() is IOException)
                val writes = link.writes.size
                assertTrue(runCatching { it.deviceInfo() }.exceptionOrNull() is IOException)
                assertEquals(writes, link.writes.size)
            }
            assertEquals(listOf(true, false), link.dtr)
        }
        val reopened = link("version_response", "ping_response")
        FlipperRpcSession.use(reopened) { assertArrayEquals(ping, it.ping(ping)) }
        assertArrayEquals(vectors.getValue("version_request"), reopened.writes[1])
    }

    @Test
    fun unsupportedVersionAndMissingCliEchoBlockTheRpcCaller() = runTest {
        for (link in listOf(link("wrong_version"), FakeLink("Flipper\r\n>: ".encodeToByteArray()))) {
            var entered = false
            val error = runCatching { FlipperRpcSession.use(link) { entered = true } }.exceptionOrNull()
            assertTrue(error is IOException)
            assertEquals(false, entered)
            assertEquals(listOf(true, false), link.dtr)
        }
    }

    private fun link(vararg names: String): FakeLink {
        val text = "Flipper\r\n\r\n>: start_rpc_session\r\n".encodeToByteArray()
        val frames = names.fold(text) { bytes, name -> bytes + vectors.getValue(name) }
        return FakeLink(frames)
    }

    private class FakeLink(bytes: ByteArray) : SerialLink {
        val writes = mutableListOf<ByteArray>()
        val dtr = mutableListOf<Boolean>()
        val remaining = ArrayDeque(bytes.toList())

        override suspend fun write(bytes: ByteArray) {
            writes.add(bytes.copyOf())
        }

        override suspend fun read(n: Int): ByteArray {
            if (remaining.size < n) awaitCancellation()
            return ByteArray(n) { remaining.removeFirst() }
        }

        override suspend fun setDtr(asserted: Boolean) {
            dtr.add(asserted)
        }
    }
}
