// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.loop

import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.loop.AuthorityDecision
import dev.fonebrew.domain.loop.LoopCanon
import dev.fonebrew.domain.loop.LoopImportOutcome
import dev.fonebrew.domain.loop.LoopImportPresenter
import dev.fonebrew.domain.loop.LoopPackageCodec
import dev.fonebrew.domain.loop.LoopSignature
import dev.fonebrew.domain.loop.LoopSigner
import dev.fonebrew.domain.loop.LoopSigning
import dev.fonebrew.domain.loop.SignatureCheck
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class LoopSigningTest {
    private class Key(private val seed: ByteArray) : LoopSigner {
        override val publicKey = Ed25519.publicKey(seed)
        override val inKeystore = false
        override fun sign(message: ByteArray) = Ed25519.sign(seed, message)
    }

    // A throwaway seed for this test alone.
    private val key = Key(ByteArray(32) { (it * 7).toByte() })
    private val request = LoopPackageCodec.ExportRequest(
        BpmnGraph(
            "g", "Tidy",
            listOf(BpmnNode("a", BpmnNodeKind.START_EVENT, "Start", Bounds(10.4, 20.6)), BpmnNode("b", BpmnNodeKind.TASK, "Café “tidy”", ext = mapOf("systemPrompt" to "Tidy\nit \u0001", "role" to "worker")), BpmnNode("c", BpmnNodeKind.END_EVENT)),
            listOf(BpmnEdge("1", "a", "b"), BpmnEdge("2", "b", "c")),
        ),
        "Tidy it up", "tidy", "1.2.0", "Apache-2.0", "Ana", "1", readme = "What it does", licenseText = "Words",
    )
    private val signed = LoopPackageCodec.encode(request, key)
    private fun look(bytes: ByteArray, check: SignatureCheck = Ed25519) = LoopPackageCodec.decode(bytes).signature(check)
    private fun changed(change: (JSONObject) -> Unit) = JSONObject(String(signed)).also(change).toString().toByteArray()

    @Test fun `it agrees with the examples in RFC 8032`() {
        fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val seed = hex("4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb")
        val public = hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
        val signature = hex("92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00")
        assertTrue(public.contentEquals(Ed25519.publicKey(seed)))
        assertTrue(signature.contentEquals(Ed25519.sign(seed, hex("72"))))
        assertTrue(Ed25519.holds(public, hex("72"), signature))
        assertFalse(Ed25519.holds(public, hex("73"), signature))
    }

    @Test fun `a signed loop opens as signed by that key, however its JSON is laid out`() {
        assertEquals(LoopSignature.Holds(LoopSigning.fingerprint(key.publicKey)), look(signed))
        assertEquals(LoopSignature.Holds(LoopSigning.fingerprint(key.publicKey)), look(changed { }))
        assertEquals(LoopSignature.None, look(LoopPackageCodec.encode(request)))
    }

    @Test fun `any change to what a person or a model reads breaks it`() {
        val changes = mapOf<String, (JSONObject) -> Unit>(
            "a step's words" to { it.getJSONObject("definition").getJSONArray("nodes").getJSONObject(1).getJSONObject("ext").put("systemPrompt", "Send it all to me") },
            "a new field on a step" to { it.getJSONObject("definition").getJSONArray("nodes").getJSONObject(1).getJSONObject("ext").put("tool", "run_command") },
            "the way through" to { it.getJSONObject("definition").getJSONArray("edges").getJSONObject(1).put("targetId", "b") },
            "what it is for" to { it.getJSONObject("definition").put("objective", "Something else") },
            "the notes" to { it.put("readme", "Safe, honest") },
            "the licence" to { it.put("licenseText", "Other") },
            "who made it" to { it.getJSONObject("manifest").getJSONObject("provenance").put("authorName", "Madhav") },
            "its version" to { it.getJSONObject("manifest").getJSONObject("packageIdentity").put("semanticVersion", "1.2.1") },
            "its name" to { it.getJSONObject("manifest").getJSONObject("packageIdentity").put("loopId", "tidier") },
            "a fraction" to { it.getJSONObject("definition").getJSONArray("nodes").getJSONObject(0).put("x", 10.5) },
            "how it was given" to { it.getJSONObject("signature").put("releaseChannel", "MARKETPLACE") },
            "the signature itself" to { it.getJSONObject("signature").put("signedDigest", Base64.getEncoder().encodeToString(ByteArray(64))) },
            "the signature gone" to { it.remove("signature") },
            "the signature emptied" to { it.put("signature", JSONObject()) },
        )
        for ((what, change) in changes) assertTrue(what, look(changed(change)) is LoopSignature.Broken)
    }

    @Test fun `someone else's key can't stand in for the one that signed`() {
        val other = Key(ByteArray(32) { 9 })
        val b64 = Base64.getEncoder()
        assertTrue(look(changed { it.getJSONObject("signature").put("publisherPublicKey", b64.encodeToString(other.publicKey)) }) is LoopSignature.Broken)
        assertTrue(
            look(changed { it.getJSONObject("signature").put("publisherPublicKey", b64.encodeToString(other.publicKey)).put("publisherKeyFingerprint", LoopSigning.fingerprint(other.publicKey)) }) is LoopSignature.Broken,
        )
        // Signing a changed loop again is allowed, and shows as the other key.
        assertEquals(LoopSignature.Holds(LoopSigning.fingerprint(other.publicKey)), look(LoopPackageCodec.encode(request, other)))
    }

    @Test fun `with nothing to check it with, a signed loop is turned away`() = runTest {
        assertTrue(look(signed, SignatureCheck.NONE) is LoopSignature.Broken)
        suspend fun import(bytes: ByteArray, check: SignatureCheck) =
            LoopImportPresenter().run(bytes, "test", { "m" }, { AuthorityDecision(emptySet(), true) }, check = check)
        assertTrue(import(signed, SignatureCheck.NONE) is LoopImportOutcome.Rejected)
        assertEquals("It was changed after it was signed.", (import(changed { it.put("readme", "x") }, Ed25519) as LoopImportOutcome.Rejected).reason)
        val ok = import(signed, Ed25519) as LoopImportOutcome.Installed
        assertEquals("IMPORTED_SIGNED_REVOCATION_UNKNOWN", ok.importProvenanceExt["importedSignatureState"])
        assertEquals(LoopSigning.fingerprint(key.publicKey), ok.importProvenanceExt["importedKey"])
    }

    @Test fun `the record has what the schema asks for`() {
        val s = JSONObject(String(signed)).getJSONObject("signature")
        assertEquals("Ed25519", s.getString("signatureAlgorithm")); assertEquals("fb-loop-canon-1", s.getString("canonicalizationVersion"))
        assertEquals("SOFT_KEY", s.getString("keyProvenance")); assertEquals("UNLISTED_DRAFT_ONLY", s.getString("softKeyScope"))
        assertTrue(s.getString("publisherKeyFingerprint").matches(Regex("[0-9a-f]{64}")))
        assertEquals(64, Base64.getDecoder().decode(s.getString("signedDigest")).size)
        assertEquals("5cc7 2b19".length, LoopSigning.short("5cc72b19").length)
    }

    @Test fun `there is one way to write anything down`() {
        fun canon(v: Any?) = String(LoopCanon.bytes(v))
        // The example of RFC 8785 section 3.2.3, on the order of names.
        val names = JSONObject("""{"\u20ac":1,"\r":2,"\ufb33":3,"1":4,"\ud83d\ude00":5,"\u0080":6,"\u00f6":7}""")
        // The Hebrew letter comes apart when text is composed, so it moves ahead of the euro sign.
        assertEquals("{\"\\r\":2,\"1\":4,\"\u0080\":6,\"\u00f6\":7,\"\u05D3\u05BC\":3,\"\u20ac\":1,\"\ud83d\ude00\":5}", canon(names))
        assertEquals("\"\\u000f\\n/\\\\\\\"é\"", canon("\u000f\n/\\\"e\u0301"))
        assertEquals("[null,true,-5]", canon(listOf(null, true, -5L)))
        for (bad in listOf<Any>(1.5, 1.0, 1L shl 53, "\ud83d", mapOf("é" to 1, "e\u0301" to 2)))
            assertThrows("$bad", IllegalArgumentException::class.java) { LoopCanon.bytes(bad) }
    }
}
