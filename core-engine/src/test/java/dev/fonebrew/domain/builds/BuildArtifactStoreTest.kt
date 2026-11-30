package dev.fonebrew.domain.builds

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BuildArtifactStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun validTypedArtifactIsVerifiedStoredAndCanBeExportedAgain() {
        val root = folder.newFolder()
        val store = BuildArtifactStore(root)
        val bundle = archive()
        repeat(2) {
            val stored = store.receive(REQUEST, bundle.inputStream(), bundle.size.toLong(), digest(bundle))
            assertEquals(ArtifactPublisherVerification.NOT_VERIFIED, stored.publisherVerification)
            val artifact = stored.files.single()
            assertEquals(BuildArtifactType.FLIPPER_APP, artifact.entry.type)
            val output = ByteArrayOutputStream()
            artifact.copyVerifiedTo(output)
            assertArrayEquals(FAP, output.toByteArray())
        }
        assertEquals(1, root.listFiles()!!.size)
        val content = root.listFiles()!!.single().resolve("demo.fap")
        content.writeBytes(FAP.copyOf().apply { this[lastIndex] = 0 })
        val result = runCatching { store.receive(REQUEST, bundle.inputStream(), null, null) }
        assertTrue(result.exceptionOrNull() is ArtifactVerificationException)
    }

    @Test
    fun interruptionTruncationAndHashFailureNeverPublishAPartialArtifact() {
        val root = folder.newFolder()
        val store = BuildArtifactStore(root)
        val bundle = archive()
        val interrupted = object : InputStream() {
            override fun read(): Int = throw IOException("Transfer interrupted")
        }
        assertTrue(runCatching { store.receive(REQUEST, interrupted, bundle.size.toLong(), null) }.isFailure)
        assertTrue(runCatching { store.receive(REQUEST, bundle.copyOf(20).inputStream(), bundle.size.toLong(), null) }.isFailure)
        assertTrue(runCatching { store.receive(REQUEST, archive(fileDigest = "f".repeat(64)).inputStream(), null, null) }.isFailure)
        assertTrue(root.listFiles()!!.isEmpty())
        assertEquals(1, store.receive(REQUEST, bundle.inputStream(), null, null).files.size)
    }

    @Test
    fun pathsDuplicatesSizeAndStaleSdkAreRejected() {
        val root = folder.newFolder()
        val store = BuildArtifactStore(root)
        val fixtures = listOf(
            archive(extra = "../outside.fap" to FAP),
            archive(extra = "DEMO.FAP" to FAP, duplicate = true),
            archive(sdkApi = "87.0"),
            archive(fileSize = FAP.size + 1),
            archive(source = "f".repeat(40)),
            archive(file = "Not an ELF".encodeToByteArray()),
        )
        for (zip in fixtures) {
            val outcome = runCatching { store.receive(REQUEST, zip.inputStream(), null, null) }
            assertTrue(outcome.exceptionOrNull() is ArtifactVerificationException)
        }
        assertTrue(root.listFiles()!!.isEmpty())
        assertFalse(File(root.parentFile, "outside.fap").exists())
    }

    companion object {
        val FAP = byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 0x33)
        val REQUEST = BuildArtifactRequest(
            repository = "owner/repo", workflow = "flipper-build.yml", workflowId = 91, runId = 42, artifactId = 7,
            actorId = 12, ref = "main", dispatchHeadSha = "b".repeat(40), sourceSha = "c".repeat(40),
            nonce = "d".repeat(32), target = "f7", recipe = "fap", toolchain = "ufbt-0.2.6+flipper-39",
            sdkApi = "88.2", sdkSha256 = "e".repeat(64), firmwareVersion = "1.5.1", firmwareSha = "f".repeat(40),
        )

        fun digest(data: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

        fun archive(
            file: ByteArray = FAP,
            fileDigest: String = digest(file),
            fileSize: Int = file.size,
            sdkApi: String? = REQUEST.sdkApi,
            source: String = REQUEST.sourceSha,
            extra: Pair<String, ByteArray>? = null,
            duplicate: Boolean = false,
        ): ByteArray {
            fun entry(name: String) = JSONObject().put("name", name).put("type", "fap")
                .put("size", fileSize).put("sha256", fileDigest)
            val files = JSONArray().put(entry("demo.fap"))
            if (duplicate) files.put(entry("DEMO.FAP"))
            val manifest = JSONObject()
                .put("schema_version", 1).put("repository", REQUEST.repository).put("workflow", REQUEST.workflow)
                .put("run_id", REQUEST.runId).put("run_attempt", 1).put("request_nonce", REQUEST.nonce)
                .put("source_sha", source).put("target", REQUEST.target).put("recipe", REQUEST.recipe)
                .put("toolchain", REQUEST.toolchain).put("sdk_api", sdkApi).put("sdk_sha256", REQUEST.sdkSha256)
                .put("firmware_version", REQUEST.firmwareVersion).put("firmware_sha", REQUEST.firmwareSha)
                .put("artifacts", files)
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                fun add(name: String, bytes: ByteArray) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                add("manifest.json", manifest.toString().encodeToByteArray())
                add("demo.fap", file)
                extra?.let { add(it.first, it.second) }
            }
            return out.toByteArray()
        }
    }
}
