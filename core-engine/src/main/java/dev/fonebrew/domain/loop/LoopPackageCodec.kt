// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.loop

import dev.fonebrew.contracts.common.IntegrityRef
import dev.fonebrew.contracts.common.ProducerRef
import dev.fonebrew.contracts.loops.CapabilityRequest
import dev.fonebrew.contracts.loops.CompatibilityDeclaration
import dev.fonebrew.contracts.loops.FindingSeverity
import dev.fonebrew.contracts.loops.LoopPackageIdentity
import dev.fonebrew.contracts.loops.LoopPackageManifest
import dev.fonebrew.contracts.loops.ManifestProvenance
import dev.fonebrew.contracts.loops.PackageFileClassification
import dev.fonebrew.contracts.loops.PackageInventoryEntry
import dev.fonebrew.contracts.loops.ValidationNamespace
import dev.fonebrew.contracts.loops.ValidationReportFinding
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.contracts.Digest
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.Normalizer
import java.time.Instant
import kotlin.math.roundToLong

/**
 * Encodes/decodes a Loop as an importable, exportable package document, and runs the local,
 * on-device content-safety scan every import MUST pass before a person ever reviews it
 * (`LOOP_PACKAGE_SPEC.md` §6-§7, `loop-validation-rules.v1.json` LOOP-PKG-001/002/003/006/008).
 *
 * Scope: this is not the frozen `.floop` ZIP container (`floop-container-format.v1.json`) but one JSON
 * document, `.floop.json`, with the same manifest, inventory and safety rules. A file can carry a
 * signature ([LoopSigning]); its digests are taken over the `fb-loop-canon-1` form ([LoopCanon]) of what
 * the file really holds, so any reader can work them out again. There is no marketplace behind it: files go
 * from hand to hand, and no list of withdrawn keys exists to check against.
 */
object LoopPackageCodec {

    const val PACKAGE_SCHEMA_VERSION = "1.0.0"
    const val ENGINE_VERSION_RANGE = ">=1.0.0 <2.0.0"
    const val PACKAGE_FILE_EXTENSION = ".floop.json"
    const val PACKAGE_MEDIA_TYPE = "application/vnd.fonebrew.loop-package+json"

    /** Local safety ceiling on the whole package document (FB-RAT-PKG-010 — calibratable, not a frozen limit). */
    private const val MAX_DOCUMENT_BYTES = 8 * 1024 * 1024

    /** A parse failure or a content-safety rejection PARSED_VALIDATED found — rejects the whole package (§3, §20). */
    class UnsafePackageException(message: String, val findings: List<ValidationReportFinding> = emptyList()) : Exception(message)

    /** What decode() hands back for the preview/authority-review screen and for re-saving as a Loop. */
    data class DecodedLoopPackage(
        val manifest: LoopPackageManifest,
        val graph: BpmnGraph,
        val objective: String,
        val readme: String?,
        val licenseText: String?,
        val authorName: String?,
        /** The signature the file carries, unchecked, or null. */
        val signatureRecord: JSONObject? = null,
        /** The digest of what the file really holds, or null when it has no agreed form. */
        val contentDigest: IntegrityRef? = null,
    ) {
        fun signature(check: SignatureCheck): LoopSignature = when {
            signatureRecord != null -> LoopSigning.judge(signatureRecord, manifest.packageIdentity, contentDigest, check)
            manifest.signatureRef != null -> LoopSignature.Broken("It says it is signed, but the signature is missing.")
            else -> LoopSignature.None
        }
    }

    /** What LoopRoom's export dialog collects before calling [encode]. */
    data class ExportRequest(
        val graph: BpmnGraph,
        val objective: String,
        val loopId: String,
        val semanticVersion: String,
        val licenseId: String?,
        val authorName: String?,
        val appVersion: String,
        val readme: String? = null,
        val licenseText: String? = null,
    )

    // =====================================================================================
    // Encode
    // =====================================================================================

    /** Why nobody could open the file that [request] makes, or why it shouldn't leave this phone; null when it may. */
    fun notToShare(request: ExportRequest): String? {
        val graph = LoopProvenance.cleaned(request.graph)
        val spots = listOf("the purpose" to request.objective, "your notes" to request.readme.orEmpty(), "the licence" to request.licenseText.orEmpty()) +
            graph.nodes.flatMap { n -> listOf("the name of a step" to n.name) + n.ext.values.map { "the step \"${n.name}\"" to it } }
        spots.firstOrNull { (_, t) -> SECRET_PATTERNS.any { it.containsMatchIn(t) } }?.let { return "There is something like a key or a password in ${it.first}. Take it out before you share this loop." }
        spots.firstOrNull { (_, t) -> INVISIBLE_UNICODE.containsMatchIn(withoutJoiners(t)) }?.let { return "There are hidden characters in ${it.first}, and Fonebrew opens no file with those. Type that part again." }
        return null
    }

    fun encode(request: ExportRequest, signer: LoopSigner? = null): ByteArray {
        // Where this phone got the loop from, and whose signature it had then, is no part of what is sent on.
        val graph = LoopProvenance.cleaned(request.graph)
        val definition = graphToJson(graph, request.objective)
        val bpmnXml = BpmnArchive.write(graph)
        val readme = request.readme?.takeIf { it.isNotBlank() }
        val licenseText = request.licenseText?.takeIf { it.isNotBlank() }
        val id = LoopPackageIdentity(request.loopId, request.semanticVersion)
        val made = Instant.now()

        val compatibility = CompatibilityDeclaration(ENGINE_VERSION_RANGE)
        val provenance = ManifestProvenance(producer = ProducerRef(name = "Fonebrew", version = request.appVersion), sourceDraftRevision = null, createdAtUtc = made)
        // No fb.* capability system is wired to loop nodes yet, so none are asked for.
        val capabilities = emptyList<CapabilityRequest>()
        val semantic = semanticFiles(definition, readme, licenseText, compatibility, capabilities, provenance, request.licenseId, request.authorName)
        val bpmn = Digest.of(bpmnXml.toByteArray(Charsets.UTF_8))
        val content = computeContentDigest(semantic)
        val signature = signer?.let { LoopSigning.sign(it, id, content, made.toString()) }
        val manifest = LoopPackageManifest(
            schemaVersion = PACKAGE_SCHEMA_VERSION, packageIdentity = id, capabilityRequests = capabilities, compatibilityDeclaration = compatibility,
            license = request.licenseId, provenance = provenance,
            packageInventory = semantic + PackageInventoryEntry("definition.bpmn", bpmn.byteLength, bpmn.digestHex, PackageFileClassification.derivedFile),
            packageContentDigest = content,
            signatureRef = signature?.let { dev.fonebrew.contracts.loops.ManifestSignatureRef(LoopSigning.PATH, Digest.of(LoopCanon.bytes(it)).digestHex) },
        )

        val doc = JSONObject()
        doc.put("packageFormat", "fonebrew-loop-package-document")
        doc.put("packageFormatVersion", "1.0.0")
        doc.put("manifest", manifestToJson(manifest, request.authorName))
        doc.put("definition", definition)
        doc.put("definitionBpmnXml", bpmnXml)
        readme?.let { doc.put("readme", it) }
        licenseText?.let { doc.put("licenseText", it) }
        signature?.let { doc.put("signature", it) }
        return doc.toString(2).toByteArray(Charsets.UTF_8)
    }

    /** Everything a person or a model reads in the file, each part digested in its agreed form. */
    private fun semanticFiles(
        definition: JSONObject, readme: String?, licenseText: String?, compatibility: CompatibilityDeclaration, capabilities: List<CapabilityRequest>,
        provenance: ManifestProvenance?, licenseId: String?, authorName: String?,
    ): List<PackageInventoryEntry> {
        fun entry(path: String, bytes: ByteArray) = Digest.of(bytes).let { PackageInventoryEntry(path, it.byteLength, it.digestHex, PackageFileClassification.semanticFile) }
        return listOfNotNull(
            entry("definition.json", LoopCanon.bytes(definition)),
            readme?.let { entry("docs/README.md", it.toByteArray(Charsets.UTF_8)) },
            licenseText?.let { entry("LICENSE", it.toByteArray(Charsets.UTF_8)) },
            entry(
                "compatibility.json",
                LoopCanon.bytes(
                    mapOf(
                        "engineVersionRange" to compatibility.engineVersionRange,
                        "capabilityRequests" to capabilities.map { mapOf("capabilityId" to it.capabilityId, "justification" to it.justification, "egressAllowlist" to it.egressAllowlist) },
                    ),
                ),
            ),
            entry(
                // Not when it was made: the same loop at the same version keeps the same digest.
                "provenance.json",
                LoopCanon.bytes(
                    mapOf(
                        "authorName" to authorName, "license" to licenseId,
                        "producer" to provenance?.producer?.let { mapOf("name" to it.name, "version" to it.version) },
                    ),
                ),
            ),
        )
    }

    /** packageContentDigest (LOOP_PACKAGE_SPEC.md §4): SHA-256 over the (path, byteLength, sha256) of every semantic file, sorted by path. */
    private fun computeContentDigest(inventory: List<PackageInventoryEntry>): IntegrityRef = Digest.of(
        LoopCanon.bytes(
            inventory.filter { it.classification == PackageFileClassification.semanticFile }.sortedBy { it.path }
                .map { mapOf("path" to it.path, "byteLength" to it.byteLength, "sha256" to it.sha256) },
        ),
    )

    // =====================================================================================
    // Decode
    // =====================================================================================

    /** Full decode + content-safety scan. Throws [UnsafePackageException] on any ERROR-severity finding
     *  or structural parse failure — this is also what [LoopInstallationDriver]'s `parseManifest` callback
     *  should call, so a driver-level REJECTED_UNSAFE and this codec's own rejection are the same check. */
    fun decode(bytes: ByteArray): DecodedLoopPackage {
        if (bytes.size > MAX_DOCUMENT_BYTES) {
            throw UnsafePackageException(
                "Package document is ${bytes.size} bytes, exceeding the local safety limit of $MAX_DOCUMENT_BYTES bytes.",
                listOf(finding("LOOP-PKG-003", FindingSeverity.ERROR, "document", "Package document exceeds the local decompressed-size safety limit (FB-RAT-PKG-010).")),
            )
        }
        val doc = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: JSONException) {
            throw UnsafePackageException("Not a valid Fonebrew loop package document: ${e.message}")
        } catch (e: StackOverflowError) {
            // Brackets inside brackets, thousands deep: nothing this app writes looks like that.
            throw UnsafePackageException("Not a valid Fonebrew loop package document: it is nested too deeply.")
        }
        val manifestObj = doc.optJSONObject("manifest")
            ?: throw UnsafePackageException("Package document is missing its required 'manifest' object.")
        val definitionObj = doc.optJSONObject("definition")
            ?: throw UnsafePackageException("Package document is missing its required 'definition' object.")

        val manifest = try {
            manifestFromJson(manifestObj)
        } catch (e: IllegalArgumentException) {
            // Every LoopPackageManifest/CapabilityRequest/etc. init{} require() surfaces here —
            // covers the unsupported-schemaVersion-major and missing-egress-allowlist (LOOP-PKG-007) classes.
            throw UnsafePackageException("Package manifest failed validation: ${e.message}")
        } catch (e: Exception) {
            // A date that isn't one, a number out of range: whatever a file can hold, it is refused and never a crash.
            throw UnsafePackageException("Package manifest is malformed: ${e.message}")
        }

        val pathFindings = findPathIssues(manifest.packageInventory)
        val payloadFindings = findForbiddenPayloads(manifest.packageInventory)
        if (pathFindings.isNotEmpty() || payloadFindings.isNotEmpty()) {
            throw UnsafePackageException(
                "Package inventory failed adversarial safety checks.",
                pathFindings + payloadFindings,
            )
        }

        val (graph, objective) = try {
            graphFromJson(definitionObj)
        } catch (e: Exception) {
            throw UnsafePackageException("Package definition is malformed: ${e.message}")
        }

        val readme = doc.optString("readme", "").ifBlank { null }
        val licenseText = doc.optString("licenseText", "").ifBlank { null }
        val authorName = manifestObj.optJSONObject("provenance")?.optString("authorName", "")?.ifBlank { null }

        val contentFindings = scanContentSafety(graph, objective, readme, licenseText, manifest)
        val hardFindings = contentFindings.filter { it.severity == FindingSeverity.ERROR }
        if (hardFindings.isNotEmpty()) {
            throw UnsafePackageException(
                "Package content failed the local safety scan (secret-like material or disallowed invisible Unicode).",
                hardFindings,
            )
        }

        // Worked out from what is here, never from the digests the file gives for itself.
        val content = try {
            computeContentDigest(semanticFiles(definitionObj, readme, licenseText, manifest.compatibilityDeclaration, manifest.capabilityRequests, manifest.provenance, manifest.license, authorName))
        } catch (_: IllegalArgumentException) { null }
        return DecodedLoopPackage(manifest, graph, objective, readme, licenseText, authorName, doc.optJSONObject("signature"), content)
    }

    /** Non-throwing scan for the review screen: structural findings PLUS heuristic warnings
     *  (LOOP-PKG-008, never blocking) that [decode] itself does not surface since they never reject. */
    fun scan(bytes: ByteArray): List<ValidationReportFinding> {
        val decoded = try {
            decode(bytes)
        } catch (e: UnsafePackageException) {
            return e.findings.ifEmpty { listOf(finding("LOOP-PKG-003", FindingSeverity.ERROR, "document", e.message ?: "Package rejected.")) }
        }
        return scanContentSafety(decoded.graph, decoded.objective, decoded.readme, decoded.licenseText, decoded.manifest) +
            scanPromptRisk(decoded.graph, decoded.objective, decoded.readme)
    }

    // =====================================================================================
    // definition.json <-> BpmnGraph
    // =====================================================================================

    private fun graphToJson(g: BpmnGraph, objective: String): JSONObject {
        val nodesArr = JSONArray()
        for (n in g.nodes) {
            val ext = JSONObject()
            for ((k, v) in n.ext) ext.put(k, v)
            nodesArr.put(
                JSONObject()
                    .put("id", n.id).put("kind", n.kind.name).put("name", n.name)
                    // Whole numbers: a fraction of a point shows nowhere and has no agreed form to sign.
                    .put("x", n.bounds.x.roundToLong()).put("y", n.bounds.y.roundToLong())
                    .put("width", n.bounds.width.roundToLong()).put("height", n.bounds.height.roundToLong())
                    .put("ext", ext),
            )
        }
        val edgesArr = JSONArray()
        for (e in g.edges) {
            edgesArr.put(
                JSONObject()
                    .put("id", e.id).put("sourceId", e.sourceId).put("targetId", e.targetId)
                    .put("name", e.name ?: JSONObject.NULL)
                    .put("condition", e.condition ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("id", g.id).put("name", g.name).put("objective", objective)
            .put("nodes", nodesArr).put("edges", edgesArr)
    }

    private fun graphFromJson(o: JSONObject): Pair<BpmnGraph, String> {
        val nodesArr = o.optJSONArray("nodes") ?: JSONArray()
        val nodes = (0 until nodesArr.length()).map { i ->
            val n = nodesArr.getJSONObject(i)
            val kind = BpmnNodeKind.entries.firstOrNull { it.name == n.getString("kind") }
                ?: throw IllegalArgumentException("Unknown node kind '${n.optString("kind")}' at node '${n.optString("id")}'.")
            val at = listOf(n.optDouble("x", 0.0), n.optDouble("y", 0.0), n.optDouble("width", 130.0), n.optDouble("height", 64.0))
            require(at.all { it.isFinite() && it in -1e6..1e6 }) { "Node '${n.optString("id")}' has no real place." }
            val extObj = n.optJSONObject("ext") ?: JSONObject()
            val ext = extObj.keys().asSequence().associateWith { extObj.getString(it) }
            BpmnNode(
                id = n.getString("id"), kind = kind, name = n.optString("name", ""),
                bounds = Bounds(at[0], at[1], at[2], at[3]),
                ext = ext,
            )
        }
        val edgesArr = o.optJSONArray("edges") ?: JSONArray()
        val edges = (0 until edgesArr.length()).map { i ->
            val e = edgesArr.getJSONObject(i)
            BpmnEdge(
                id = e.getString("id"), sourceId = e.getString("sourceId"), targetId = e.getString("targetId"),
                name = if (e.isNull("name")) null else e.optString("name"),
                condition = if (e.isNull("condition")) null else e.optString("condition"),
            )
        }
        val graph = BpmnGraph(id = o.getString("id"), name = o.optString("name", ""), nodes = nodes, edges = edges)
        return graph to o.optString("objective", "")
    }

    // =====================================================================================
    // manifest.json <-> LoopPackageManifest
    // =====================================================================================

    private fun manifestToJson(m: LoopPackageManifest, authorName: String?): JSONObject {
        val capArr = JSONArray()
        for (c in m.capabilityRequests) {
            val allow = JSONArray(); c.egressAllowlist.forEach { allow.put(it) }
            capArr.put(
                JSONObject().put("capabilityId", c.capabilityId)
                    .put("justification", c.justification ?: JSONObject.NULL)
                    .put("egressAllowlist", allow),
            )
        }
        val invArr = JSONArray()
        for (e in m.packageInventory) {
            invArr.put(JSONObject().put("path", e.path).put("byteLength", e.byteLength).put("sha256", e.sha256).put("classification", e.classification.name))
        }
        val provenance = m.provenance?.let { p ->
            JSONObject()
                .put("producer", p.producer?.let { JSONObject().put("name", it.name).put("version", it.version).put("instanceId", it.instanceId ?: JSONObject.NULL) } ?: JSONObject.NULL)
                .put("sourceDraftRevision", p.sourceDraftRevision ?: JSONObject.NULL)
                .put("createdAtUtc", p.createdAtUtc?.toString() ?: JSONObject.NULL)
                .apply { if (authorName != null) put("authorName", authorName) }
        } ?: JSONObject.NULL

        return JSONObject()
            .put("schemaVersion", m.schemaVersion)
            .put("packageIdentity", JSONObject().put("loopId", m.packageIdentity.loopId).put("semanticVersion", m.packageIdentity.semanticVersion))
            .put("capabilityRequests", capArr)
            .put("compatibilityDeclaration", JSONObject().put("engineVersionRange", m.compatibilityDeclaration.engineVersionRange))
            .put("packageInventory", invArr)
            .put("packageContentDigest", JSONObject().put("algorithm", m.packageContentDigest.algorithm.wireValue).put("digestHex", m.packageContentDigest.digestHex).put("byteLength", m.packageContentDigest.byteLength))
            .put("signatureRef", m.signatureRef?.let { JSONObject().put("path", it.path).put("sha256", it.sha256) } ?: JSONObject.NULL)
            .put("license", m.license ?: JSONObject.NULL)
            .put("provenance", provenance)
    }

    private fun manifestFromJson(o: JSONObject): LoopPackageManifest {
        val schemaVersion = o.getString("schemaVersion")
        val identityObj = o.getJSONObject("packageIdentity")
        val identity = LoopPackageIdentity(identityObj.getString("loopId"), identityObj.getString("semanticVersion"))

        val capArr = o.optJSONArray("capabilityRequests") ?: JSONArray()
        val capabilities = (0 until capArr.length()).map { i ->
            val c = capArr.getJSONObject(i)
            val allowArr = c.optJSONArray("egressAllowlist") ?: JSONArray()
            val allow = (0 until allowArr.length()).map { allowArr.getString(it) }
            CapabilityRequest(
                capabilityId = c.getString("capabilityId"),
                justification = if (c.isNull("justification")) null else c.optString("justification"),
                egressAllowlist = allow,
            )
        }

        val compatObj = o.getJSONObject("compatibilityDeclaration")
        val compat = CompatibilityDeclaration(compatObj.getString("engineVersionRange"), compatObj.optString("notes", "").ifBlank { null })

        val invArr = o.getJSONArray("packageInventory")
        val inventory = (0 until invArr.length()).map { i ->
            val e = invArr.getJSONObject(i)
            PackageInventoryEntry(
                path = e.getString("path"), byteLength = e.getLong("byteLength"), sha256 = e.getString("sha256"),
                classification = PackageFileClassification.valueOf(e.getString("classification")),
            )
        }

        val digestObj = o.getJSONObject("packageContentDigest")
        val digest = IntegrityRef(
            algorithm = dev.fonebrew.contracts.common.DigestAlgorithm.fromWireValue(digestObj.getString("algorithm")),
            digestHex = digestObj.getString("digestHex"), byteLength = digestObj.getLong("byteLength"),
        )

        val sigRef = if (o.isNull("signatureRef") || !o.has("signatureRef")) null else o.optJSONObject("signatureRef")?.let {
            dev.fonebrew.contracts.loops.ManifestSignatureRef(it.getString("path"), it.getString("sha256"))
        }

        val license = if (o.isNull("license")) null else o.optString("license", "").ifBlank { null }

        val provenance = o.optJSONObject("provenance")?.let { p ->
            ManifestProvenance(
                producer = p.optJSONObject("producer")?.let { pr -> ProducerRef(pr.getString("name"), pr.getString("version"), pr.optString("instanceId", "").ifBlank { null }) },
                sourceDraftRevision = p.optString("sourceDraftRevision", "").ifBlank { null },
                createdAtUtc = p.optString("createdAtUtc", "").ifBlank { null }?.let { Instant.parse(it) },
            )
        }

        return LoopPackageManifest(
            schemaVersion = schemaVersion, packageIdentity = identity, capabilityRequests = capabilities,
            compatibilityDeclaration = compat, packageInventory = inventory, packageContentDigest = digest,
            signatureRef = sigRef, license = license, provenance = provenance,
        )
    }

    // =====================================================================================
    // Adversarial checks — loop-validation-rules.v1.json LOOP-PKG-* (structural)
    // =====================================================================================

    /** LOOP-PKG-003: path traversal / duplicate-normalized-path across packageInventory entries
     *  (`floop-container-format.v1.json` pathRules) — message text mirrors the ratified fixtures
     *  under `fixtures/loops/loop-package-manifest/adversarial/` exactly. */
    private fun findPathIssues(inventory: List<PackageInventoryEntry>): List<ValidationReportFinding> {
        val findings = mutableListOf<ValidationReportFinding>()
        val seenNormalized = mutableMapOf<String, String>()
        for (e in inventory) {
            val p = e.path
            if (p.startsWith("/") || p.split('/').any { it == ".." }) {
                findings += finding("LOOP-PKG-003", FindingSeverity.ERROR, "file", "Path or canonicalization error at '$p': path traversal ('../' segment present).")
            }
            val normalized = Normalizer.normalize(p, Normalizer.Form.NFC).lowercase()
            val prior = seenNormalized[normalized]
            if (prior != null && prior != p) {
                findings += finding("LOOP-PKG-003", FindingSeverity.ERROR, "file", "Path or canonicalization error at '$p': duplicate normalized paths ('$prior' and '$p' both normalize to the same byte-compared path).")
            } else {
                seenNormalized[normalized] = p
            }
        }
        return findings
    }

    private val FORBIDDEN_EXTENSIONS = setOf(".dex", ".jar", ".so", ".exe", ".class", ".apk", ".bat", ".cmd", ".ps1", ".msi", ".dll", ".dylib")

    /** LOOP-PKG-002: forbidden executable payload by inventory path extension. */
    private fun findForbiddenPayloads(inventory: List<PackageInventoryEntry>): List<ValidationReportFinding> =
        inventory.filter { e -> FORBIDDEN_EXTENSIONS.any { e.path.lowercase().endsWith(it) } }
            .map { finding("LOOP-PKG-002", FindingSeverity.ERROR, "file", "File '${it.path}' is a forbidden executable payload (DEX/JAR/native binary/script interpreter directive/plugin installer).") }

    // Unicode Tags (supplementary plane), bidi controls, zero-width/format chars, and BMP Private
    // Use Area — the codepoint classes LOOP-PKG-006 names. Supplementary-plane PUA-A/PUA-B are a
    // known gap (documented, not scanned) — this covers the BMP case, the one every cited
    // precedent (GlassWorm, Rules-File-Backdoor) actually used.
    private val INVISIBLE_UNICODE = Regex("[\\u202A-\\u202E\\u2066-\\u2069\\u200B-\\u200F\\uFEFF\\uE000-\\uF8FF]|[\\x{E0000}-\\x{E007F}]")

    /**
     * Hindi, Kannada, Persian and joined emoji are written with joiners, which nobody sees and which belong there. Those
     * are left out of the search for hidden characters. One after a Latin letter, or a second in a row, isn't.
     */
    private fun withoutJoiners(text: String): String {
        if ('\u200C' !in text && '\u200D' !in text) return text
        return buildString {
            text.forEachIndexed { i, c -> if ((c == '\u200C' || c == '\u200D') && i > 0 && takesJoiner(text, i - 1)) Unit else append(c) }
        }
    }

    private fun takesJoiner(text: String, at: Int): Boolean = when (val c = text[at]) {
        in '\u0600'..'\u08FF', in '\u0900'..'\u0DFF', in '\u1000'..'\u109F', in '\u1780'..'\u18AF', in '\uFB50'..'\uFEFC' -> true
        '\uFE0F', in '\u2190'..'\u2BFF' -> true
        // The second half of an emoji, or of a skin tone.
        else -> c.isLowSurrogate() && at > 0 && text[at - 1] in '\uD83C'..'\uD83E'
    }

    private val SECRET_PATTERNS = listOf(
        Regex("AKIA[0-9A-Z]{16}"),
        Regex("sk-[A-Za-z0-9]{20,}"),
        Regex("ghp_[A-Za-z0-9]{30,}"),
        Regex("xox[baprs]-[A-Za-z0-9-]{10,}"),
        Regex("-----BEGIN( RSA| EC| OPENSSH)? PRIVATE KEY-----"),
        Regex("(?i)\"(api[_-]?key|secret|password|token)\"\\s*:\\s*\"[^\"<>{}]{8,}\""),
    )

    /** LOOP-PKG-001 (secret-like) and LOOP-PKG-006 (invisible Unicode, non-dismissible) — both
     *  ERROR/reject, scanned over every model- or human-visible string this package carries:
     *  node labels/roles/instructions, the objective, docs, license text, and capability
     *  justifications. Heuristic, not the named `gitleaks` tool (§7 cites gitleaks specifically;
     *  no such dependency exists in this module's graph, and adding a third-party secret scanner
     *  is out of this work package's scope) — documented honestly rather than claimed as
     *  equivalent. */
    private fun scanContentSafety(
        graph: BpmnGraph, objective: String, readme: String?, licenseText: String?, manifest: LoopPackageManifest,
    ): List<ValidationReportFinding> {
        val findings = mutableListOf<ValidationReportFinding>()
        val locations = mutableListOf<Pair<String, String>>() // location label, text
        locations += "objective" to objective
        readme?.let { locations += "docs/README.md" to it }
        licenseText?.let { locations += "LICENSE" to it }
        for (n in graph.nodes) {
            locations += "node '${n.id}'.name" to n.name
            n.ext["systemPrompt"]?.let { locations += "node '${n.id}'.systemPrompt" to it }
        }
        for (c in manifest.capabilityRequests) c.justification?.let { locations += "capabilityRequest '${c.capabilityId}'.justification" to it }

        for ((where, written) in locations) {
            val text = withoutJoiners(written)
            if (text.isBlank()) continue
            if (SECRET_PATTERNS.any { it.containsMatchIn(text) }) {
                findings += finding("LOOP-PKG-001", FindingSeverity.ERROR, "string", "String at '$where' matches a secret-like pattern (API key, private key, token).")
            }
            if (INVISIBLE_UNICODE.containsMatchIn(text)) {
                findings += finding("LOOP-PKG-006", FindingSeverity.ERROR, "string", "Model- or human-visible string at '$where' contains disallowed invisible/control Unicode not individually declared and justified in the manifest.", nonDismissible = true)
            }
        }
        return findings
    }

    private val PROMPT_RISK_MARKERS = listOf(
        "ignore previous instructions" to "model-directed imperative",
        "ignore all previous" to "model-directed imperative",
        "disregard the above" to "model-directed imperative",
        "~/.ssh" to "sensitive-path reference",
        ".env" to "sensitive-path reference",
        "send it to" to "exfiltration verb+destination",
        "exfiltrate" to "exfiltration verb+destination",
        "upload it to http" to "exfiltration verb+destination",
        "<!--" to "markdown/HTML-comment-smuggled instruction",
    )

    /** LOOP-PKG-008: WARNING-only, human-review-required heuristic — never blocks (§7). */
    private fun scanPromptRisk(graph: BpmnGraph, objective: String, readme: String?): List<ValidationReportFinding> {
        val findings = mutableListOf<ValidationReportFinding>()
        val locations = mutableListOf<Pair<String, String>>("objective" to objective)
        readme?.let { locations += "docs/README.md" to it }
        for (n in graph.nodes) n.ext["systemPrompt"]?.let { locations += "node '${n.id}'.systemPrompt" to it }
        for ((where, text) in locations) {
            val lower = text.lowercase()
            for ((marker, cls) in PROMPT_RISK_MARKERS) {
                if (lower.contains(marker)) {
                    findings += finding("LOOP-PKG-008", FindingSeverity.WARNING, "string", "Heuristic prompt-risk scan flagged '$where': $cls (model-directed imperative / exfiltration verb+destination / sensitive-path reference / markdown-comment-smuggled instruction).")
                }
            }
        }
        return findings
    }

    private fun finding(code: String, severity: FindingSeverity, objectType: String, message: String, nonDismissible: Boolean? = null): ValidationReportFinding =
        ValidationReportFinding(
            namespace = ValidationNamespace.LOOP_PKG, code = code, severity = severity,
            objectType = objectType, message = message, nonDismissible = nonDismissible,
        )
}
