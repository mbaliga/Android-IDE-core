package dev.fonebrew.ui.loops

import androidx.compose.runtime.rememberCoroutineScope
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.loop.LoopSigning
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HyleChoicePill
import com.asystemofcells.hyle.cells.HyleField
import com.asystemofcells.hyle.cells.HyleFocusLens
import com.asystemofcells.hyle.cells.HyleLensActions
import com.asystemofcells.hyle.cells.HyleLensHeading
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.loop.LoopPackageCodec

/** A short common SPDX list plus a free field — export UI never invents a license, it only offers one. */
private val COMMON_SPDX_LICENSES = listOf(
    "MIT", "Apache-2.0", "BSD-3-Clause", "GPL-3.0-only", "LGPL-3.0-only",
    "MPL-2.0", "CC0-1.0", "CC-BY-4.0", "Proprietary", "Other…",
)

private val SEMVER = Regex("^\\d+\\.\\d+\\.\\d+$")

/**
 * "Export package…" (LoopRoom): a small metadata editor over [LoopPackageCodec], writing the
 * result via SAF `CREATE_DOCUMENT` (owner-verified — no device in this build environment).
 * Loop ID/version are prefilled; license is an SPDX pick-list plus a free field; provenance
 * (producer/version/timestamp) is filled from what the app actually knows, never invented —
 * the user only supplies license and author. Signed with this phone's own key unless turned off.
 */
@Composable
fun ExportLoopPackageDialog(
    graph: BpmnGraph,
    objective: String,
    suggestedLoopId: String,
    onDismiss: () -> Unit,
    onExported: (fileName: String) -> Unit,
) {
    val context = LocalContext.current
    // core-engine carries no versionName of its own (SettingsRoom.kt's About screen has the same
    // constraint) — read the shipping app's real version live via PackageManager.
    val appVersionName = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    var loopId by remember { mutableStateOf(suggestedLoopId) }
    var version by remember { mutableStateOf("1.0.0") }
    var license by remember { mutableStateOf(COMMON_SPDX_LICENSES.first()) }
    var customLicense by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val keys = remember { (context.applicationContext as FonebrewApp).container.loopKeys }
    val mine = remember { keys.mine() }
    var sign by remember { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var pendingBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingFileName by remember { mutableStateOf("") }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes = pendingBytes
        if (uri != null && bytes != null) {
            val wrote = runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }.isSuccess
            if (wrote) onExported(pendingFileName)
        }
        onDismiss()
    }

    val versionValid = version.matches(SEMVER)
    val idValid = loopId.isNotBlank()

    HyleFocusLens(visible = true, onDismiss = onDismiss) {
        HyleLensHeading(
            "Share as a file",
            "One file with its steps, its licence and who made it. Whoever opens it sees what it can reach before anything runs.",
        )
        Column(
            Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HyleField(loopId, { loopId = it }, label = "Loop ID", mandatory = true, modifier = Modifier.fillMaxWidth())
            HyleField(version, { version = it }, label = "Version (SemVer, e.g. 1.0.0)", mandatory = true, modifier = Modifier.fillMaxWidth())
            if (!versionValid) {
                Text("Version must look like 1.0.0.", style = MaterialTheme.typography.labelSmall, color = LocalHyleColors.current.violet)
            }
            Text("License", style = MaterialTheme.typography.labelMedium)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // HyleChip has no wrap layout of its own — a short fixed list fits three per row on a phone.
                for (rowStart in COMMON_SPDX_LICENSES.indices step 3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in rowStart until minOf(rowStart + 3, COMMON_SPDX_LICENSES.size)) {
                            val l = COMMON_SPDX_LICENSES[i]
                            HyleChoicePill(license == l, { license = l }, l)
                        }
                    }
                }
            }
            if (license == "Other…") {
                HyleField(customLicense, { customLicense = it }, label = "License (SPDX id or free text)", modifier = Modifier.fillMaxWidth())
            }
            HyleField(author, { author = it }, label = "Author (optional)", modifier = Modifier.fillMaxWidth())
            HyleField(note, { note = it }, label = "Notes for the recipient (optional)", singleLine = false, modifier = Modifier.fillMaxWidth())
            SettingsSwitch(
                "Sign it", sign, { sign = it },
                info = "A signature shows that the file hasn't changed since it left this phone. The key is made here the first time you sign and never leaves this phone. " +
                    "It proves the key and not who you are, so tell people your fingerprint yourself.",
            )
            if (sign) mine?.let { SettingsNote("Your key: ${LoopSigning.short(it)}") }
            problem?.let { SettingsNote("⚠ $it") }
        }
        HyleLensActions {
            HylePill("Cancel", secondary = true, onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            HylePill(
                "Export…",
                enabled = idValid && versionValid && !working,
                onClick = {
                    val effectiveLicense = (if (license == "Other…") customLicense else license).ifBlank { null }
                    val fileName = "$loopId-$version${LoopPackageCodec.PACKAGE_FILE_EXTENSION}"
                    val request = LoopPackageCodec.ExportRequest(
                        graph = graph, objective = objective, loopId = loopId, semanticVersion = version,
                        licenseId = effectiveLicense, authorName = author.ifBlank { null },
                        appVersion = appVersionName,
                        readme = note.ifBlank { null },
                    )
                    working = true; problem = null
                    scope.launch {
                        // The key store can take a moment, the first time above all.
                        val made = withContext(Dispatchers.Default) { runCatching { LoopPackageCodec.encode(request, if (sign) keys.signer() else null) } }
                        working = false
                        made.onSuccess { pendingBytes = it; pendingFileName = fileName; saveLauncher.launch(fileName) }
                            .onFailure { problem = if (sign) "This phone couldn't sign it. Try again, or share it without a signature." else "It couldn't be written." }
                    }
                },
            )
        }
    }
}
