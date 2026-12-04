package dev.fonebrew.data.builds

import dev.fonebrew.domain.builds.SelfBuild
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source-scan pins for I09. These read the repo's own build files and sources, so a change to a
 * flavor suffix, the workflow's correlation contract, or the installer's single launch point fails
 * here instead of silently producing an un-upgradable or unverified build.
 */
class SelfBuildPinsTest {
    private val root: File = run {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) { if (dir != null && File(dir, "app/build.gradle.kts").isFile) return@run dir!!; dir = dir?.parentFile }
        error("repo root not found")
    }
    private fun text(path: String) = File(root, path).readText()

    @Test fun `application ids match the gradle flavors for phone and watch`() {
        val app = text("app/build.gradle.kts")
        val watch = text("watchbrew/build.gradle.kts")
        for (build in listOf(app, watch)) {
            assertTrue(build.contains("applicationId = \"dev.fonebrew\""))
            assertTrue(build.contains("applicationIdSuffix = \".full\""))
        }
        assertEquals("dev.fonebrew.full", SelfBuild.applicationId("full"))
        assertEquals("dev.fonebrew", SelfBuild.applicationId("play"))
    }

    @Test fun `stable signing is opt-in and fails loudly rather than falling back to a debug key`() {
        for (module in listOf("app", "watchbrew")) {
            val build = text("$module/build.gradle.kts")
            assertTrue(module, build.contains("fonebrew.stableSigning"))
            assertTrue(module, build.contains("require(!stableSigning || uploadKeystore != null)"))
            assertTrue(module, build.contains("debug { signingConfig = signingConfigs.getByName(\"release\") }"))
        }
    }

    @Test fun `the self-build workflow carries the correlation contract and refuses an unsigned run`() {
        val wf = text(".github/workflows/${SelfBuild.WORKFLOW}")
        assertTrue(wf.contains("run-name: \${{ format('Fonebrew {0} {1}', inputs.fonebrew_nonce, inputs.source_sha) }}"))
        assertTrue(wf.contains("ref: \${{ inputs.source_sha }}"))
        assertTrue(wf.contains("fonebrew_nonce:") && wf.contains("source_sha:"))
        for (secret in listOf("FONEBREW_KEYSTORE_BASE64", "FONEBREW_KEYSTORE_PASSWORD", "FONEBREW_KEYSTORE_ALIAS", "FONEBREW_KEY_PASSWORD")) {
            assertTrue(secret, wf.contains(secret))
        }
        assertTrue(wf.contains("Refusing to build with a debug key"))
        assertTrue(wf.contains("-Pfonebrew.stableSigning=true"))
        // It must test before it assembles, and it must never publish.
        assertTrue(wf.indexOf(":core-engine:testFullDebugUnitTest") < wf.indexOf("assembleFullDebug"))
        assertFalse(wf.contains("gh release"))
        assertFalse(wf.contains("upload-google-play"))
        assertFalse(wf.contains("continue-on-error"))
    }

    @Test fun `the system installer is launched from exactly one place and only through the gate`() {
        val offenders = File(root, "core-engine/src").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && !it.path.contains("/src/test/") && "ACTION_INSTALL_PACKAGE" in it.readText() }
            .map { it.path.substringAfter("core-engine/src/") }.toList()
        assertEquals(listOf("full/java/dev/fonebrew/data/ApkInstaller.kt"), offenders)
        val installer = text("core-engine/src/full/java/dev/fonebrew/data/ApkInstaller.kt")
        assertTrue(installer.contains("private fun startSystemInstaller"))
        assertTrue(installer.contains("InstallGate.decide"))
        // startSystemInstaller has exactly one caller, guarded by the verdict.
        assertEquals(1, Regex("""\bstartSystemInstaller\(apkFile\)""").findAll(installer).count())
        assertTrue(installer.contains("if (decision.mayLaunch) startSystemInstaller(apkFile)"))
    }
}
