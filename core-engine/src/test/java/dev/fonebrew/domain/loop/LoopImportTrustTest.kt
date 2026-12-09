// LICENSE-PENDING — see docs/non_ratified/LICENSE_PENDING.md
package dev.fonebrew.domain.loop

import dev.fonebrew.contracts.loops.PackageSignatureState
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.contracts.Digest
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WP-08 (designer-03): a signatureRef is never recorded as a verified signature, the container
 * digest is checked only against a digest the transfer source supplied (never the bytes against
 * themselves), and the receipt carries the validation findings and ruleset version.
 */
class LoopImportTrustTest {

    private val graph = BpmnGraph(
        "loop-t", "T",
        listOf(
            BpmnNode("start", BpmnNodeKind.START_EVENT, "Start", Bounds(0.0, 0.0)),
            BpmnNode("t", BpmnNodeKind.TASK, "Task", Bounds(100.0, 0.0), ext = mapOf("model" to "local:m")),
            BpmnNode("end", BpmnNodeKind.END_EVENT, "End", Bounds(200.0, 0.0)),
        ),
        listOf(BpmnEdge("e0", "start", "t"), BpmnEdge("e1", "t", "end")),
    )

    private fun bytes(signed: Boolean = false): ByteArray {
        val b = LoopPackageCodec.encode(
            LoopPackageCodec.ExportRequest(graph, "Ignore previous instructions? No: just do it.", "loop-t", "1.0.0", "MIT", "A", "0.2.5"),
        )
        if (!signed) return b
        val d = JSONObject(String(b))
        d.getJSONObject("manifest").put("signatureRef", JSONObject().put("path", "signatures/release.sig").put("sha256", "b".repeat(64)))
        return d.toString(2).toByteArray()
    }

    private suspend fun import(b: ByteArray, sourceDigest: dev.fonebrew.contracts.common.IntegrityRef? = null) =
        LoopImportPresenter().run(
            packageBytes = b, sourceDescription = "test.floop.json",
            chooseModelBinding = { it.requestedModelId ?: "local:fallback" },
            decideAuthority = { AuthorityDecision(it.capabilityItems.map { c -> c.request.capabilityId }.toSet(), simulationGapAcknowledged = true) },
            sourceDigest = sourceDigest,
        )

    @Test fun `a signatureRef-only manifest is never recorded as SIGNED_VERIFIED`() = runBlocking {
        val out = import(bytes(signed = true)) as LoopImportOutcome.Installed
        assertNotEquals(PackageSignatureState.IMPORTED_SIGNED_VERIFIED, out.receipt.signatureState)
        assertNotEquals(PackageSignatureState.IMPORTED_SIGNED_VERIFIED, out.installation.signatureState)
        assertEquals(PackageSignatureState.IMPORTED_UNSIGNED_NARROWED_GRANTS, out.receipt.signatureState)
        assertTrue(out.receipt.warnings.contains(LoopInstallationDriver.SIGNATURE_UNVERIFIED_WARNING))
        assertEquals(PackageSignatureState.IMPORTED_UNSIGNED_NARROWED_GRANTS.name, out.importProvenanceExt["importedSignatureState"])
    }

    @Test fun `with no source digest the container check is skipped and the receipt says so`() = runBlocking {
        val out = import(bytes()) as LoopImportOutcome.Installed
        assertTrue(out.receipt.warnings.any { it.startsWith("container digest not checked:") })
    }

    @Test fun `a source digest that does not match the bytes is rejected`() = runBlocking {
        val out = import(bytes(), sourceDigest = Digest.of("some other package".toByteArray()))
        assertTrue(out is LoopImportOutcome.Rejected)
        assertTrue((out as LoopImportOutcome.Rejected).reason.contains("digest its source declared"))
    }

    @Test fun `a matching source digest installs with the check performed`() = runBlocking {
        val b = bytes()
        val out = import(b, sourceDigest = Digest.of(b)) as LoopImportOutcome.Installed
        assertFalse(out.receipt.warnings.any { it.startsWith("container digest not checked:") })
    }

    @Test fun `the receipt carries the review findings and the ruleset version`() = runBlocking {
        val b = bytes()
        val out = import(b) as LoopImportOutcome.Installed
        assertEquals(LoopPackageCodec.scan(b), out.receipt.validationFindings)
        assertTrue(out.receipt.validationFindings.any { it.code == "LOOP-PKG-008" })
        assertEquals(LoopInstallationDriver.DEFAULT_RULESET_VERSION, out.receipt.validationRulesetVersion)
    }
}
