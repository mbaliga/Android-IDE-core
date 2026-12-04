package dev.fonebrew.domain.builds

import java.io.File

/**
 * Reads identity from an APK file or an installed package. The Android implementation is
 * [dev.fonebrew.data.builds.AndroidApkInspector]; this seam keeps [SelfBuild] and its callers JVM-testable.
 */
interface ApkInspector {
    /** Identity of the APK at [file], read from the file itself; null when it cannot be parsed. */
    fun inspect(file: File): ApkIdentity?

    /** Identity of [packageName] as installed on this phone; null when it is not installed (or not visible). */
    fun installed(packageName: String): ApkIdentity?
}

/** Result of the one gate every install passes. [verdict] is null only for a third-party app the gate does not judge. */
data class InstallDecision(val candidate: ApkIdentity?, val verdict: InstallVerdict?, val thirdParty: Boolean = false) {
    /** True when the system installer may be launched. */
    val mayLaunch: Boolean get() = thirdParty || verdict?.installable == true

    val message: String
        get() = when {
            candidate == null -> "Not a readable APK. Nothing was installed."
            thirdParty -> "${candidate.packageName} is not a Fonebrew app. The system installer will check its signature itself; Fonebrew did not verify it."
            else -> verdict!!.label + (verdict.let { (it as? InstallVerdict.Blocked)?.guidance?.let { g -> " $g" } } ?: "")
        }
}

object InstallGate {
    /**
     * Fonebrew's own application IDs are judged strictly ([SelfBuild.evaluate]); another Fonebrew
     * flavor is refused outright (it would install beside this app, not replace it); any other
     * package is passed to the system installer unjudged and labelled as such.
     */
    fun decide(inspector: ApkInspector, file: File, runningPackage: String, claim: ApkClaim? = null): InstallDecision {
        val candidate = inspector.inspect(file) ?: return InstallDecision(null, null)
        return when {
            candidate.packageName == runningPackage ->
                InstallDecision(candidate, SelfBuild.evaluate(inspector.installed(runningPackage), candidate, runningPackage, claim))
            SelfBuild.isFonebrewApplicationId(candidate.packageName) ->
                InstallDecision(candidate, InstallVerdict.Blocked(listOf(InstallBlock.PACKAGE_MISMATCH)))
            else -> InstallDecision(candidate, null, thirdParty = true)
        }
    }
}
