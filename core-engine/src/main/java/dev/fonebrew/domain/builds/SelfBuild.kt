package dev.fonebrew.domain.builds

import dev.fonebrew.domain.cloud.words

/**
 * I09: the phone maintains its own Android build/test/install cycle on disposable compute. This file
 * is the pure decision core -- no Android, no I/O -- so every refusal below is JVM-tested.
 *
 * Three operations are deliberately separate and never imply each other:
 *  - [SelfBuildOperation.BUILD_AND_TEST]: a correlated CI run assembles and tests the selected source.
 *  - [SelfBuildOperation.INSTALL_ON_PHONE]: a verified APK replaces (or newly installs) an app here.
 *  - [SelfBuildOperation.PUBLISH_TO_STORE]: store publication. Nothing in this module can start it;
 *    it exists in the enum only so a UI has one honest place to say "not part of this flow".
 *
 * What is verified, and what is not: an APK's package name, version code and signing-certificate
 * digests are read from the APK file itself by the platform ([ApkIdentity]); a manifest [ApkClaim]
 * is only a cross-check of that. A matching certificate proves "signed by the same key as the app
 * that is running", which is exactly what Android requires for an in-place upgrade. It does not
 * prove who the publisher is -- see [dev.fonebrew.domain.builds.ArtifactPublisherVerification].
 */
enum class SelfBuildOperation { BUILD_AND_TEST, INSTALL_ON_PHONE, PUBLISH_TO_STORE }

enum class AppRole { PHONE, WATCH }

/** What the platform reports about an APK file or an installed package. Digests are lowercase SHA-256 hex. */
data class ApkIdentity(
    val packageName: String,
    val versionCode: Long,
    val signerSha256: Set<String>,
    /** True when the platform reports a signing-key history (rotation lineage) rather than one fixed key. */
    val hasKeyLineage: Boolean = false,
) {
    init {
        require(packageName.isNotBlank())
        require(signerSha256.all { SHA256_HEX.matches(it) }) { "signer digests must be lowercase SHA-256 hex" }
    }
}

/** What the build's manifest says about one APK. A claim, never a fact: it is compared to [ApkIdentity]. */
data class ApkClaim(
    val applicationId: String,
    val versionCode: Long,
    val signerSha256: String,
    val flavor: String,
    val role: AppRole,
) {
    init {
        require(SHA256_HEX.matches(signerSha256)) { "claimed signer digest must be lowercase SHA-256 hex" }
    }
}

enum class InstallBlock(val message: String) {
    NOT_SIGNED("The APK carries no signing certificate, so Android cannot install it."),
    PACKAGE_MISMATCH("The APK is for a different application ID than the app being updated."),
    SIGNER_MISMATCH("The APK is signed by a different key than the installed app. Android would refuse an in-place update."),
    DOWNGRADE("The APK's version is older than the installed app. Android refuses downgrades."),
    SAME_VERSION("The APK has the same version code as the installed app, so it is not an upgrade."),
    CLAIM_MISMATCH("The build manifest disagrees with the APK file. The file's own contents win and it is blocked."),
    KEY_LINEAGE_UNSUPPORTED("The APK reports a signing-key rotation history. This build does not interpret key rotation."),
}

sealed interface InstallVerdict {
    /** Same application ID, same signing key, newer version: data and settings are kept by Android. */
    data class Upgrade(val installedVersionCode: Long, val newVersionCode: Long) : InstallVerdict

    /** Nothing is installed under this ID. This is an install, never described as an upgrade. */
    data class FreshInstall(val newVersionCode: Long) : InstallVerdict

    data class Blocked(val reasons: List<InstallBlock>) : InstallVerdict {
        init { require(reasons.isNotEmpty()) }
        val guidance: String get() = rollbackGuidance(reasons)
    }

    val installable: Boolean get() = this !is Blocked

    /** The verdict in words, for a UI. Upgrade and fresh install are named differently on purpose. */
    val label: String
        get() = when (this) {
            is Upgrade -> "Upgrade in place ($installedVersionCode → $newVersionCode)"
            is FreshInstall -> "Fresh install (nothing is installed under this ID)"
            is Blocked -> "Blocked: " + reasons.joinToString(" ") { it.message }
        }
}

object SelfBuild {
    /**
     * Decide whether [candidate] may be handed to the system installer.
     *
     * [installed] is the package already on the phone under the candidate's ID (null when absent).
     * [expectedPackage] is what the caller meant to update; a candidate for another ID is refused
     * even when its signature is fine. [claim] is optional because a release asset has no manifest;
     * when present it must agree with the file on every field it carries.
     */
    fun evaluate(
        installed: ApkIdentity?,
        candidate: ApkIdentity,
        expectedPackage: String,
        claim: ApkClaim? = null,
    ): InstallVerdict {
        val reasons = linkedSetOf<InstallBlock>()
        if (candidate.signerSha256.isEmpty()) reasons += InstallBlock.NOT_SIGNED
        if (candidate.packageName != expectedPackage) reasons += InstallBlock.PACKAGE_MISMATCH
        if (candidate.hasKeyLineage || installed?.hasKeyLineage == true) reasons += InstallBlock.KEY_LINEAGE_UNSUPPORTED
        if (claim != null &&
            (claim.applicationId != candidate.packageName || claim.versionCode != candidate.versionCode ||
                claim.signerSha256 !in candidate.signerSha256)
        ) reasons += InstallBlock.CLAIM_MISMATCH
        if (installed != null) {
            if (installed.packageName != candidate.packageName) reasons += InstallBlock.PACKAGE_MISMATCH
            // Equal sets only: a subset or superset is not "the same key" for an upgrade decision.
            if (candidate.signerSha256.isNotEmpty() && installed.signerSha256 != candidate.signerSha256) {
                reasons += InstallBlock.SIGNER_MISMATCH
            }
            if (candidate.versionCode < installed.versionCode) reasons += InstallBlock.DOWNGRADE
            if (candidate.versionCode == installed.versionCode) reasons += InstallBlock.SAME_VERSION
        }
        if (reasons.isNotEmpty()) return InstallVerdict.Blocked(reasons.toList())
        return if (installed == null) InstallVerdict.FreshInstall(candidate.versionCode)
        else InstallVerdict.Upgrade(installed.versionCode, candidate.versionCode)
    }

    /**
     * The phone/watch pair rule: the Wearable Data Layer only delivers between apps with the same
     * application ID AND signing key. A pair that fails this installs cleanly and then never talks,
     * so it is refused before either APK is offered for install.
     */
    fun checkPair(phone: ApkIdentity, watch: ApkIdentity, phoneClaim: ApkClaim? = null, watchClaim: ApkClaim? = null): PairVerdict {
        val problems = mutableListOf<String>()
        if (phone.packageName != watch.packageName) {
            problems += "application IDs differ (${phone.packageName} vs ${watch.packageName}); the Data Layer routes by package name"
        }
        if (phone.signerSha256.isEmpty() || watch.signerSha256.isEmpty()) {
            problems += "an APK carries no signing certificate"
        } else if (phone.signerSha256 != watch.signerSha256) {
            problems += "signing keys differ; the watch would install and never hear the phone"
        }
        if (phoneClaim != null && phoneClaim.role != AppRole.PHONE) problems += "the phone APK's manifest role is ${phoneClaim.role}"
        if (watchClaim != null && watchClaim.role != AppRole.WATCH) problems += "the watch APK's manifest role is ${watchClaim.role}"
        if (phoneClaim != null && watchClaim != null && phoneClaim.flavor != watchClaim.flavor) {
            problems += "flavors differ (${phoneClaim.flavor} vs ${watchClaim.flavor})"
        }
        return if (problems.isEmpty()) PairVerdict.Matched else PairVerdict.Mismatched(problems)
    }

    /**
     * The flavors one self-build run produces. A run builds every flavor so both gates are exercised
     * from one trigger; which APK gets installed is a separate, explicit choice.
     */
    val FLAVORS: List<String> = listOf("full", "play")

    /** Application ID for [role] in [flavor]. Must agree with app/ and watchbrew/ build files (a test pins this). */
    fun applicationId(flavor: String): String = when (flavor) {
        "full" -> "dev.fonebrew.full"
        "play" -> "dev.fonebrew"
        else -> throw IllegalArgumentException("unknown flavor: $flavor")
    }

    fun isFonebrewApplicationId(id: String): Boolean = FLAVORS.any { applicationId(it) == id }

    /** The Actions artifact a self-build run uploads (see .github/workflows/self-build.yml). */
    const val ARTIFACT_NAME = "fonebrew-self-build"

    /** Toolchain string the workflow writes into its manifest; the retrieval request must name the same one. */
    const val TOOLCHAIN = "jdk17-sdk36-ndk28.2.13676358-cmake3.31.6"

    /**
     * Build the I08 retrieval request for a finished, correlated self-build run. Everything identity-bearing
     * comes from the I06 journal [record] (the run the phone itself dispatched); the only thing read from the
     * host here is WHICH artifact of that run to fetch, and it must be exactly one, unexpired, by name.
     * [runArtifactsBody] is the host's `runs/{id}/artifacts` JSON.
     */
    fun artifactRequest(record: CiRunRecord, runArtifactsBody: String): BuildArtifactRequest {
        val runId = record.runId ?: throw ArtifactVerificationException("This run has no confirmed run ID yet; nothing can be fetched")
        val list = try {
            org.json.JSONObject(runArtifactsBody).optJSONArray("artifacts")
        } catch (_: org.json.JSONException) {
            null
        } ?: throw ArtifactVerificationException("Invalid Actions artifact metadata")
        val named = (0 until list.length()).mapNotNull(list::optJSONObject).filter { it.words("name") == ARTIFACT_NAME }
        val artifact = named.singleOrNull() ?: throw ArtifactVerificationException("Expected exactly one '$ARTIFACT_NAME' artifact for this run, found ${named.size}")
        if (artifact.optBoolean("expired", true)) throw ArtifactDownloadException(410, "Artifact has expired")
        return BuildArtifactRequest(
            repository = record.repository, workflow = WORKFLOW, workflowId = record.workflowId, runId = runId,
            artifactId = artifact.optLong("id"), actorId = record.actorId, ref = record.ref,
            dispatchHeadSha = record.dispatchHeadSha, sourceSha = record.sourceSha, nonce = record.nonce,
            target = "android", recipe = "self-build", toolchain = TOOLCHAIN,
        )
    }

    /** The one workflow that builds, tests and signs this app for a phone-triggered self-build. */
    const val WORKFLOW = "self-build.yml"
}

sealed interface PairVerdict {
    data object Matched : PairVerdict
    data class Mismatched(val problems: List<String>) : PairVerdict
}

/** Plain-language next steps for a blocked install. Never suggests uninstalling: that destroys the app's data. */
fun rollbackGuidance(reasons: List<InstallBlock>): String = buildList {
    if (InstallBlock.SIGNER_MISMATCH in reasons) {
        add("Do not uninstall to make it fit: uninstalling deletes this app's data. Export what you need first, " +
            "then rebuild with the stable signing key (see the owner checklist) so the update keeps your data.")
    }
    if (InstallBlock.DOWNGRADE in reasons || InstallBlock.SAME_VERSION in reasons) {
        add("Rolling back to an older build is not an in-place operation on Android. Keep the build you have; " +
            "to go back, export your data and reinstall deliberately.")
    }
    if (InstallBlock.PACKAGE_MISMATCH in reasons) add("Pick the build for this flavor's application ID.")
    if (InstallBlock.CLAIM_MISMATCH in reasons) add("Rebuild: the manifest and the APK come from different builds.")
    if (InstallBlock.NOT_SIGNED in reasons) add("Rebuild with a signing key configured.")
    if (InstallBlock.KEY_LINEAGE_UNSUPPORTED in reasons) add("Install this build manually through the system installer, not through this flow.")
    if (isEmpty()) add("Nothing was installed.")
}.joinToString(" ")

private val SHA256_HEX = Regex("[a-f0-9]{64}")
