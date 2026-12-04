package dev.fonebrew.domain.builds

import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitRequest
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Builds REST requests + parsers for **CI workflow dispatch** and **run listing** on
 * GitHub Actions and Gitea Actions. Pure, like [BuildsApi]: it builds [GitRequest]s
 * and parses JSON; network execution stays in GitTransport. JVM-tested.
 *
 * A trigger is POST dispatches; results are read via [listRuns] (polling, not push).
 * The design (docs/design/coding-assistant.md) treats CI as the test runner: the
 * owner's own workflows are the oracle, not local tool execution.
 */
object CiTrigger {

    // ---- request builders ----

    /** GET the repo's workflow definitions ("*.yml" files in ".github/workflows/"). */
    fun listWorkflows(host: GitHost, token: String): GitRequest =
        GitRequest("GET", "${actionsBase(host)}/workflows", headers(host, token), null)

    /**
     * POST a `workflow_dispatch` event — triggers a run for [workflowId] on [ref].
     * [workflowId] may be the workflow file name (e.g. `ci.yml`) or its numeric id.
     * Requires the workflow to have `on: workflow_dispatch:` in its YAML.
     */
    fun dispatch(host: GitHost, workflowId: String, ref: String, token: String): GitRequest {
        val body = JSONObject().apply { put("ref", ref) }.toString()
        return GitRequest(
            "POST",
            "${actionsBase(host)}/workflows/${enc(workflowId)}/dispatches",
            headers(host, token),
            body,
        )
    }

    fun dispatchCorrelated(
        host: GitHost,
        workflowId: String,
        ref: String,
        token: String,
        nonce: String,
        sourceSha: String,
    ): GitRequest {
        require(host.kind == GitHostKind.GITHUB)
        require(nonce.matches(Regex("[a-f0-9]{32}")) && isCommitSha(sourceSha))
        return dispatch(host, workflowId, ref, token).copy(body = JSONObject().apply {
            put("ref", ref)
            put("inputs", JSONObject().put("fonebrew_nonce", nonce).put("source_sha", sourceSha))
        }.toString())
    }

    fun workflow(host: GitHost, token: String, workflowId: String): GitRequest =
        GitRequest("GET", "${actionsBase(host)}/workflows/${enc(workflowId)}", headers(host, token), null)

    fun actor(host: GitHost, token: String): GitRequest =
        GitRequest("GET", "${GitContentsApi.apiBase(host)}/user", headers(host, token), null)

    fun commit(host: GitHost, token: String, ref: String): GitRequest =
        GitRequest("GET", "${actionsBase(host).removeSuffix("/actions")}/commits/${enc(ref)}", headers(host, token), null)

    fun correlatedRuns(host: GitHost, token: String, workflowId: String, branch: String, headSha: String): GitRequest =
        GitRequest(
            "GET",
            "${actionsBase(host)}/workflows/${enc(workflowId)}/runs" +
                "?event=workflow_dispatch&branch=${enc(branch)}&head_sha=${enc(headSha)}&per_page=100",
            headers(host, token), null,
        )

    fun run(host: GitHost, token: String, runId: Long): GitRequest =
        GitRequest("GET", "${actionsBase(host)}/runs/$runId", headers(host, token), null)

    fun cancel(host: GitHost, token: String, runId: Long): GitRequest =
        GitRequest("POST", "${actionsBase(host)}/runs/$runId/cancel", headers(host, token), null)

    fun isCommitSha(value: String): Boolean = value.matches(Regex("[0-9a-fA-F]{40}"))

    fun parseRun(json: String): WorkflowRun? = runCatching { readRun(JSONObject(json)) }.getOrNull()

    /**
     * GET recent workflow runs, optionally filtered by [workflowId] and [branch].
     * Pass null to list all runs across all workflows.
     */
    fun listRuns(
        host: GitHost,
        token: String,
        workflowId: String? = null,
        branch: String? = null,
    ): GitRequest {
        val base = "${actionsBase(host)}/runs"
        val params = buildList {
            if (workflowId != null) add("workflow_id=${enc(workflowId)}")
            if (branch != null) add("branch=${enc(branch)}")
        }
        val url = if (params.isEmpty()) base else "$base?${params.joinToString("&")}"
        return GitRequest("GET", url, headers(host, token), null)
    }

    // ---- parsers ----

    /** Parse the `GET /actions/workflows` response. */
    fun parseWorkflows(json: String): List<Workflow> {
        val arr = runCatching { JSONObject(json).optJSONArray("workflows") }.getOrNull()
            ?: return emptyList()
        val out = ArrayList<Workflow>()
        for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            val id = w.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: continue
            out.add(
                Workflow(
                    id = id,
                    name = w.optString("name"),
                    path = w.optString("path"),
                    state = w.optString("state"),
                ),
            )
        }
        return out
    }

    /** Parse a `GET /actions/runs` response into a flat run list. */
    fun parseRuns(json: String, kind: GitHostKind): List<WorkflowRun> {
        val arr = runCatching { JSONObject(json).optJSONArray("workflow_runs") }.getOrNull()
            ?: return emptyList()
        val out = ArrayList<WorkflowRun>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            out.add(readRun(r))
        }
        return out
    }

    private fun readRun(r: JSONObject): WorkflowRun = WorkflowRun(
        id = r.optLong("id"),
        name = r.optString("name"),
        workflowName = r.optString("display_title").ifEmpty { r.optString("name") },
        headBranch = r.optString("head_branch"),
        event = r.optString("event"),
        status = r.optString("status"),
        conclusion = r.optString("conclusion").takeIf { it.isNotBlank() && it != "null" },
        createdAt = r.optString("created_at").ifEmpty { r.optString("run_started_at") },
        updatedAt = r.optString("updated_at"),
        htmlUrl = r.optString("html_url"),
        headSha = r.optString("head_sha"),
        workflowId = r.optLong("workflow_id"),
        actorId = r.optJSONObject("actor")?.optLong("id") ?: 0,
        repo = r.optJSONObject("repository")?.optString("full_name").orEmpty(),
        attempt = r.optInt("run_attempt"),
    )

    // ---- helpers ----

    private fun actionsBase(host: GitHost) =
        "${GitContentsApi.apiBase(host)}/repos/${host.owner}/${host.repo}/actions"

    private fun headers(host: GitHost, token: String): Map<String, String> = mapOf(
        "Authorization" to when (host.kind) {
            GitHostKind.GITHUB -> "Bearer $token"
            GitHostKind.GITEA -> "token $token"
        },
        "Accept" to when (host.kind) {
            GitHostKind.GITHUB -> "application/vnd.github+json"
            GitHostKind.GITEA -> "application/json"
        },
    )

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

/** A CI workflow definition (a `.yml` file in `.github/workflows/` or equivalent). */
data class Workflow(
    val id: String,
    val name: String,
    val path: String,   // e.g. .github/workflows/ci.yml
    val state: String,  // active / disabled_manually / etc.
)

/** One workflow run instance (a triggered invocation). */
data class WorkflowRun(
    val id: Long,
    val name: String,
    val workflowName: String,
    val headBranch: String,
    val event: String,          // push / pull_request / workflow_dispatch / …
    val status: String,         // queued / in_progress / completed
    val conclusion: String?,    // success / failure / cancelled / timed_out / …; null while running
    val createdAt: String,
    val updatedAt: String,
    val htmlUrl: String,
    val headSha: String = "",
    val workflowId: Long = 0,
    val actorId: Long = 0,
    val repo: String = "",
    val attempt: Int = 0,
)
