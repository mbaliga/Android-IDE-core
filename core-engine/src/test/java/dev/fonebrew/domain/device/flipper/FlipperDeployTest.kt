package dev.fonebrew.domain.device.flipper

import dev.fonebrew.domain.builds.BuildArtifactEntry
import dev.fonebrew.domain.builds.BuildArtifactRequest
import dev.fonebrew.domain.builds.BuildArtifactType
import dev.fonebrew.domain.device.flipper.rpc.FlipperAppError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FlipperDeployTest {
    private val device = FakeDevice()
    private val rpc = FakeRpc()
    private val deployer = FlipperDeployer(device.attachment, device.identity, rpc) {}
    private val app = fapPackage()

    @Test
    fun matchingFirmwareAndSdkIsCompatible() {
        assertEquals(FlipperCompatibility.Compatible, deployer.compatibility(app))
        assertEquals(FlipperCompatibility.Compatible, deployer.compatibility(fapPackage(sdk = FlipperVersion(88, 1))))
    }

    @Test
    fun everyMismatchIsNamedAndNothingIsWritten() = runTest {
        for (bad in listOf(fapPackage(firmware = "1.4.3"), fapPackage(sdk = FlipperVersion(88, 3)), fapPackage(sdk = FlipperVersion(87, 0)))) {
            val verdict = deployer.compatibility(bad)
            assertTrue(verdict is FlipperCompatibility.Incompatible)
            assertTrue((verdict as FlipperCompatibility.Incompatible).reasons.isNotEmpty())
            assertTrue(runCatching { deployer.stage(bad) }.exceptionOrNull() is FlipperDeployException)
        }
        assertTrue(rpc.calls.isEmpty())
    }

    @Test
    fun unknownFirmwareOnTheDeviceIsIncompatibleEvenWhenVersionsAgree() {
        val odd = FakeDevice(firmware = "1.6.0")
        val verdict = FlipperDeployer(odd.attachment, odd.identity, rpc).compatibility(fapPackage(firmware = "1.6.0"))
        assertTrue(verdict is FlipperCompatibility.Incompatible)
    }

    @Test
    fun uncertainIdentityIsIncompatible() {
        val verdict = FlipperDeployer(device.attachment, FlipperIdentity.Uncertain("x"), rpc).compatibility(app)
        assertTrue(verdict is FlipperCompatibility.Incompatible)
    }

    @Test
    fun stageWritesTempVerifiesThenReplacesAnExistingApp() = runTest {
        rpc.files[app.path] = fapBytes(10, seed = 9)
        val path = deployer.stage(app)
        assertEquals("/ext/apps/Tools/fonebrew_reference.fap", path)
        assertArrayEquals(app.bytes, rpc.files[path])
        assertNull(rpc.files["$path.fbstage"])
        val writeAt = rpc.calls.indexOf("write $path.fbstage")
        assertTrue(writeAt >= 0 && writeAt < rpc.calls.indexOf("delete $path") && rpc.calls.indexOf("delete $path") < rpc.calls.indexOf("rename $path.fbstage $path"))
    }

    @Test
    fun aCorruptedTransferIsDiscardedAndTheInstalledAppSurvives() = runTest {
        val old = fapBytes(10, seed = 9)
        rpc.files[app.path] = old
        rpc.corruptWrites = true
        val error = runCatching { deployer.stage(app) }.exceptionOrNull()
        assertTrue(error is FlipperDeployException)
        assertArrayEquals(old, rpc.files[app.path])
        assertNull(rpc.files["${app.path}.fbstage"])
    }

    @Test
    fun aFailedMoveReportsWhereTheVerifiedCopyIs() = runTest {
        rpc.renameFails = true
        val error = runCatching { deployer.stage(app) }.exceptionOrNull() as FlipperDeployException
        assertTrue(error.message!!.contains(".fbstage"))
    }

    @Test
    fun reconnectedDeviceCannotBeUsedWithTheOldIdentity() = runTest {
        device.current = false
        assertTrue(runCatching { deployer.stage(app) }.exceptionOrNull() is FlipperDeployException)
        assertTrue(runCatching { deployer.stop() }.exceptionOrNull() is FlipperDeployException)
        assertTrue(rpc.calls.isEmpty())
    }

    @Test
    fun launchIsReportedRunningOnlyWhenTheLockIsObserved() = runTest {
        assertEquals(FlipperLaunch.Running, deployer.launch(app))
        assertTrue(rpc.calls.contains("start ${app.path}"))
    }

    @Test
    fun anAppThatStartsAndVanishesIsNotReportedAsRunning() = runTest {
        rpc.lockedAfterStart = false
        val launch = deployer.launch(app) as FlipperLaunch.ExitedImmediately
        assertEquals(FlipperAppError(7u, "boom"), launch.error)
        rpc.errorFailure = 21u
        assertNull((deployer.launch(app) as FlipperLaunch.ExitedImmediately).error)
    }

    @Test
    fun launchRefusesWhileAnotherAppHoldsTheDevice() = runTest {
        rpc.locked = true
        assertTrue(runCatching { deployer.launch(app) }.exceptionOrNull() is FlipperDeployException)
        assertFalse(rpc.calls.any { it.startsWith("start") })
        rpc.locked = false
        rpc.startFailure = 17u
        val error = runCatching { deployer.launch(app) }.exceptionOrNull() as FlipperDeployException
        assertTrue(error.message!!.contains("Another app"))
    }

    @Test
    fun stopIsReportedOnlyAfterTheLockClears() = runTest {
        assertEquals(FlipperStop.NotRunning, deployer.stop())
        rpc.locked = true
        assertEquals(FlipperStop.Stopped, deployer.stop())
        rpc.locked = true
        rpc.exitReleases = false
        assertEquals(FlipperStop.StillRunning, deployer.stop())
    }

    @Test
    fun anAppThatIgnoresRemoteExitIsNotClaimedStopped() = runTest {
        rpc.locked = true
        rpc.exitFailure = 21u
        assertEquals(FlipperStop.AppIgnoresRemoteExit, deployer.stop())
        assertTrue(rpc.locked)
    }

    @Test
    fun readErrorsSurfacesCodeAndTextOrNull() = runTest {
        assertEquals(FlipperAppError(7u, "boom"), deployer.readErrors())
        rpc.errorFailure = 22u
        assertNull(deployer.readErrors())
        rpc.errorFailure = 4u
        try { deployer.readErrors(); fail() } catch (_: Exception) {}
    }

    @Test
    fun aPackageMustAgreeWithItsDigestAndName() {
        val bytes = fapBytes()
        for (build in listOf<() -> Any>(
            { FlipperAppPackage("fonebrew_reference.fap", bytes, "0".repeat(64), FlipperVersion(88, 2), "1.5.1") },
            { FlipperAppPackage("../evil.fap", bytes, sha256Hex(bytes), FlipperVersion(88, 2), "1.5.1") },
            { FlipperAppPackage("a.fap", ByteArray(100), sha256Hex(ByteArray(100)), FlipperVersion(88, 2), "1.5.1") },
            { FlipperAppPackage("a.fap", bytes, sha256Hex(bytes), FlipperVersion(88, 2), "1.5.1", category = "../x") },
        )) {
            assertTrue(runCatching { build() }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun aVerifiedBuildArtifactBecomesAPackageWithItsPins() {
        val bytes = fapBytes()
        val request = BuildArtifactRequest(
            repository = "o/r", workflow = "flipper-build.yml", workflowId = 1, runId = 2, artifactId = 3, actorId = 4,
            ref = "refs/heads/x", dispatchHeadSha = "a".repeat(40), sourceSha = "b".repeat(40), nonce = "c".repeat(32),
            target = "f7", recipe = "fap", toolchain = "ufbt", sdkApi = "88.2", sdkSha256 = "d".repeat(64),
            firmwareVersion = "1.5.1", firmwareSha = "e".repeat(40),
        )
        val entry = BuildArtifactEntry("fonebrew_reference.fap", BuildArtifactType.FLIPPER_APP, bytes.size.toLong(), sha256Hex(bytes))
        val pkg = FlipperAppPackage.fromVerified(entry, bytes, request)
        assertEquals(FlipperVersion(88, 2), pkg.sdkApi)
        assertEquals("1.5.1", pkg.firmware)
        assertEquals(FlipperCompatibility.Compatible, deployer.compatibility(pkg))
        val swapped = fapBytes(seed = 5)
        assertTrue(runCatching { FlipperAppPackage.fromVerified(entry, swapped, request) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { FlipperAppPackage.fromVerified(entry.copy(type = BuildArtifactType.LOG), bytes, request) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { FlipperAppPackage.fromVerified(entry, bytes, request.copy(recipe = "firmware")) }.exceptionOrNull() is IllegalArgumentException)
    }
}
