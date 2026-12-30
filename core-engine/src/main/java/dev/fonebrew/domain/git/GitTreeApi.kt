package dev.fonebrew.domain.git

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Builds the Git Data API requests (GitHub; Gitea/Forgejo mirror it) for committing **many files
 * as one commit** — the squashed alternative to the Contents API's one-commit-per-file. Pure data,
 * like [GitContentsApi], so request construction is JVM-testable and [dev.fonebrew.data.GitTransport]
 * stays a thin adapter. Flow: get-ref → get-commit (for its tree) → create-tree (base_tree + new
 * blobs) → create-commit → update-ref.
 */
object GitTreeApi {
    private const val PLAIN = "100644"
    private const val PROGRAM = "100755"
    private const val LINK = "120000"
    private const val INSIDE = "160000"

    /** GET the branch ref → its head commit sha. (GitHub: `git/ref`; Gitea: `git/refs`.) */
    fun getRef(host: GitHost, token: String): GitRequest {
        val seg = if (host.kind == GitHostKind.GITHUB) "git/ref/heads" else "git/refs/heads"
        return GitRequest("GET", "${repoBase(host)}/$seg/${enc(host.branch)}", headers(host, token), null)
    }

    /** GET a commit → its tree sha. */
    fun getCommit(host: GitHost, sha: String, token: String): GitRequest =
        GitRequest("GET", "${repoBase(host)}/git/commits/${enc(sha)}", headers(host, token), null)

    /** GET one folder of a tree: what is in it, each with its mode. */
    fun getTree(host: GitHost, sha: String, token: String): GitRequest =
        GitRequest("GET", "${repoBase(host)}/git/trees/${enc(sha)}", headers(host, token), null)

    /** Something at [path] that writing a file there would replace: a link, a project inside this one, or a folder. */
    class NotAFile(val path: String, mode: String) : IllegalStateException(
        "$path is ${when (mode) { LINK -> "a link to another file"; INSIDE -> "a project inside this one"; else -> "a folder there" }}, so it can't be written as a file. Leave it out.",
    )

    /**
     * How the base tree [root] keeps each of [paths] that is in it, so that a program that may be started still may be
     * afterwards. Read folder by folder with [read], since the whole tree of a large repository comes cut short.
     */
    suspend fun modes(root: String, paths: Collection<String>, read: suspend (sha: String) -> String): Map<String, String> {
        val seen = HashMap<String, JSONObject>()
        val found = LinkedHashMap<String, String>()
        for (path in paths) {
            var at: String? = root
            val parts = path.trim('/').split('/')
            for ((i, name) in parts.withIndex()) {
                val folder = at?.let { sha -> seen[sha] ?: JSONObject(read(sha)).also { seen[sha] = it } } ?: break
                val inside = folder.getJSONArray("tree")
                val e = (0 until inside.length()).map(inside::getJSONObject).firstOrNull { it.getString("path") == name }
                if (e == null) { check(!folder.optBoolean("truncated")) { "The folder of $path is too large to look through." }; break }
                val mode = e.getString("mode")
                if (i < parts.lastIndex) at = e.getString("sha").takeIf { e.getString("type") == "tree" }
                else if (e.getString("type") != "blob" || mode == LINK) throw NotAFile(path, mode)
                else found[path] = if (mode == PROGRAM) PROGRAM else PLAIN
            }
        }
        return found
    }

    /** POST a new tree over [baseTreeSha] with one blob entry per (path, content), each kept as [modes] says. [deletions] are
     *  expressed the Git Data way: an entry for the path with `sha: null` removes it from the base tree. */
    fun createTree(
        host: GitHost,
        baseTreeSha: String,
        files: List<Pair<String, String>>,
        token: String,
        deletions: List<String> = emptyList(),
        /** What [modes] found. A file that isn't in it is new, and a plain one. */
        modes: Map<String, String> = emptyMap(),
    ): GitRequest {
        val tree = JSONArray()
        for ((path, content) in files) {
            tree.put(
                JSONObject()
                    .put("path", path)
                    .put("mode", modes[path] ?: PLAIN)
                    .put("type", "blob")
                    .put("content", content),
            )
        }
        for (path in deletions) {
            tree.put(
                JSONObject()
                    .put("path", path)
                    .put("mode", PLAIN)
                    .put("type", "blob")
                    .put("sha", JSONObject.NULL),
            )
        }
        val body = JSONObject().put("base_tree", baseTreeSha).put("tree", tree)
        return GitRequest("POST", "${repoBase(host)}/git/trees", jsonHeaders(host, token), body.toString())
    }

    /** POST a commit pointing at [treeSha] with [parentSha]. */
    fun createCommit(host: GitHost, message: String, treeSha: String, parentSha: String, token: String): GitRequest {
        val author = JSONObject().put("name", host.authorName).put("email", host.authorEmail)
        val body = JSONObject()
            .put("message", message)
            .put("tree", treeSha)
            .put("parents", JSONArray().put(parentSha))
            .put("author", author)
        return GitRequest("POST", "${repoBase(host)}/git/commits", jsonHeaders(host, token), body.toString())
    }

    /** PATCH the branch ref to [commitSha] (fast-forward; no force). */
    fun updateRef(host: GitHost, commitSha: String, token: String): GitRequest {
        val body = JSONObject().put("sha", commitSha).put("force", false)
        return GitRequest(
            "PATCH",
            "${repoBase(host)}/git/refs/heads/${enc(host.branch)}",
            jsonHeaders(host, token),
            body.toString(),
        )
    }

    private fun repoBase(host: GitHost) = "${GitContentsApi.apiBase(host)}/repos/${host.owner}/${host.repo}"

    private fun headers(host: GitHost, token: String): Map<String, String> = mapOf(
        "Authorization" to host.kind.authorization(token),
        "Accept" to host.kind.accept,
    )

    private fun jsonHeaders(host: GitHost, token: String) = headers(host, token) + ("Content-Type" to "application/json")

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
