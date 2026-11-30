package dev.fonebrew.domain.device.flipper

import dev.fonebrew.domain.device.usb.SerialLink
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperIdentityTest {
    private val officialCdc = FlipperUsbDescriptor(0x0483, 0x5740, "Flipper Devices Inc.", true, false)
    private val transcript = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "fixtures/devices/flipper/device-info-f7.txt") }
        .first { it.isFile }
        .readText()

    @Test
    fun freshReplyConfirmsNormalModeAndChecksEachOperation() = runTest {
        val device = FlipperAttachment(officialCdc) { true }
        val link = TranscriptLink(transcript)
        val identity = device.identify(link) as FlipperIdentity.Normal
        assertEquals(listOf("device_info\r"), link.commands)
        assertEquals("1.5.1", identity.info.firmware)
        assertEquals(FlipperVersion(0, 25), identity.info.rpc)
        assertEquals(FlipperVersion(88, 2), identity.info.appApi)
        assertFalse(identity.toString().contains("TEST_SERIAL_NOT_REAL"))
        assertTrue(device.allows(identity, FlipperOperation.SERIAL_CONSOLE))
        assertTrue(device.allows(identity, FlipperOperation.RPC_INSPECTION))
        assertTrue(device.allows(identity, FlipperOperation.APP_DEPLOYMENT, FlipperVersion(88, 1)))
        assertFalse(device.allows(identity, FlipperOperation.APP_DEPLOYMENT, FlipperVersion(88, 3)))
        assertFalse(device.allows(identity, FlipperOperation.DFU_RECOVERY))
    }

    @Test
    fun sharedDfuAndWrongDescriptorsNeverSendAProbe() = runTest {
        val links = TranscriptLink(transcript)
        val dfu = FlipperUsbDescriptor(0x0483, 0xdf11, "STMicroelectronics", false, true)
        for (descriptor in listOf(dfu, dfu.copy(manufacturer = "Flipper Devices Inc."))) {
            val device = FlipperAttachment(descriptor) { true }
            assertEquals(FlipperUsbDescriptor.Mode.SHARED_DFU, descriptor.mode)
            val identity = device.identify(links)
            assertTrue(identity is FlipperIdentity.Uncertain)
            assertFalse(device.allows(identity, FlipperOperation.DFU_RECOVERY))
        }
        for (descriptor in listOf(
            officialCdc.copy(manufacturer = "Generic"),
            officialCdc.copy(hasCdcAcm = false),
            officialCdc.copy(productId = 0xdf11),
        )) {
            assertEquals(FlipperIdentity.Other, FlipperAttachment(descriptor) { true }.identify(links))
        }
        assertTrue(links.commands.isEmpty())
    }

    @Test
    fun incompleteWrongTargetOrConflictingReplyCannotConfirmIdentity() = runTest {
        val device = FlipperAttachment(officialCdc) { true }
        val replies = listOf(
            transcript.substringBefore("protobuf_version_minor"),
            transcript.replace("hardware_target               : 7", "hardware_target               : 1"),
            "firmware_target: 7\n$transcript",
        )
        for (reply in replies) assertTrue(device.identify(TranscriptLink(reply)) is FlipperIdentity.Uncertain)
        assertTrue(device.identify(null) is FlipperIdentity.Uncertain)
    }

    @Test
    fun unknownFirmwareKeepsIdentityButDoesNotEnableVersionedOperations() = runTest {
        val device = FlipperAttachment(officialCdc) { true }
        val identity = device.identify(TranscriptLink(transcript.replace("1.5.1", "9.0.0")))
        assertTrue(identity is FlipperIdentity.Normal)
        assertTrue(device.allows(identity, FlipperOperation.SERIAL_CONSOLE))
        assertFalse(device.allows(identity, FlipperOperation.RPC_INSPECTION))
        assertFalse(device.allows(identity, FlipperOperation.APP_DEPLOYMENT, FlipperVersion(88, 2)))
    }

    @Test
    fun aReplacementWithIdenticalUsbDescriptorsCannotReuseAProbeResult() = runTest {
        var current = true
        val old = FlipperAttachment(officialCdc) { current }
        val identity = old.identify(TranscriptLink(transcript))
        val replacement = FlipperAttachment(officialCdc) { true }
        assertFalse(replacement.allows(identity, FlipperOperation.SERIAL_CONSOLE))
        current = false
        assertFalse(old.allows(identity, FlipperOperation.SERIAL_CONSOLE))
        val link = TranscriptLink(transcript)
        assertTrue(old.identify(link) is FlipperIdentity.Uncertain)
        assertTrue(link.commands.isEmpty())
    }

    private class TranscriptLink(text: String) : SerialLink {
        private val pending = ArrayDeque(text.replace("\n", "\r\n").encodeToByteArray().toList())
        val commands = mutableListOf<String>()
        override suspend fun write(bytes: ByteArray) {
            commands.add(bytes.decodeToString())
        }

        override suspend fun read(n: Int): ByteArray = ByteArray(n) {
            pending.removeFirstOrNull() ?: throw IOException("Dropped reply")
        }

        override suspend fun setDtr(asserted: Boolean) = Unit
    }
}
