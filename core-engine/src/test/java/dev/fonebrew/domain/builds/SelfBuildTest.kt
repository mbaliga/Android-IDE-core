package dev.fonebrew.domain.builds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SelfBuildTest {
    private val keyA = "a".repeat(64)
    private val keyB = "b".repeat(64)
    private val pkg = "dev.fonebrew.full"

    private fun id(version: Long, vararg keys: String, name: String = pkg, lineage: Boolean = false) =
        ApkIdentity(name, version, keys.toSet(), lineage)

    private fun claim(version: Long = 33, key: String = keyA, appId: String = pkg, role: AppRole = AppRole.PHONE, flavor: String = "full") =
        ApkClaim(appId, version, key, flavor, role)

    private fun blocked(v: InstallVerdict) = (v as InstallVerdict.Blocked).reasons.toSet()

    @Test fun `same package same key newer version is an in-place upgrade`() {
        val v = SelfBuild.evaluate(id(32, keyA), id(33, keyA), pkg, claim())
        assertEquals(InstallVerdict.Upgrade(32, 33), v)
        assertTrue(v.installable)
        assertTrue(v.label.startsWith("Upgrade in place"))
    }

    @Test fun `nothing installed is a fresh install and is never called an upgrade`() {
        val v = SelfBuild.evaluate(null, id(33, keyA), pkg)
        assertEquals(InstallVerdict.FreshInstall(33), v)
        assertFalse(v.label.contains("Upgrade"))
        assertTrue(v.label.startsWith("Fresh install"))
    }

    @Test fun `a different signing key is blocked and the guidance never says to uninstall as the fix`() {
        val v = SelfBuild.evaluate(id(32, keyA), id(40, keyB), pkg, claim(40, keyB))
        assertEquals(setOf(InstallBlock.SIGNER_MISMATCH), blocked(v))
        val guidance = (v as InstallVerdict.Blocked).guidance
        assertTrue(guidance, guidance.contains("Do not uninstall"))
        assertTrue(guidance.contains("data"))
    }

    @Test fun `a key set that merely overlaps is not the same key`() {
        assertEquals(setOf(InstallBlock.SIGNER_MISMATCH), blocked(SelfBuild.evaluate(id(32, keyA), id(33, keyA, keyB), pkg)))
        assertEquals(setOf(InstallBlock.SIGNER_MISMATCH), blocked(SelfBuild.evaluate(id(32, keyA, keyB), id(33, keyA), pkg)))
    }

    @Test fun `downgrade and same version are blocked with rollback guidance`() {
        assertEquals(setOf(InstallBlock.DOWNGRADE), blocked(SelfBuild.evaluate(id(32, keyA), id(31, keyA), pkg)))
        val same = SelfBuild.evaluate(id(32, keyA), id(32, keyA), pkg)
        assertEquals(setOf(InstallBlock.SAME_VERSION), blocked(same))
        assertTrue((same as InstallVerdict.Blocked).guidance.contains("Rolling back"))
    }

    @Test fun `another application id is blocked even when the key matches`() {
        val v = SelfBuild.evaluate(null, id(33, keyA, name = "dev.fonebrew"), pkg)
        assertEquals(setOf(InstallBlock.PACKAGE_MISMATCH), blocked(v))
    }

    @Test fun `an unsigned apk is blocked`() {
        assertTrue(InstallBlock.NOT_SIGNED in blocked(SelfBuild.evaluate(null, id(33), pkg)))
    }

    @Test fun `a manifest that disagrees with the file is blocked on every field it carries`() {
        val file = id(33, keyA)
        assertEquals(setOf(InstallBlock.CLAIM_MISMATCH), blocked(SelfBuild.evaluate(null, file, pkg, claim(version = 34))))
        assertEquals(setOf(InstallBlock.CLAIM_MISMATCH), blocked(SelfBuild.evaluate(null, file, pkg, claim(key = keyB))))
        assertEquals(setOf(InstallBlock.CLAIM_MISMATCH), blocked(SelfBuild.evaluate(null, file, pkg, claim(appId = "dev.fonebrew"))))
        assertTrue(SelfBuild.evaluate(null, file, pkg, claim()).installable)
    }

    @Test fun `key rotation lineage is not interpreted so it is refused rather than guessed`() {
        assertTrue(InstallBlock.KEY_LINEAGE_UNSUPPORTED in blocked(SelfBuild.evaluate(id(32, keyA), id(33, keyA, lineage = true), pkg)))
        assertTrue(InstallBlock.KEY_LINEAGE_UNSUPPORTED in blocked(SelfBuild.evaluate(id(32, keyA, lineage = true), id(33, keyA), pkg)))
    }

    @Test fun `multiple reasons are all reported`() {
        val v = SelfBuild.evaluate(id(32, keyA), id(30, keyB), pkg)
        assertEquals(setOf(InstallBlock.SIGNER_MISMATCH, InstallBlock.DOWNGRADE), blocked(v))
    }

    @Test fun `a watch pair must share application id and key`() {
        val phone = id(33, keyA, name = "dev.fonebrew.full")
        assertEquals(PairVerdict.Matched, SelfBuild.checkPair(phone, id(2, keyA, name = "dev.fonebrew.full"),
            claim(), claim(2, role = AppRole.WATCH)))
        val wrongKey = SelfBuild.checkPair(phone, id(2, keyB, name = "dev.fonebrew.full")) as PairVerdict.Mismatched
        assertTrue(wrongKey.problems.single().contains("never hear the phone"))
        val wrongId = SelfBuild.checkPair(phone, id(2, keyA, name = "dev.fonebrew")) as PairVerdict.Mismatched
        assertTrue(wrongId.problems.single().contains("application IDs differ"))
        val unsigned = SelfBuild.checkPair(phone, id(2)) as PairVerdict.Mismatched
        assertTrue(unsigned.problems.single().contains("no signing certificate"))
        val roles = SelfBuild.checkPair(phone, id(2, keyA, name = "dev.fonebrew.full"),
            claim(role = AppRole.WATCH), claim(2, role = AppRole.PHONE)) as PairVerdict.Mismatched
        assertEquals(2, roles.problems.size)
        val flavors = SelfBuild.checkPair(phone, id(2, keyA, name = "dev.fonebrew.full"),
            claim(), claim(2, role = AppRole.WATCH, flavor = "play")) as PairVerdict.Mismatched
        assertTrue(flavors.problems.single().contains("flavors differ"))
    }

    // ---- the gate in front of the system installer ----

    private class FakeInspector(val file: ApkIdentity?, val installed: Map<String, ApkIdentity> = emptyMap()) : ApkInspector {
        override fun inspect(file: File) = this.file
        override fun installed(packageName: String) = installed[packageName]
    }

    private fun decide(file: ApkIdentity?, installed: Map<String, ApkIdentity> = emptyMap()) =
        InstallGate.decide(FakeInspector(file, installed), File("x.apk"), runningPackage = pkg)

    @Test fun `the gate lets an own-package upgrade through and refuses a wrong-key one`() {
        val running = mapOf(pkg to id(32, keyA))
        assertTrue(decide(id(33, keyA), running).mayLaunch)
        val bad = decide(id(33, keyB), running)
        assertFalse(bad.mayLaunch)
        assertTrue(bad.message.contains("different key"))
    }

    @Test fun `the gate refuses the other fonebrew flavor because it would install beside this app`() {
        val d = decide(id(33, keyA, name = "dev.fonebrew"), mapOf(pkg to id(32, keyA)))
        assertFalse(d.mayLaunch)
        assertEquals(setOf(InstallBlock.PACKAGE_MISMATCH), blocked(d.verdict!!))
    }

    @Test fun `an unreadable file never launches the installer`() {
        val d = decide(null)
        assertFalse(d.mayLaunch)
        assertTrue(d.message.contains("Nothing was installed"))
    }

    @Test fun `a third-party app is passed through but labelled as not verified by fonebrew`() {
        val d = decide(id(1, keyB, name = "com.example.other"))
        assertTrue(d.mayLaunch)
        assertTrue(d.message.contains("did not verify"))
    }

    @Test fun `flavor application ids are fixed`() {
        assertEquals("dev.fonebrew.full", SelfBuild.applicationId("full"))
        assertEquals("dev.fonebrew", SelfBuild.applicationId("play"))
        assertTrue(SelfBuild.isFonebrewApplicationId("dev.fonebrew"))
        assertFalse(SelfBuild.isFonebrewApplicationId("dev.fonebrew.studio"))
        assertEquals(listOf(SelfBuildOperation.BUILD_AND_TEST, SelfBuildOperation.INSTALL_ON_PHONE, SelfBuildOperation.PUBLISH_TO_STORE),
            SelfBuildOperation.entries)
    }
}
