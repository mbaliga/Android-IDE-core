package dev.fonebrew.domain.git

import dev.fonebrew.domain.cloud.words
import dev.fonebrew.domain.git.GitPublishSupport.headers
import dev.fonebrew.domain.git.GitPublishSupport.repoBase
import org.json.JSONObject

/**
 * Open and fetch pull requests for agent-proposed changes. Pure request builders + parsers (no I/O).
 * GitHub: `POST/GET /repos/{o}/{r}/pulls`. Gitea/Forgejo: same paths, but their create option has no
 * `draft` field (swagger), so a draft request there is typed Unsupported rather than silently non-draft.
 * GitLab: `POST/GET /projects/{id}/merge_requests`, where a draft is a title that starts with "Draft:".
 * Bitbucket: `POST/GET /repositories/{w}/{r}/pullrequests`, never a draft from here.
 */
object GitPullRequestApi {

    data class PullRequest(
        val number: Int,
        val htmlUrl: String,
        /** Host state, e.g. "open" / "closed". */
        val state: String,
        val draft: Boolean,
        val merged: Boolean,
    )

    /** POST a pull request from [head] into [base]. [draft] defaults to true (a human promotes it). */
    fun create(
        host: GitHost,
        title: String,
        body: String,
        head: String,
        base: String,
        token: String,
        draft: Boolean = true,
    ): GitBuild {
        if (title.isBlank()) return GitBuild.Invalid("pull request title is empty")
        GitBranchApi.validate(head)?.let { return GitBuild.Invalid("head: $it") }
        GitBranchApi.validate(base)?.let { return GitBuild.Invalid("base: $it") }
        if ((host.kind == GitHostKind.GITEA || host.kind == GitHostKind.BITBUCKET) && draft) {
            return GitBuild.Unsupported(host.kind, "pull request draft flag")
        }
        val (path, json) = when (host.kind) {
            GitHostKind.PLAIN -> return GitBuild.Unsupported(host.kind, "pull requests")
            GitHostKind.GITLAB -> "merge_requests" to JSONObject()
                .put("title", if (draft) "Draft: $title" else title).put("description", body)
                .put("source_branch", head).put("target_branch", base)
            GitHostKind.BITBUCKET -> "pullrequests" to JSONObject()
                .put("title", title).put("description", body)
                .put("source", branchRef(head)).put("destination", branchRef(base))
            else -> "pulls" to JSONObject().put("title", title).put("body", body).put("head", head).put("base", base)
                .apply { if (host.kind == GitHostKind.GITHUB) put("draft", draft) }
        }
        return GitBuild.Ready(GitRequest("POST", "${repoBase(host)}/$path", headers(host, token, json = true), json.toString()))
    }

    /** GET a pull request by number. */
    fun get(host: GitHost, number: Int, token: String): GitBuild {
        if (number <= 0) return GitBuild.Invalid("pull request number must be positive")
        val path = when (host.kind) {
            GitHostKind.PLAIN -> return GitBuild.Unsupported(host.kind, "pull requests")
            GitHostKind.GITLAB -> "merge_requests"
            GitHostKind.BITBUCKET -> "pullrequests"
            else -> "pulls"
        }
        return GitBuild.Ready(GitRequest("GET", "${repoBase(host)}/$path/$number", headers(host, token), null))
    }

    private fun branchRef(name: String) = JSONObject().put("branch", JSONObject().put("name", name))

    /** Parse a create (201) response. */
    fun parseCreated(status: Int, body: String): GitApiResult<PullRequest> = parse(status, body, setOf(201))

    /** Parse a get (200) response. */
    fun parseFetched(status: Int, body: String): GitApiResult<PullRequest> = parse(status, body, setOf(200))

    private fun parse(status: Int, body: String, ok: Set<Int>): GitApiResult<PullRequest> =
        GitPublishSupport.parseObject(status, body, ok, "pull request") { o ->
            // GitLab numbers by `iid` and says opened/merged; Bitbucket by `id` with the page under links.
            val number = if (o.has("iid")) o.optInt("iid", 0) else if (o.has("number")) o.optInt("number", 0) else o.optInt("id", 0)
            val url = o.words("html_url").ifEmpty { o.words("web_url") }
                .ifEmpty { o.optJSONObject("links")?.optJSONObject("html")?.words("href").orEmpty() }
            val state = when (val raw = o.words("state").lowercase()) { "opened" -> "open"; "merged", "declined", "superseded" -> "closed"; else -> raw }
            if (number <= 0 || url.isEmpty() || state.isEmpty()) null
            else PullRequest(
                number, url, state, o.optBoolean("draft", false),
                o.optBoolean("merged", false) || o.words("state").equals("merged", ignoreCase = true),
            )
        }

    /**
     * PR description. Says plainly that a model proposed the change, names the engine, and states
     * whether it ran in the cloud (a watched object). Contains no links. [summary] is the caller's
     * own text and goes under its own heading.
     */
    fun body(engineName: String, cloud: Boolean, summary: String? = null): String {
        val engine = engineName.trim().ifEmpty { "unnamed engine" }
        val where = if (cloud) {
            "cloud engine (a watched object: the repository content it was shown was sent to that provider)"
        } else {
            "on-device engine (nothing was sent to a cloud provider)"
        }
        return buildString {
            append("This change was proposed by an AI model, not written by a person.\n\n")
            append("- Engine: ").append(engine).append('\n')
            append("- Ran on: ").append(where).append('\n')
            append("- Review it like any other contribution.\n")
            val s = summary?.trim().orEmpty()
            if (s.isNotEmpty()) append("\n## Summary\n\n").append(s).append('\n')
        }
    }
}
