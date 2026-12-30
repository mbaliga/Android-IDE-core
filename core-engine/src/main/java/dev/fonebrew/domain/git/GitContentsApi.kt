package dev.fonebrew.domain.git

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64

/** A built HTTP request — pure data, so request construction is JVM-testable and
 *  the network execution ([dev.fonebrew.data.GitTransport]) stays a thin adapter. */
data class GitRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
) {
    /** Header VALUES carry the token (Authorization), so they never reach a log or an exception
     *  message through this type's string form. */
    override fun toString(): String =
        "GitRequest($method $url, headers=${headers.keys}, body=${if (body == null) "none" else "${body.length} chars"})"
}

/**
 * Builds the REST "contents API" requests for GitHub and Gitea/Forgejo (they share
 * the shape). Pure: no Android, no network, no Keystore — the token is passed in.
 * The differences between hosts (API base, auth scheme, Accept header) live here in
 * one legible place.
 */
object GitContentsApi {

    fun apiBase(host: GitHost): String = when (host.kind) {
        GitHostKind.GITHUB -> "https://api.github.com"
        GitHostKind.GITEA -> host.baseUrl.trimEnd('/') + "/api/v1"
        GitHostKind.GITLAB -> host.baseUrl.ifBlank { host.kind.defaultBaseUrl }.trimEnd('/') + "/api/v4"
        GitHostKind.BITBUCKET -> "https://api.bitbucket.org/2.0"
        GitHostKind.PLAIN -> error("a plain Git address has no web API")
    }

    /** GET what the host says about the repository itself, which includes who can read it. */
    fun repository(host: GitHost, token: String): GitRequest = GitRequest(
        "GET",
        when (host.kind) {
            GitHostKind.GITLAB -> "${apiBase(host)}/projects/${enc("${host.owner}/${host.repo}")}"
            GitHostKind.BITBUCKET -> "${apiBase(host)}/repositories/${host.owner}/${host.repo}"
            else -> repoBase(host)
        },
        commonHeaders(host, token), null,
    )

    /** GET the repo's branches — also the cheapest "does my token/URL work?" probe. */
    fun listBranches(host: GitHost, token: String): GitRequest =
        GitRequest("GET", "${repoBase(host)}/branches", commonHeaders(host, token), null)

    /** GET a file's content + sha at the host's branch. */
    fun getFile(host: GitHost, path: String, token: String): GitRequest =
        GitRequest(
            "GET",
            "${repoBase(host)}/contents/${encodePath(path)}?ref=${enc(host.branch)}",
            commonHeaders(host, token),
            null,
        )

    /** GET a directory's listing (a JSON array of entries: name/path/type). [path]
     *  blank = the repo root. */
    fun listDir(host: GitHost, path: String, token: String): GitRequest {
        val seg = if (path.isBlank()) "" else "/${encodePath(path)}"
        return GitRequest(
            "GET",
            "${repoBase(host)}/contents$seg?ref=${enc(host.branch)}",
            commonHeaders(host, token),
            null,
        )
    }

    /**
     * Create or, with [sha], update a file. [content] is raw text; we base64 it. GitHub takes a PUT for both. Gitea and
     * Forgejo take a PUT only for a file that is there, by its [sha], and a POST for a new one.
     */
    fun putFile(host: GitHost, path: String, content: String, message: String, sha: String?, token: String): GitRequest {
        val body = JSONObject()
            .put("message", message)
            .put("content", Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8)))
            .put("branch", host.branch)
            .signed(host, "author", "committer")
        if (sha != null) body.put("sha", sha)
        return GitRequest(
            if (sha == null && host.kind == GitHostKind.GITEA) "POST" else "PUT",
            "${repoBase(host)}/contents/${encodePath(path)}",
            commonHeaders(host, token) + ("Content-Type" to "application/json"),
            body.toString(),
        )
    }

    /** DELETE a file; [sha] is the blob sha being removed (required by both hosts). */
    fun deleteFile(host: GitHost, path: String, message: String, sha: String, token: String): GitRequest {
        val body = JSONObject()
            .put("message", message)
            .put("sha", sha)
            .put("branch", host.branch)
            .signed(host, "author", "committer")
        return GitRequest(
            "DELETE",
            "${repoBase(host)}/contents/${encodePath(path)}",
            commonHeaders(host, token) + ("Content-Type" to "application/json"),
            body.toString(),
        )
    }

    /** Without a name and an address the host signs with whoever the token belongs to, which is right as well. */
    internal fun JSONObject.signed(host: GitHost, vararg roles: String): JSONObject = apply {
        if (host.authorName.isBlank() || host.authorEmail.isBlank()) return@apply
        for (r in roles) put(r, JSONObject().put("name", host.authorName).put("email", host.authorEmail))
    }

    private fun repoBase(host: GitHost) = "${apiBase(host)}/repos/${host.owner}/${host.repo}"

    private fun commonHeaders(host: GitHost, token: String): Map<String, String> = mapOf(
        "Authorization" to host.kind.authorization(token),
        "Accept" to host.kind.accept,
    )

    /** Encode each path segment but keep the slashes that structure the repo path. */
    private fun encodePath(path: String): String =
        path.trim('/').split('/').joinToString("/") { enc(it) }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
