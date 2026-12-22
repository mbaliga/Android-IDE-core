package dev.fonebrew.ui.develop

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.builds.ApkClaim
import dev.fonebrew.domain.builds.AppRole
import dev.fonebrew.domain.builds.BuildArtifactType
import dev.fonebrew.domain.builds.CiRunRecord
import dev.fonebrew.domain.builds.InstallDecision
import dev.fonebrew.domain.builds.PairVerdict
import dev.fonebrew.domain.builds.SelfBuild
import dev.fonebrew.domain.builds.StoredBuildArtifact
import dev.fonebrew.domain.git.GitHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * I09, Builds → Self-build. Lists the CI runs THIS phone dispatched (durable journal), fetches a finished
 * run's artifact through I08's verified path, then judges each APK by reading the file itself before it
 * can be installed or exported. Build/test, install and store publication are separate operations: nothing
 * here publishes. Runtime behaviour is owner-verified (docs/plans/desktop-replacement/PROGRESS.md, Wave 3).
 */
@Composable
internal fun SelfBuildSection(host: GitHost) {
    val context = LocalContext.current
    val container = (context.applicationContext as FonebrewApp).container
    val scope = rememberCoroutineScope()
    var runs by remember(host.id) { mutableStateOf(container.buildsRepo.journaledRuns(context.filesDir).filter { it.hostId == host.id }.take(5)) }
    var notes by remember(host.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var fetched by remember(host.id) { mutableStateOf<Map<String, List<Judged>>>(emptyMap()) }
    var pendingExport by remember { mutableStateOf<StoredBuildArtifact?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val artifact = pendingExport; pendingExport = null
        val uri = result.data?.data
        if (artifact != null && result.resultCode == Activity.RESULT_OK && uri != null) {
            scope.launch {
                runCatching { container.buildsRepo.exportArtifact(context, artifact, uri) }
                    .onSuccess { notes = notes + ("export" to "Exported ${artifact.entry.name} (re-verified against its SHA-256 as it was written).") }
                    .onFailure { notes = notes + ("export" to "Export failed: ${it.message}. Nothing usable was written by Fonebrew.") }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    Text("Self-build", style = MaterialTheme.typography.titleSmall)
    Hint(
        "Start one from Run → a CI target → \"Self-build (phone + watch)\". It builds, tests and signs this app on the host's CI; " +
            "it never publishes to a store. Install and export are separate steps below, and every APK is checked from the file itself first.",
    )
    if (runs.isEmpty()) {
        Hint("No CI runs started from this phone yet.")
        return
    }
    for (run in runs) {
        WireBox {
            Text("${run.sourceSha.take(7)} on ${run.ref}", style = MaterialTheme.typography.bodyMedium)
            Text(
                "run " + (run.runId?.toString() ?: "not confirmed yet") + " · dispatched ${run.dispatchedAt}",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            notes[run.reconnectToken]?.let { Hint(it) }
            WireButton("Fetch and verify results", enabled = run.runId != null) {
                notes = notes + (run.reconnectToken to "Fetching…")
                scope.launch {
                    val outcome = runCatching { fetchAndJudge(container, context.applicationContext, host, run) }
                    outcome.onSuccess { (files, pair) ->
                        fetched = fetched + (run.reconnectToken to files)
                        notes = notes + (run.reconnectToken to (pair ?: "Fetched ${files.size} files."))
                    }.onFailure { notes = notes + (run.reconnectToken to "Not fetched: ${it.message}. Nothing was stored as usable.") }
                }
            }
            for (item in fetched[run.reconnectToken].orEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(item.artifact.entry.name, style = MaterialTheme.typography.bodySmall)
                Hint(item.decision?.message ?: "${item.artifact.entry.type.manifestName} · ${item.artifact.entry.size / 1024} KB · SHA-256 verified")
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    if (item.decision != null) {
                        WireButton("Install", enabled = item.decision.mayLaunch && item.artifact.entry.apk?.role != AppRole.WATCH) {
                            scope.launch {
                                val d = withContext(Dispatchers.IO) { container.apkInstaller.launchInstall(item.staged!!, item.artifact.entry.apk) }
                                notes = notes + (run.reconnectToken to (if (d.mayLaunch) "Handed to the system installer: ${d.message}" else d.message))
                            }
                        }
                    }
                    WireButton("Export…") {
                        pendingExport = item.artifact
                        exportLauncher.launch(container.buildsRepo.artifactExportIntent(item.artifact))
                    }
                }
                if (item.artifact.entry.apk?.role == AppRole.WATCH) Hint("A watch APK is not installed from the phone's installer; export it and install it on the watch.")
            }
        }
    }
}

private class Judged(val artifact: StoredBuildArtifact, val staged: File?, val decision: InstallDecision?)

/** Fetch via I08, stage each APK in the installer's cache dir (re-verified by hash on copy), and judge it from the file. */
private suspend fun fetchAndJudge(
    container: dev.fonebrew.di.AppContainer,
    appContext: android.content.Context,
    host: GitHost,
    run: CiRunRecord,
): Pair<List<Judged>, String?> = withContext(Dispatchers.IO) {
    val request = container.buildsRepo.selfBuildRequest(host, run)
    val stored = container.buildsRepo.retrieveArtifact(appContext, host, request)
    val staging = File(appContext.cacheDir, "apk-install").apply { mkdirs() }
    val judged = stored.files.map { artifact ->
        if (artifact.entry.type != BuildArtifactType.APK) return@map Judged(artifact, null, null)
        val staged = File(staging, artifact.entry.name)
        staged.outputStream().use { artifact.copyVerifiedTo(it) }
        Judged(artifact, staged, container.apkInstaller.verify(staged, artifact.entry.apk))
    }
    // Phone/watch pairs must share application ID and key, or they install and never talk.
    val pairs = SelfBuild.FLAVORS.mapNotNull { flavor ->
        val phone = judged.firstOrNull { it.artifact.entry.apk?.flavor == flavor && it.artifact.entry.apk?.role == AppRole.PHONE }
        val watch = judged.firstOrNull { it.artifact.entry.apk?.flavor == flavor && it.artifact.entry.apk?.role == AppRole.WATCH }
        val p = phone?.decision?.candidate; val w = watch?.decision?.candidate
        if (p == null || w == null) null else flavor to SelfBuild.checkPair(p, w, phone.artifact.entry.apk, watch.artifact.entry.apk)
    }
    val summary = pairs.joinToString(" ") { (flavor, v) ->
        when (v) {
            PairVerdict.Matched -> "$flavor phone+watch: same application ID and signing key."
            is PairVerdict.Mismatched -> "$flavor phone+watch MISMATCH: ${v.problems.joinToString("; ")}."
        }
    }.ifBlank { null }
    judged to summary
}
