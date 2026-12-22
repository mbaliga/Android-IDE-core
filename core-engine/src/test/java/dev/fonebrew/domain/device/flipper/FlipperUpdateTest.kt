package dev.fonebrew.domain.device.flipper

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperUpdateTest {
    private val fuf = "Filetype: Flipper firmware upgrade configuration\n".encodeToByteArray()
    private val radio = ByteArray(1500) { it.toByte() }

    private fun archive(vararg extra: TarEntry) = tgz(
        listOf(
            TarEntry("f7-update-1.5.1/", type = '5'),
            TarEntry("f7-update-1.5.1/update.fuf", fuf),
            TarEntry("f7-update-1.5.1/sub/", type = '5'),
            TarEntry("f7-update-1.5.1/sub/radio.bin", radio),
        ) + extra,
    )

    @Test
    fun parsesAStrictPackageIntoRelativeFiles() {
        val pkg = FlipperUpdatePackage.parse(archive())
        assertEquals("f7-update-1.5.1", pkg.directory)
        assertEquals("/ext/update/f7-update-1.5.1/update.fuf", pkg.manifestPath)
        assertEquals(listOf("update.fuf", "sub/radio.bin"), pkg.entries.map { it.path })
        assertArrayEquals(radio, pkg.entries[1].bytes)
    }

    @Test
    fun refusesWhatIsNotAPlainPackage() {
        val bad = listOf(
            archive(TarEntry("f7-update-1.5.1/link", type = '2')),
            archive(TarEntry("f7-update-1.5.1/../../etc/x", byteArrayOf(1))),
            archive(TarEntry("/abs/x", byteArrayOf(1))),
            archive(TarEntry("other-dir/x", byteArrayOf(1))),
            archive(TarEntry("f7-update-1.5.1/update.fuf", fuf)),
            archive(TarEntry("f7-update-1.5.1/pax", type = 'x')),
            tgz(listOf(TarEntry("f7-update-1.5.1/other.bin", radio))),
            tgz(emptyList()),
            "not gzip".encodeToByteArray(),
        )
        for (bytes in bad) assertTrue(runCatching { FlipperUpdatePackage.parse(bytes) }.exceptionOrNull() is IOException)
    }

    @Test
    fun aTruncatedOrCorruptedHeaderIsRefused() {
        val good = tgz(listOf(TarEntry("f7-update-1.5.1/update.fuf", fuf)))
        val tar = java.util.zip.GZIPInputStream(good.inputStream()).readBytes()
        tar[3] = (tar[3] + 1).toByte()
        val corrupted = java.io.ByteArrayOutputStream().also { java.util.zip.GZIPOutputStream(it).use { g -> g.write(tar) } }.toByteArray()
        assertTrue(runCatching { FlipperUpdatePackage.parse(corrupted) }.exceptionOrNull() is IOException)
    }

    @Test
    fun stagesEveryFileVerifiedThenAsksTheDeviceToApplyIt() = runTest {
        val device = FakeDevice()
        val rpc = FakeRpc()
        val pkg = FlipperUpdatePackage.parse(archive())
        val updater = FlipperUpdater(device.attachment, device.identity, rpc)
        updater.stage(pkg)
        assertArrayEquals(radio, rpc.files["/ext/update/f7-update-1.5.1/sub/radio.bin"])
        assertEquals(FlipperUpdateStart.Accepted, updater.start(pkg))
        assertEquals("update /ext/update/f7-update-1.5.1/update.fuf", rpc.calls.last())
    }

    @Test
    fun aStaleStagedFolderIsClearedFirstAndACorruptWriteRemovesTheStage() = runTest {
        val device = FakeDevice()
        val rpc = FakeRpc()
        rpc.dirs += "/ext/update/f7-update-1.5.1"
        rpc.files["/ext/update/f7-update-1.5.1/old.bin"] = byteArrayOf(1)
        val pkg = FlipperUpdatePackage.parse(archive())
        val updater = FlipperUpdater(device.attachment, device.identity, rpc)
        rpc.corruptWrites = true
        assertTrue(runCatching { updater.stage(pkg) }.exceptionOrNull() is FlipperDeployException)
        assertTrue(rpc.files.keys.none { it.startsWith("/ext/update/f7-update-1.5.1") })
        assertTrue(rpc.calls.none { it.startsWith("update ") })
    }

    @Test
    fun refusedCodesAreExplainedAndNeverReadAsAccepted() = runTest {
        val device = FakeDevice()
        val rpc = FakeRpc().apply { updateCode = 4u }
        val pkg = FlipperUpdatePackage.parse(archive())
        val start = FlipperUpdater(device.attachment, device.identity, rpc).start(pkg) as FlipperUpdateStart.Refused
        assertEquals(4u, start.code)
        assertTrue(start.reason.contains("missing"))
    }

    @Test
    fun updateNeedsAKnownFirmwareAndTheCurrentAttachment() = runTest {
        val odd = FakeDevice(firmware = "1.6.0")
        val rpc = FakeRpc()
        val pkg = FlipperUpdatePackage.parse(archive())
        assertTrue(runCatching { FlipperUpdater(odd.attachment, odd.identity, rpc).stage(pkg) }.exceptionOrNull() is FlipperDeployException)
        val device = FakeDevice().also { it.current = false }
        assertTrue(runCatching { FlipperUpdater(device.attachment, device.identity, rpc).start(pkg) }.exceptionOrNull() is FlipperDeployException)
        assertTrue(rpc.calls.isEmpty())
    }

    @Test
    fun rebootIsVerifiedOnlyByANewAttachmentReportingTheExpectedFirmware() = runTest {
        val before = FakeDevice()
        val sameOld = before.identity
        val after = FakeDevice(firmware = "1.5.2")
        var polls = 0
        val outcome = FlipperUpdater.verifyAfterReboot(
            before.attachment, "1.5.2",
            reidentify = { polls++; when (polls) { 1 -> null; 2 -> sameOld; else -> after.identity } },
            wait = {},
        )
        assertEquals(FlipperUpdateOutcome.Verified("1.5.2"), outcome)
        assertEquals(3, polls)
    }

    @Test
    fun aDeviceBackOnTheOldFirmwareIsNotApplied() = runTest {
        val before = FakeDevice()
        val back = FakeDevice()
        val outcome = FlipperUpdater.verifyAfterReboot(before.attachment, "1.5.2", { back.identity }, wait = {})
        assertEquals(FlipperUpdateOutcome.NotApplied("1.5.1"), outcome)
    }

    @Test
    fun nothingComingBackIsUnknownNotFailure() = runTest {
        val before = FakeDevice()
        assertEquals(FlipperUpdateOutcome.NotReturned, FlipperUpdater.verifyAfterReboot(before.attachment, "1.5.1", { null }, attempts = 3, wait = {}))
        assertEquals(FlipperUpdateOutcome.NotReturned, FlipperUpdater.verifyAfterReboot(before.attachment, "1.5.1", { before.identity }, attempts = 3, wait = {}))
    }
}
