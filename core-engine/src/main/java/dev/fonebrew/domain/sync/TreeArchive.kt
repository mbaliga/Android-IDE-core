package dev.fonebrew.domain.sync

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import org.json.JSONObject

/**
 * The open, diff-friendly on-disk format for the message tree — the foundation of
 * tree-sovereignty (docs/design/tree-sovereignty.md). The whole tree is a set of
 * files the user can keep in a Git repo they own; because nodes are append-only
 * and uniquely identified, files are created and never edited, and merging is a
 * conflict-free union.
 *
 * This is a *contract*: the format is documented so any tool can read a user's
 * history (the "discard the shell" promise). Bump [FORMAT_VERSION] only with a
 * migration. Pure domain (org.json) — no Android, JVM-testable.
 *
 *   fonebrew/manifest.json     { "format": "fonebrew-tree", "version": 1 }
 *   fonebrew/nodes/<id>.json    one node each
 *
 * **Legacy layout:** before the product was named Fonebrew the same files lived under
 * `aarso/` with format `aarso-tree`. Writes always use `fonebrew/`; [read] and
 * [readObject3dFiles] still accept the legacy `aarso/` paths so a repo synced by an older
 * build restores unchanged (the v1 file contents are identical — only the directory moved).
 */
object TreeArchive {

    const val FORMAT_VERSION = 1
    const val MANIFEST_PATH = "fonebrew/manifest.json"
    const val NODES_DIR_PATH = "fonebrew/nodes"
    private const val NODES_DIR = "fonebrew/nodes/"
    private const val OBJECT3D_DIR = "fonebrew/objects3d/"

    /** Pre-rename layout — read-only, never written. */
    const val LEGACY_NODES_DIR_PATH = "aarso/nodes"
    private const val LEGACY_NODES_DIR = "aarso/nodes/"
    private const val LEGACY_OBJECT3D_DIR = "aarso/objects3d/"

    /** Serialize [nodes] to a map of repo-relative path → file content. */
    fun write(nodes: List<MessageNode>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out[MANIFEST_PATH] = manifest()
        for (n in nodes) out["$NODES_DIR${n.id}.json"] = nodeToJson(n)
        return out
    }

    /** The manifest, as [write] puts it. */
    fun manifest(): String = JSONObject().put("format", "fonebrew-tree").put("version", FORMAT_VERSION).toString(2)

    /** One node as its own file: name inside [NODES_DIR_PATH] and content. */
    fun nodeFile(n: MessageNode): Pair<String, String> = "${n.id}.json" to nodeToJson(n)

    /** One node file's message, or null when the file isn't one. */
    fun readNode(json: String): MessageNode? = runCatching { nodeFromJson(json) }.getOrNull()

    /** Read back every node file in [files] (ignores the manifest and anything else). */
    fun read(files: Map<String, String>): List<MessageNode> =
        files.entries
            .filter { (it.key.startsWith(NODES_DIR) || it.key.startsWith(LEGACY_NODES_DIR)) && it.key.endsWith(".json") }
            .map { nodeFromJson(it.value) }
            .distinctBy { it.id }

    /**
     * docs/design/objects-3d.md §8: "Export-everything includes the directory." Same
     * repo-relative-path -> content shape [write] uses (so it flows through the identical
     * GitBackup pipeline unchanged) — the objects3d/ store's binary bytes are
     * base64-encoded so the map's value stays a plain [String], the way every other content
     * entry here already is. [readObject3dFiles] is the exact inverse, for a future restore path
     * (mirrors [read]'s own "ignore anything that isn't ours" filtering).
     */
    fun writeObject3dFiles(files: Map<String, ByteArray>): Map<String, String> =
        files.entries.associate { (relativePath, bytes) ->
            "$OBJECT3D_DIR$relativePath" to java.util.Base64.getEncoder().encodeToString(bytes)
        }

    fun readObject3dFiles(files: Map<String, String>): Map<String, ByteArray> =
        files.entries
            .filter { it.key.startsWith(OBJECT3D_DIR) || it.key.startsWith(LEGACY_OBJECT3D_DIR) }
            .associate {
                it.key.removePrefix(OBJECT3D_DIR).removePrefix(LEGACY_OBJECT3D_DIR) to java.util.Base64.getDecoder().decode(it.value)
            }

    private fun nodeToJson(n: MessageNode): String {
        val obj = JSONObject()
        obj.put("id", n.id)
        obj.put("parentId", n.parentId ?: JSONObject.NULL)
        obj.put("role", n.role.wire)
        obj.put("content", n.content)
        obj.put("modelId", n.modelId ?: JSONObject.NULL)
        obj.put("createdAt", n.createdAt)
        obj.put("tokenCounts", JSONObject().apply { n.tokenCounts.forEach { (k, v) -> put(k, v) } })
        obj.put("metadata", JSONObject().apply { n.metadata.forEach { (k, v) -> put(k, v) } })
        return obj.toString(2)
    }

    private fun nodeFromJson(json: String): MessageNode {
        val obj = JSONObject(json)
        val tokenCounts = LinkedHashMap<String, Int>()
        obj.optJSONObject("tokenCounts")?.let { tc -> tc.keys().forEach { tokenCounts[it] = tc.getInt(it) } }
        val metadata = LinkedHashMap<String, String>()
        obj.optJSONObject("metadata")?.let { md -> md.keys().forEach { metadata[it] = md.getString(it) } }
        return MessageNode(
            id = obj.getString("id"),
            parentId = if (obj.isNull("parentId")) null else obj.getString("parentId"),
            role = Role.fromWire(obj.getString("role")),
            content = obj.getString("content"),
            modelId = if (obj.isNull("modelId")) null else obj.getString("modelId"),
            createdAt = obj.getLong("createdAt"),
            tokenCounts = tokenCounts,
            metadata = metadata,
        )
    }
}
