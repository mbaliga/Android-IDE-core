package dev.fonebrew.ui.loops

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.asystemofcells.hyle.cells.HylePillTone
import dev.fonebrew.ui.chat.ChatSheet
import dev.fonebrew.ui.rooms.SettingsSwitch
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import com.asystemofcells.hyle.cells.HyleField
import dev.fonebrew.FonebrewApp
import dev.fonebrew.data.loop.Ed25519
import dev.fonebrew.domain.loop.AuthorityDecision
import dev.fonebrew.domain.loop.LoopImportOutcome
import dev.fonebrew.domain.loop.LoopImportPresenter
import dev.fonebrew.domain.loop.LoopSignature
import dev.fonebrew.domain.loop.LoopSigning
import dev.fonebrew.domain.loop.ModelBindingSlot
import dev.fonebrew.ui.rooms.SettingsNote
import dev.fonebrew.ui.rooms.SettingsSection
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.HyleDropdownField
import com.asystemofcells.hyle.cells.HyleFocusLens
import com.asystemofcells.hyle.theme.LocalHyleColors
import dev.fonebrew.contracts.loops.ValidationReportFinding
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.loop.LoopImportPreview
import dev.fonebrew.domain.loop.LoopImportReview
import dev.fonebrew.domain.loop.LoopPackageCodec
import dev.fonebrew.domain.model.ModelSpec
import kotlinx.coroutines.launch

private sealed interface ImportStage {
    data object PickingFile : ImportStage
    data class Reviewing(val bytes: ByteArray, val preview: LoopImportPreview) : ImportStage
    data object Installing : ImportStage
    data class Rejected(val reason: String, val findings: List<ValidationReportFinding>) : ImportStage
}

/** What to show for [bytes]: the review, or why it can't be opened. */
private fun look(bytes: ByteArray): ImportStage = try {
    val decoded = LoopPackageCodec.decode(bytes)
    val preview = LoopImportReview.buildPreview(decoded, LoopPackageCodec.scan(bytes), Ed25519)
    when (val s = preview.signature) {
        is LoopSignature.Broken -> ImportStage.Rejected("${s.why} Ask whoever sent it for a fresh copy.", emptyList())
        else -> ImportStage.Reviewing(bytes, preview)
    }
} catch (e: LoopPackageCodec.UnsafePackageException) {
    ImportStage.Rejected(LoopWords.refused(e.message), e.findings)
} catch (_: Exception) {
    ImportStage.Rejected("It isn't a loop this app can read.", emptyList())
}

/**
 * "Import package…" (LoopRoom): SAF `OPEN_DOCUMENT` → [LoopPackageCodec] decode + safety scan →
 * an authority-review screen showing the manifest's identity/license/provenance AND every
 * capability request as an explicit approve/deny, plus the always-present no-simulator
 * acknowledgement (`LoopInstallationDriver`'s `READY_TO_SIMULATE` gate, FB-RAT-PHN-009) — never
 * auto-activated. Model binding slots (this app's real binding-placeholder equivalent — a
 * node's requested model id, `LoopImportReview.modelBindingSlots`) are resolved to a locally
 * available model before Install enables. Rejection (unsafe/incompatible) short-circuits before
 * this screen ever renders — [LoopPackageCodec.decode] runs first.
 *
 * [initialBytes] (asoc-reachability audit item 5, 2026-09-15): LoopRoom's "Templates" browse
 * sheet ([LoopTemplatesDialog]) hands a bundled asset's bytes straight in, skipping only the SAF
 * picker — decode, scan, the full authority-review screen and [LoopImportPresenter] itself are
 * identical either way, so a bundled template gets exactly the same review a user-picked file
 * does, never a trust shortcut around it.
 */
@Composable
fun ImportLoopPackageDialog(
    localModels: List<ModelSpec>,
    onDismiss: () -> Unit,
    onImported: (graph: BpmnGraph, objective: String, provenanceExt: Map<String, String>) -> Unit,
    initialBytes: ByteArray? = null,
    /** [dev.fonebrew.contracts.loops.TransferEnvelope.sourceDescription] — shown in the
     *  installed loop's own import provenance. */
    sourceDescription: String = "a file",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stage by remember {
        mutableStateOf<ImportStage>(
            if (initialBytes != null) {
                look(initialBytes)
            } else {
                ImportStage.PickingFile
            },
        )
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) { onDismiss(); return@rememberLauncherForActivityResult }
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        if (bytes == null) { stage = ImportStage.Rejected("That file couldn't be read.", emptyList()); return@rememberLauncherForActivityResult }
        stage = look(bytes)
    }
    // A Templates pick already has its bytes — only the SAF flow needs the picker launched.
    LaunchedEffect(Unit) { if (initialBytes == null) picker.launch(arrayOf("*/*")) }

    when (val s = stage) {
        is ImportStage.PickingFile -> {}
        is ImportStage.Installing -> BusyLens("Opening it")
        is ImportStage.Rejected -> RejectedPackageLens(s.reason, s.findings, onDismiss)
        is ImportStage.Reviewing -> AuthorityReviewLens(
            preview = s.preview, localModels = localModels, onCancel = onDismiss,
            onApprove = { bindings, approvedCapIds ->
                stage = ImportStage.Installing
                scope.launch {
                    val outcome = LoopImportPresenter().run(
                        packageBytes = s.bytes, sourceDescription = sourceDescription,
                        chooseModelBinding = { slot -> bindings[slot.slotId] },
                        decideAuthority = { AuthorityDecision(approvedCapIds, simulationGapAcknowledged = true) },
                        check = Ed25519,
                    )
                    when (outcome) {
                        is LoopImportOutcome.Installed -> onImported(withModels(outcome.graph, s.preview.modelBindingSlots, bindings), outcome.objective, outcome.importProvenanceExt)
                        is LoopImportOutcome.Rejected -> stage = ImportStage.Rejected(LoopWords.refused(outcome.reason), outcome.findings)
                        is LoopImportOutcome.Cancelled -> onDismiss()
                    }
                }
            },
        )
    }
}

/** Puts the models the person chose into the steps that asked for others. */
private fun withModels(graph: BpmnGraph, slots: List<ModelBindingSlot>, chosen: Map<String, String>): BpmnGraph {
    val byNode = slots.flatMap { slot -> slot.nodeIds.mapNotNull { id -> chosen[slot.slotId]?.let { id to it } } }.toMap()
    return graph.copy(nodes = graph.nodes.map { n -> byNode[n.id]?.let { n.copy(ext = n.ext + ("model" to it)) } ?: n })
}

/** Whose key signed it, in plain words, and a way to remember one that is new. */
@Composable
private fun SignatureBlock(signature: LoopSignature) {
    val keys = (LocalContext.current.applicationContext as FonebrewApp).container.loopKeys
    val known by keys.known.collectAsState()
    var whose by remember { mutableStateOf("") }
    val print = (signature as? LoopSignature.Holds)?.fingerprint
    val name = print?.let { if (it == keys.mine()) "you" else known[it] }
    SettingsSection(
        when { print == null -> "Not signed"; name != null -> "✓ Signed by $name"; else -> "Signed by a key you haven't seen" },
        info = "A signature shows that a file hasn't changed since the holder of a key signed it. It says nothing about who that is, or whether the loop is safe. " +
            "To know a key is someone's, compare the fingerprint with them another way, such as on a call.",
    ) {
        if (print != null) SettingsNote("Key ${LoopSigning.short(print)}")
        if (print != null && name == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HyleField(whose, { whose = it }, label = "Whose is it?", modifier = Modifier.weight(1f))
            HylePill("Remember", { keys.remember(print, whose) }, enabled = whose.isNotBlank(), secondary = true)
        }
    }
}

@Composable
private fun BusyLens(label: String) {
    HyleFocusLens(visible = true, onDismiss = null) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = LocalHyleColors.current.textHigh, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun RejectedPackageLens(reason: String, findings: List<ValidationReportFinding>, onDismiss: () -> Unit) {
    ChatSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("This loop can't be opened", style = MaterialTheme.typography.headlineSmall, color = LocalHyleColors.current.textHigh, textAlign = TextAlign.Center)
            Text(reason, style = MaterialTheme.typography.bodyMedium, color = LocalHyleColors.current.textMid, textAlign = TextAlign.Center)
            findings.map { LoopWords.finding(it.code, it.message) }.distinct().forEach { SettingsNote(it) }
            HylePill("Close", onDismiss, height = 56.dp)
        }
    }
}

/**
 * The last look before a loop from elsewhere is opened (`LOOP_IMPORT_ACTIVATION_CONTRACT.md` §4 to §7): who
 * made it, what its signature is worth, what it can reach, and which model stands in for the ones it names.
 * Each thing it asks to be allowed has its own switch, off to begin with.
 */
@Composable
private fun AuthorityReviewLens(
    preview: LoopImportPreview,
    localModels: List<ModelSpec>,
    onCancel: () -> Unit,
    onApprove: (bindings: Map<String, String>, approvedCapabilityIds: Set<String>) -> Unit,
) {
    val m = preview.manifest
    var approved by remember { mutableStateOf(setOf<String>()) }
    var bindings by remember {
        mutableStateOf(
            preview.modelBindingSlots.associate { slot ->
                val exact = localModels.firstOrNull { it.id == slot.requestedModelId }
                slot.slotId to (exact?.id ?: localModels.firstOrNull()?.id ?: "")
            },
        )
    }
    var willRead by remember { mutableStateOf(false) }
    val waits = when {
        localModels.isEmpty() -> "It needs a model. Get one in Settings, Models."
        preview.modelBindingSlots.any { bindings[it.slotId].isNullOrBlank() } -> "Choose a model for every part of it."
        m.capabilityRequests.any { it.capabilityId !in approved } -> "It only works with everything it asks for."
        !willRead -> "Turn on the last switch to go on."
        else -> null
    }

    ChatSheet(onCancel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                preview.graph.name.ifBlank { m.packageIdentity.loopId }, style = MaterialTheme.typography.headlineSmall,
                color = LocalHyleColors.current.textHigh, modifier = Modifier.semantics { heading() },
            )
            SettingsNote(listOfNotNull(preview.authorName?.let { "By $it" }, "version ${m.packageIdentity.semanticVersion}", m.license ?: "no licence given").joinToString("  ·  "))
            SignatureBlock(preview.signature)

            // The runner itself refuses any address the person hasn't confirmed, however the loop got here.
            if (preview.egress.present) SettingsSection("What it reaches") { EgressNoticeBlock(preview.egress) }
            if (preview.findings.isNotEmpty()) SettingsSection("Worth a look") { preview.findings.map { LoopWords.finding(it.code, it.message) }.distinct().forEach { SettingsNote(it) } }
            if (preview.capabilityItems.isNotEmpty()) SettingsSection("What it asks for") {
                preview.capabilityItems.forEach { item ->
                    val id = item.request.capabilityId
                    SettingsSwitch(LoopWords.asks(id), id in approved, { on -> approved = if (on) approved + id else approved - id })
                    SettingsNote(LoopWords.atWorst(item.bucket))
                    // Whoever made the loop wrote this, so it is shown as their words.
                    item.request.justification?.takeIf { it.isNotBlank() }?.let { SettingsNote("Its maker says: “$it”") }
                }
            }
            if (localModels.isNotEmpty()) SettingsSection("Which model runs it") {
                preview.modelBindingSlots.forEach { slot ->
                    val names = localModels.map { (if (it.isOnDevice) "⌂ " else "☁ ") + it.displayName }
                    HyleDropdownField(
                        value = names.getOrNull(localModels.indexOfFirst { it.id == bindings[slot.slotId] }) ?: "Choose a model",
                        options = names, onSelect = { i -> bindings = bindings + (slot.slotId to localModels[i].id) },
                        label = slot.requestedModelId?.let { "In place of $it" } ?: "For steps that name none", modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            SettingsSwitch("I'll read its steps before I run it", willRead, { willRead = it }, info = "Nothing in it has run here. Try it out, in the loop's own menu, shows where it goes without a model.")
            if (waits != null) SettingsNote(waits)
            HylePill("Open it", { onApprove(bindings, approved) }, enabled = waits == null, height = 56.dp, modifier = Modifier.fillMaxWidth())
            HylePill("Take me back", onCancel, tone = HylePillTone.TEXT, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}
