package dev.fonebrew.domain.device.flipper

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperLoopRecipeTest {
    private val device = FakeDevice()
    private val rpc = FakeRpc()
    private val deployer = FlipperDeployer(device.attachment, device.identity, rpc) {}
    private val order = mutableListOf<String>()

    private fun recipe(
        app: FlipperAppPackage = fapPackage(),
        build: suspend () -> String = { order += "build"; "run 42 finished" },
        fetch: suspend () -> FlipperAppPackage = { order += "fetch"; app },
        withDevice: suspend (suspend (FlipperDeployer) -> Unit) -> Unit = { order += "device"; it(deployer) },
    ) = FlipperLoopRecipe(build, fetch, deployer::compatibility, withDevice)

    private fun FlipperLoopReport.statuses() = steps.map { it.step to it.status }

    @Test
    fun runsEveryStepInOrderAndReportsRunning() = runTest {
        val report = recipe().run()
        assertTrue(report.succeeded)
        assertEquals(FlipperLoopStep.entries, report.steps.map { it.step })
        assertEquals(listOf("build", "fetch", "device"), order)
        assertTrue(rpc.calls.contains("start /ext/apps/Tools/fonebrew_reference.fap"))
    }

    @Test
    fun aFailedBuildSkipsEverythingAfterIt() = runTest {
        val report = recipe(build = { throw java.io.IOException("CI run failed") }).run()
        assertFalse(report.succeeded)
        assertEquals(FlipperLoopStep.BUILD, report.failedStep)
        assertEquals(FlipperLoopStatus.SKIPPED, report.steps.last().status)
        assertTrue(rpc.calls.isEmpty())
    }

    @Test
    fun validationFailsBeforeAnythingTouchesTheDevice() = runTest {
        val report = recipe(app = fapPackage(firmware = "1.4.3")).run()
        assertEquals(FlipperLoopStep.VALIDATE, report.failedStep)
        assertEquals(listOf("build", "fetch"), order)
        assertTrue(rpc.calls.isEmpty())
        assertEquals(listOf(FlipperLoopStatus.SKIPPED, FlipperLoopStatus.SKIPPED), report.steps.takeLast(2).map { it.status })
    }

    @Test
    fun aCorruptTransferFailsDeployAndSkipsLaunch() = runTest {
        rpc.corruptWrites = true
        val report = recipe().run()
        assertEquals(FlipperLoopStep.DEPLOY, report.failedStep)
        assertEquals(FlipperLoopStatus.SKIPPED, report.steps.last().status)
        assertFalse(rpc.calls.any { it.startsWith("start") })
    }

    @Test
    fun anAppThatDoesNotStayUpIsAFailedLaunchNotASuccess() = runTest {
        rpc.lockedAfterStart = false
        val report = recipe().run()
        assertFalse(report.succeeded)
        assertEquals(FlipperLoopStep.LAUNCH, report.failedStep)
        assertTrue(report.steps.last().detail.contains("boom"))
        assertEquals(FlipperLoopStatus.DONE, report.steps.first { it.step == FlipperLoopStep.DEPLOY }.status)
    }

    @Test
    fun aBusyDeviceFailsTheLaunchAfterAVerifiedDeploy() = runTest {
        rpc.locked = true
        val report = recipe().run()
        assertEquals(FlipperLoopStep.LAUNCH, report.failedStep)
        assertTrue(report.steps.last().detail.contains("Another app"))
    }

    @Test
    fun aLeaseRefusalIsReportedAtDeploy() = runTest {
        val report = recipe(withDevice = { throw FlipperLease.Busy("serial console") }).run()
        assertEquals(FlipperLoopStep.DEPLOY, report.failedStep)
        assertTrue(report.steps.first { it.status == FlipperLoopStatus.FAILED }.detail.contains("serial console"))
    }
}
