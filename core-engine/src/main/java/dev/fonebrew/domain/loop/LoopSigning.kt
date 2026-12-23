// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.contracts.common.IntegrityRef
import dev.fonebrew.contracts.loops.LoopPackageIdentity
import dev.fonebrew.domain.contracts.Digest
import org.json.JSONObject
import java.util.Base64

/** Checks an Ed25519 signature. */
fun interface SignatureCheck {
    fun holds(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean

    companion object {
        /** With nothing to check a signature with, no signature holds. */
        val NONE = SignatureCheck { _, _, _ -> false }
    }
}

/** Someone's key to sign with. The private half never comes out of whatever stands behind this. */
interface LoopSigner {
    /** 32 bytes. */
    val publicKey: ByteArray
    /** Whether the phone's own key store does the signing, or only locks the key away. */
    val inKeystore: Boolean
    fun sign(message: ByteArray): ByteArray
}

/** What a loop file's signature says when it is opened. */
sealed interface LoopSignature {
    data object None : LoopSignature
    /** The file is as it was when the holder of this key signed it. It says nothing about who that is. */
    data class Holds(val fingerprint: String) : LoopSignature
    /** It was signed, and what is in it now isn't what was signed. */
    data class Broken(val why: String) : LoopSignature
}

/**
 * Signatures on shared loops, as `schemas/loops/loop-package-signature.schema.json` lays them out: Ed25519
 * over the loop's id, its version, the digest of its contents, the way that digest was written down, the
 * key's fingerprint and how the file was given away.
 */
object LoopSigning {
    const val PATH = "signatures/publisher.signature.json"
    /** Given from hand to hand, not through a listing. */
    const val CHANNEL = "UNLISTED_DRAFT"

    fun fingerprint(publicKey: ByteArray): String = Digest.of(publicKey).digestHex

    /** The first part of a fingerprint in groups, short enough to read out to someone. */
    fun short(fingerprint: String): String = fingerprint.take(20).chunked(4).joinToString(" ")

    private fun message(id: LoopPackageIdentity, content: IntegrityRef, fingerprint: String, channel: String): ByteArray = LoopCanon.bytes(
        mapOf(
            "canonicalizationVersion" to LoopCanon.VERSION, "publisherKeyFingerprint" to fingerprint, "releaseChannel" to channel,
            "releaseIdentity" to identity(id, content),
        ),
    )

    private fun identity(id: LoopPackageIdentity, content: IntegrityRef) = mapOf(
        "loopId" to id.loopId, "semanticVersion" to id.semanticVersion,
        "packageContentDigest" to mapOf("algorithm" to content.algorithm.wireValue, "digestHex" to content.digestHex, "byteLength" to content.byteLength),
    )

    fun sign(signer: LoopSigner, id: LoopPackageIdentity, content: IntegrityRef, at: String): JSONObject {
        val print = fingerprint(signer.publicKey)
        val b64 = Base64.getEncoder()
        val signature = signer.sign(message(id, content, print, CHANNEL))
        return JSONObject()
            .put("signatureAlgorithm", "Ed25519").put("publisherKeyFingerprint", print)
            // Not in the schema's own list, which lets more be added: without it nobody could check the signature.
            .put("publisherPublicKey", b64.encodeToString(signer.publicKey))
            .put("signedDigest", b64.encodeToString(signature))
            .put("releaseIdentity", JSONObject(identity(id, content).let { it + ("packageContentDigest" to JSONObject(it["packageContentDigest"] as Map<*, *>)) }))
            .put("canonicalizationVersion", LoopCanon.VERSION).put("releaseChannel", CHANNEL).put("signedAtUtc", at)
            .put("keyProvenance", if (signer.inKeystore) "PHONE_KEYSTORE" else "SOFT_KEY")
            .put("softKeyScope", if (signer.inKeystore) JSONObject.NULL else "UNLISTED_DRAFT_ONLY")
    }

    /**
     * What [record] is worth for a file that says it is [id] and whose contents, digested afresh, are [content].
     * [content] is null when the contents can't be written down in the agreed form.
     */
    fun judge(record: JSONObject, id: LoopPackageIdentity, content: IntegrityRef?, check: SignatureCheck): LoopSignature = try {
        val key = Base64.getDecoder().decode(record.getString("publisherPublicKey"))
        val signature = Base64.getDecoder().decode(record.getString("signedDigest"))
        val print = record.getString("publisherKeyFingerprint")
        val said = record.getJSONObject("releaseIdentity")
        val digest = said.getJSONObject("packageContentDigest")
        when {
            record.getString("signatureAlgorithm") != "Ed25519" || record.getString("canonicalizationVersion") != LoopCanon.VERSION ->
                LoopSignature.Broken("It was signed in a way this version of Fonebrew can't check.")
            key.size != 32 || signature.size != 64 || fingerprint(key) != print -> LoopSignature.Broken("Its key and its signature don't belong together.")
            content == null || said.getString("loopId") != id.loopId || said.getString("semanticVersion") != id.semanticVersion ||
                digest.getString("digestHex") != content.digestHex || digest.getString("algorithm") != content.algorithm.wireValue || digest.getLong("byteLength") != content.byteLength ->
                LoopSignature.Broken(CHANGED)
            !check.holds(key, message(id, content, print, record.getString("releaseChannel")), signature) -> LoopSignature.Broken(CHANGED)
            else -> LoopSignature.Holds(print)
        }
    } catch (_: org.json.JSONException) {
        LoopSignature.Broken("Its signature can't be read.")
    } catch (_: IllegalArgumentException) {
        LoopSignature.Broken("Its signature can't be read.")
    }

    private const val CHANGED = "It was changed after it was signed."
}
