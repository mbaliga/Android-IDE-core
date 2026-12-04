package dev.fonebrew.data.builds

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import dev.fonebrew.domain.builds.ApkIdentity
import dev.fonebrew.domain.builds.ApkInspector
import java.io.File
import java.security.MessageDigest

/**
 * Platform-backed [ApkInspector]. Package name, version code and signer certificates all come from
 * the system's own parse of the file / the installed package, never from a filename or a manifest.
 * Owner-verified only: no device exists in CI, so this class is exercised through [ApkInspector]
 * fakes in JVM tests and through the owner checklist on the phone.
 */
class AndroidApkInspector(private val context: Context) : ApkInspector {
    private val flags = PackageManager.GET_SIGNING_CERTIFICATES

    override fun inspect(file: File): ApkIdentity? = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageArchiveInfo(file.absolutePath, flags)?.toIdentity()
    }.getOrNull()

    override fun installed(packageName: String): ApkIdentity? = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(packageName, flags).toIdentity()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun PackageInfo.toIdentity(): ApkIdentity {
        val info = signingInfo
        val signers = info?.apkContentsSigners.orEmpty().map { sha256Hex(it.toByteArray()) }.toSet()
        return ApkIdentity(
            packageName = packageName,
            versionCode = longVersionCode,
            signerSha256 = signers,
            hasKeyLineage = info?.hasPastSigningCertificates() == true,
        )
    }

    private fun sha256Hex(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
