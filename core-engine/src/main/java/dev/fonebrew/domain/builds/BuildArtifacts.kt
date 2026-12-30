package dev.fonebrew.domain.builds

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.zip.ZipFile

enum class BuildArtifactType(val manifestName: String, val mimeType: String, val extensions: Set<String>) {
    APK("apk", "application/vnd.android.package-archive", setOf(".apk")),
    FLIPPER_APP("fap", "application/octet-stream", setOf(".fap")),
    FIRMWARE_UPDATE("firmware_update", "application/gzip", setOf(".tgz", ".tar.gz")),
    SYMBOLS("symbols", "application/octet-stream", setOf(".elf", ".sym")),
    LOG("log", "text/plain", setOf(".log", ".txt")),
}

/** Values come from the correlated CI request and the caller's selected build recipe. */
data class BuildArtifactRequest(
    val repository: String,
    val workflow: String,
    val workflowId: Long,
    val runId: Long,
    val artifactId: Long,
    val actorId: Long,
    val ref: String,
    val dispatchHeadSha: String,
    val sourceSha: String,
    val nonce: String,
    val target: String,
    val recipe: String,
    val toolchain: String,
    val sdkApi: String? = null,
    val sdkSha256: String? = null,
    val firmwareVersion: String? = null,
    val firmwareSha: String? = null,
) {
    init {
        require(REPOSITORY.matches(repository) && FILE_NAME.matches(workflow) && workflow.endsWith(".yml"))
        require(workflowId > 0 && runId > 0 && artifactId > 0 && actorId > 0 && ref.isNotBlank())
        require(COMMIT.matches(dispatchHeadSha) && COMMIT.matches(sourceSha) && NONCE.matches(nonce))
        require(target.isNotBlank() && recipe.isNotBlank() && toolchain.isNotBlank())
        require(sdkSha256 == null || SHA256.matches(sdkSha256))
        require(firmwareSha == null || COMMIT.matches(firmwareSha))
        if (target == "f7") {
            require(recipe in setOf("fap", "firmware"))
            require(listOf(sdkApi, sdkSha256, firmwareVersion, firmwareSha).all { !it.isNullOrBlank() }) {
                "Flipper outputs require an explicit firmware and SDK pin"
            }
        }
    }

    private companion object {
        val REPOSITORY = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")
        val COMMIT = Regex("[a-f0-9]{40}")
        val NONCE = Regex("[a-f0-9]{32}")
    }
}

class ArtifactVerificationException(message: String) : IOException(message)

enum class ArtifactPublisherVerification { NOT_VERIFIED }

data class BuildArtifactEntry(
    val name: String,
    val type: BuildArtifactType,
    val size: Long,
    val sha256: String,
    /** I09: what the manifest says about an APK. A claim only; the installer reads the file itself. */
    val apk: ApkClaim? = null,
)

class StoredBuildArtifact internal constructor(
    val entry: BuildArtifactEntry,
    private val file: File,
) {
    /** The caller owns [output]. File bytes are rechecked before crossing the app-storage boundary. */
    fun copyVerifiedTo(output: OutputStream, checkCancelled: () -> Unit = {}) {
        verifyFile(file, entry, checkCancelled)
        file.inputStream().use { input -> copyDigest(input, output, entry.size, checkCancelled) }
    }

    fun exportTo(openOutput: () -> OutputStream, checkCancelled: () -> Unit) {
        verifyFile(file, entry, checkCancelled)
        openOutput().use { output ->
            file.inputStream().use { input -> copyDigest(input, output, entry.size, checkCancelled) }
        }
    }
}

class StoredBuildArtifacts internal constructor(val files: List<StoredBuildArtifact>) {
    /** Integrity and compatibility verification does not authenticate an app or firmware publisher. */
    val publisherVerification = ArtifactPublisherVerification.NOT_VERIFIED
}

private val FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")
internal val SHA256 = Regex("[a-f0-9]{64}")
private const val MANIFEST_NAME = "manifest.json"
private const val MAX_MANIFEST = 64 * 1024L
internal const val MAX_ARTIFACT_ARCHIVE = 512 * 1024 * 1024L
private const val MAX_EXPANDED = 768 * 1024 * 1024L
private const val MAX_FILES = 32

/** Staging and publication stay under the app's private files directory. */
class BuildArtifactStore(private val directory: File) {
    fun receive(
        request: BuildArtifactRequest,
        archive: InputStream,
        declaredArchiveSize: Long?,
        declaredArchiveSha: String?,
        checkCancelled: () -> Unit = {},
    ): StoredBuildArtifacts {
        if (declaredArchiveSize != null && declaredArchiveSize !in 1..MAX_ARTIFACT_ARCHIVE) {
            fail("Artifact archive is too large or empty")
        }
        if (declaredArchiveSha != null && !SHA256.matches(declaredArchiveSha)) fail("Invalid archive SHA-256")
        directory.mkdirs()
        val stage = Files.createTempDirectory(directory.toPath(), ".incoming-").toFile()
        try {
            val zip = File(stage, "payload.zip")
            val (length, digest) = zip.outputStream().use { file ->
                copyDigest(archive, file, declaredArchiveSize ?: MAX_ARTIFACT_ARCHIVE, checkCancelled)
            }
            if (declaredArchiveSize != null && length != declaredArchiveSize) fail("Truncated artifact download")
            if (declaredArchiveSha != null && digest != declaredArchiveSha) fail("Artifact archive SHA-256 mismatch")
            val files = File(stage, "files").apply { mkdir() }
            val manifest = verifyArchive(zip, files, request, checkCancelled)
            val key = sha256("${request.repository.lowercase()}:${request.runId}:${request.artifactId}".encodeToByteArray())
            val destination = File(directory, key)
            checkCancelled()
            publish(files, destination, manifest, checkCancelled)
            return StoredBuildArtifacts(manifest.map { StoredBuildArtifact(it, File(destination, it.name)) })
        } finally {
            dev.fonebrew.domain.workspace.files.Trash.gone(stage)
        }
    }

    private fun verifyArchive(
        archive: File,
        files: File,
        request: BuildArtifactRequest,
        checkCancelled: () -> Unit,
    ): List<BuildArtifactEntry> = ZipFile(archive).use { zip ->
        val entries = zip.entries().asSequence().take(MAX_FILES + 2).toList()
        if (entries.size !in 2..(MAX_FILES + 1)) fail("Unexpected artifact archive entry count")
        val byName = entries.associateBy { it.name }
        if (byName.size != entries.size || entries.any { it.isDirectory || !FILE_NAME.matches(it.name) }) {
            fail("Artifact archive contains duplicate or unsafe names")
        }
        val manifestEntry = byName[MANIFEST_NAME] ?: fail("Artifact manifest is missing")
        if (manifestEntry.size !in 1..MAX_MANIFEST) fail("Invalid artifact manifest size")
        val manifest = ByteArrayOutputStream()
        zip.getInputStream(manifestEntry).use { copyDigest(it, manifest, MAX_MANIFEST, checkCancelled) }
        val manifestBytes = manifest.toByteArray()
        val expected = readManifest(manifestBytes, request)
        if (byName.keys != expected.map { it.name }.toSet() + MANIFEST_NAME) fail("Archive and manifest entries differ")
        for (entry in expected) {
            val member = byName.getValue(entry.name)
            if (member.size != entry.size) fail("Wrong size for ${entry.name}")
            val stagedFile = File(files, entry.name)
            zip.getInputStream(member).use { input ->
                stagedFile.outputStream().use { output ->
                    val actual = copyDigest(input, output, entry.size, checkCancelled)
                    if (actual.first != entry.size || actual.second != entry.sha256) fail("Integrity check failed for ${entry.name}")
                }
            }
            checkSignature(stagedFile, entry.type)
        }
        File(files, MANIFEST_NAME).writeBytes(manifestBytes)
        expected
    }

    private fun publish(
        staged: File,
        destination: File,
        entries: List<BuildArtifactEntry>,
        checkCancelled: () -> Unit,
    ) {
        try {
            if (!destination.exists()) {
                Files.move(staged.toPath(), destination.toPath(), ATOMIC_MOVE)
                return
            }
        } catch (failure: IOException) {
            if (!destination.isDirectory) throw failure
        }
        val current = File(destination, MANIFEST_NAME)
        if (!current.isFile || current.length() !in 1..MAX_MANIFEST ||
            !current.readBytes().contentEquals(File(staged, MANIFEST_NAME).readBytes())
        ) fail("Stored artifact conflicts with this manifest")
        entries.forEach { verifyFile(File(destination, it.name), it, checkCancelled) }
    }
}

private fun readManifest(bytes: ByteArray, request: BuildArtifactRequest): List<BuildArtifactEntry> {
    val json = try {
        JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
    } catch (_: Exception) {
        fail("Invalid artifact manifest JSON")
    }
    fun matches(key: String, expected: String?) = expected == null || json.optString(key) == expected

    if (json.optInt("schema_version") != 1 || json.optLong("run_id") != request.runId ||
        json.optInt("run_attempt") != 1 || !json.optString("repository").equals(request.repository, ignoreCase = true) ||
        !matches("workflow", request.workflow) || !matches("request_nonce", request.nonce) ||
        !matches("source_sha", request.sourceSha)
    ) fail("Artifact manifest does not match the correlated source and run")
    if (!matches("target", request.target) || !matches("recipe", request.recipe) ||
        !matches("toolchain", request.toolchain) || !matches("sdk_api", request.sdkApi) ||
        !matches("sdk_sha256", request.sdkSha256) || !matches("firmware_version", request.firmwareVersion) ||
        !matches("firmware_sha", request.firmwareSha)
    ) fail("Artifact is incompatible with the selected build target or toolchain")

    val members = json.optJSONArray("artifacts") ?: fail("Artifact manifest has no entries")
    if (members.length() !in 1..MAX_FILES) fail("Invalid number of manifested files")
    var total = 0L
    val names = mutableSetOf<String>()
    val entries = List(members.length()) { index ->
        val value = members.optJSONObject(index) ?: fail("Invalid artifact entry")
        val name = value.optString("name")
        if (!FILE_NAME.matches(name) || name == MANIFEST_NAME || !names.add(name.lowercase())) {
            fail("Invalid or duplicate artifact name")
        }
        val type = BuildArtifactType.entries.singleOrNull { it.manifestName == value.optString("type") }
            ?: fail("Unknown artifact type")
        if (type.extensions.none { name.endsWith(it, ignoreCase = true) }) fail("Artifact type does not match its file name")
        val size = value.optLong("size", -1)
        val digest = value.optString("sha256")
        if (size !in 1..MAX_EXPANDED || !SHA256.matches(digest)) fail("Invalid artifact size or SHA-256")
        total += size
        if (total > MAX_EXPANDED) fail("Artifact bundle is too large")
        BuildArtifactEntry(name, type, size, digest, if (type == BuildArtifactType.APK) readApkClaim(value) else null)
    }
    if (request.target == "f7") {
        val expected = if (request.recipe == "fap") BuildArtifactType.FLIPPER_APP else BuildArtifactType.FIRMWARE_UPDATE
        val auxiliary = setOf(BuildArtifactType.LOG, BuildArtifactType.SYMBOLS)
        if (entries.none { it.type == expected } || entries.any { it.type != expected && it.type !in auxiliary }) {
            fail("Artifact types do not match the selected Flipper recipe")
        }
    }
    return entries
}

private val APK_CLAIM_KEYS = listOf("application_id", "version_code", "signer_sha256", "flavor", "role")

/** All five fields or none: a half-described APK is a malformed manifest, not a weaker claim. */
private fun readApkClaim(value: JSONObject): ApkClaim? {
    val present = APK_CLAIM_KEYS.count { value.has(it) }
    if (present == 0) return null
    if (present != APK_CLAIM_KEYS.size) fail("APK manifest entry is missing some of its identity fields")
    val role = AppRole.entries.singleOrNull { it.name.equals(value.optString("role"), ignoreCase = true) }
        ?: fail("APK manifest entry has an unknown role")
    val versionCode = value.optLong("version_code", -1)
    val signer = value.optString("signer_sha256")
    if (versionCode < 1 || !SHA256.matches(signer) || value.optString("application_id").isBlank() ||
        value.optString("flavor").isBlank()
    ) fail("APK manifest entry has invalid identity fields")
    return ApkClaim(value.optString("application_id"), versionCode, signer, value.optString("flavor"), role)
}

private fun checkSignature(file: File, type: BuildArtifactType) {
    val signature = when (type) {
        BuildArtifactType.APK -> byteArrayOf(0x50, 0x4b, 0x03, 0x04)
        BuildArtifactType.FLIPPER_APP -> byteArrayOf(0x7f, 0x45, 0x4c, 0x46)
        BuildArtifactType.FIRMWARE_UPDATE -> byteArrayOf(0x1f, 0x8b.toByte())
        BuildArtifactType.SYMBOLS -> if (file.extension.equals("elf", true)) {
            byteArrayOf(0x7f, 0x45, 0x4c, 0x46)
        } else return
        BuildArtifactType.LOG -> return
    }
    file.inputStream().use { input ->
        if (signature.any { input.read() != (it.toInt() and 0xff) }) fail("Invalid file signature for ${file.name}")
    }
}

private fun verifyFile(file: File, entry: BuildArtifactEntry, checkCancelled: () -> Unit) {
    if (!file.isFile || file.length() != entry.size) fail("Stored artifact size mismatch")
    val (size, sha) = file.inputStream().use { copyDigest(it, null, entry.size, checkCancelled) }
    if (size != entry.size || sha != entry.sha256) fail("Stored artifact SHA-256 mismatch")
}

private fun copyDigest(
    input: InputStream,
    output: OutputStream?,
    limit: Long,
    checkCancelled: () -> Unit,
): Pair<Long, String> {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var bytes = 0L
    while (true) {
        checkCancelled()
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) fail("Artifact stream made no progress")
        bytes += count
        if (bytes > limit) fail("Artifact size limit exceeded")
        digest.update(buffer, 0, count)
        output?.write(buffer, 0, count)
    }
    return bytes to digest.digest().hex()
}

private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

private fun fail(message: String): Nothing = throw ArtifactVerificationException(message)
