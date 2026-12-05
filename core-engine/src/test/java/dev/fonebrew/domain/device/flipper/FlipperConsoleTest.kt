package dev.fonebrew.domain.device.flipper

import dev.fonebrew.domain.device.usb.SerialLink
import dev.fonebrew.domain.remote.ExecChunk
import java.io.IOException
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperConsoleTest {
    private class Link : SerialLink {
        val writes = mutableListOf<String>()
        val dtr = mutableListOf<Boolean>()
        val inbound = ArrayDeque<Byte>()
        var failWith: IOException? = null
        override suspend fun write(bytes: ByteArray) { writes += bytes.decodeToString() }
        override suspend fun read(n: Int): ByteArray = read(n, 0)
        override suspend fun read(n: Int, timeoutMs: Long): ByteArray {
            failWith?.let { throw it }
            if (inbound.isEmpty()) { kotlinx.coroutines.delay(timeoutMs.coerceAtLeast(1)); throw IOException("USB read timed out (0/$n bytes)") }
            return ByteArray(n) { inbound.removeFirst() }
        }
        override suspend fun setDtr(asserted: Boolean) { dtr += asserted }
    }

    private val device = FakeDevice()

    private suspend fun TestScope.open(link: Link, lease: FlipperLease, out: MutableList<String>, ended: MutableList<String> = mutableListOf()) =
        FlipperConsole.open(device.attachment, device.identity, link, lease, this, { out += it.bytes.decodeToString() }, { ended += it })

    @Test
    fun relaysOutputAndConvertsEnterToCarriageReturn() = runTest {
        val link = Link().apply { "ok>".forEach { inbound.addLast(it.code.toByte()) } }
        val lease = FlipperLease()
        val out = mutableListOf<String>()
        val console = open(link, lease, out)
        advanceTimeBy(50); runCurrent()
        assertEquals("ok>", out.joinToString(""))
        console.send("device_info\n")
        console.send("a\r\nb")
        assertEquals(listOf("\r", "device_info\r", "a\r\nb"), link.writes)
        assertEquals(listOf(true), link.dtr)
        assertEquals("serial console", lease.heldBy)
        console.close()
        assertNull(lease.heldBy)
        assertEquals(listOf(true, false), link.dtr)
        assertFalse(console.isOpen)
        assertTrue(runCatching { console.send("x") }.exceptionOrNull() is IOException)
    }

    @Test
    fun aSecondOwnerIsRefusedWhileTheConsoleHoldsTheLease() = runTest {
        val lease = FlipperLease()
        val console = open(Link(), lease, mutableListOf())
        assertTrue(runCatching { lease.acquire("RPC session") }.exceptionOrNull() is FlipperLease.Busy)
        val second = runCatching { open(Link(), lease, mutableListOf()) }.exceptionOrNull()
        assertTrue(second is FlipperConsole.Companion.Refused)
        console.close()
        assertNotNull(lease.tryAcquire("RPC session"))
    }

    @Test
    fun anUnverifiedOrReplugedDeviceNeverGetsAConsole() = runTest {
        val link = Link()
        val lease = FlipperLease()
        device.current = false
        val refused = runCatching {
            FlipperConsole.open(device.attachment, device.identity, link, lease, this, {}, {})
        }.exceptionOrNull()
        assertTrue(refused is FlipperConsole.Companion.Refused)
        val other = runCatching {
            FlipperConsole.open(device.attachment, FlipperIdentity.Other, link, lease, this, {}, {})
        }.exceptionOrNull()
        assertTrue(other is FlipperConsole.Companion.Refused)
        assertTrue(link.writes.isEmpty())
        assertNull(lease.heldBy)
    }

    @Test
    fun aDetachedLinkEndsTheSessionAndReleasesTheLease() = runTest {
        val link = Link()
        val lease = FlipperLease()
        val ended = mutableListOf<String>()
        val console = open(link, lease, mutableListOf(), ended)
        link.failWith = IOException("USB connection closed")
        advanceTimeBy(400); runCurrent()
        assertEquals(1, ended.size)
        assertTrue(ended[0].contains("disconnected"))
        assertNull(lease.heldBy)
        assertFalse(console.isOpen)
    }

    @Test
    fun leaseHoldReleasesOnFailureAndStaleHandlesDoNotFreeIt() = runTest {
        val lease = FlipperLease()
        assertTrue(runCatching { lease.hold("rpc") { throw IOException("x") } }.exceptionOrNull() is IOException)
        assertNull(lease.heldBy)
        val first = lease.acquire("a")
        first.release()
        val second = lease.acquire("b")
        first.release()
        assertEquals("b", lease.heldBy)
        second.release()
    }
}
