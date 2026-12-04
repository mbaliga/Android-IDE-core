package dev.fonebrew.data.builds

import dev.fonebrew.domain.builds.AppRole
import dev.fonebrew.domain.builds.ArtifactVerificationException
import dev.fonebrew.domain.builds.BuildArtifactRequest
import dev.fonebrew.domain.builds.BuildArtifactStore
import dev.fonebrew.domain.builds.BuildArtifactType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** I09: a self-build manifest's per-APK identity claims are parsed strictly (all five fields or none). */
class ApkClaimManifestTest {
    @get:Rule val folder = TemporaryFolder()

    private val key = "a".repeat(64)
    private val apk = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 1, 2, 3)
    private val request = BuildArtifactRequest(
        repository = "owner/repo", workflow = "self-build.yml", workflowId = 5, runId = 42, artifactId = 7,
        actorId = 12, ref = "main", dispatchHeadSha = "b".repeat(40), sourceSha = "c".repeat(40),
        nonce = "d".repeat(32), target = "android", recipe = "self-build", toolchain = "jdk17-sdk36-ndk28.2.13676358-cmake3.31.6",
    )

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun bundle(mutate: JSONObject.() -> Unit = {}): ByteArray {
        val entry = JSONObject().put("name", "fonebrew-full-debug.apk").put("type", "apk")
            .put("size", apk.size).put("sha256", sha(apk))
            .put("application_id", "dev.fonebrew.full").put("version_code", 33).put("signer_sha256", key)
            .put("flavor", "full").put("role", "phone")
        entry.mutate()
        val manifest = JSONObject()
            .put("schema_version", 1).put("repository", request.repository).put("workflow", request.workflow)
            .put("run_id", request.runId).put("run_attempt", 1).put("request_nonce", request.nonce)
            .put("source_sha", request.sourceSha).put("target", "android").put("recipe", "self-build")
            .put("toolchain", request.toolchain).put("artifacts", JSONArray().put(entry))
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifest.toString().encodeToByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("fonebrew-full-debug.apk")); zip.write(apk); zip.closeEntry()
        }
        return out.toByteArray()
    }

    private fun receive(bytes: ByteArray) =
        BuildArtifactStore(folder.newFolder()).receive(request, bytes.inputStream(), null, null)

    @Test fun `a complete identity claim is carried on the stored entry`() {
        val entry = receive(bundle()).files.single().entry
        assertEquals(BuildArtifactType.APK, entry.type)
        val claim = entry.apk!!
        assertEquals("dev.fonebrew.full", claim.applicationId)
        assertEquals(33L, claim.versionCode)
        assertEquals(key, claim.signerSha256)
        assertEquals("full", claim.flavor)
        assertEquals(AppRole.PHONE, claim.role)
    }

    @Test fun `an apk entry with no identity fields is accepted with no claim, never an invented one`() {
        val plain = bundle { remove("application_id"); remove("version_code"); remove("signer_sha256"); remove("flavor"); remove("role") }
        assertNull(receive(plain).files.single().entry.apk)
    }

    @Test fun `a half-described apk is a malformed manifest`() {
        val outcome = runCatching { receive(bundle { remove("signer_sha256") }) }
        assertTrue(outcome.exceptionOrNull() is ArtifactVerificationException)
    }

    @Test fun `bad role, bad digest and bad version are refused`() {
        for (mutation in listOf<JSONObject.() -> Unit>(
            { put("role", "tablet") }, { put("signer_sha256", "XYZ") }, { put("version_code", 0) }, { put("flavor", "") },
        )) {
            val outcome = runCatching { receive(bundle(mutation)) }
            assertTrue(outcome.exceptionOrNull() is ArtifactVerificationException)
        }
    }
}
