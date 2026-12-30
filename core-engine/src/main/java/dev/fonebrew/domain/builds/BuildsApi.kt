package dev.fonebrew.domain.builds

import dev.fonebrew.domain.git.GitActionsApi
import dev.fonebrew.domain.git.GitApiResult
import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitPublishSupport
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitRequest
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Builds the REST requests + response parsers for **app distribution** — listing the
 * APKs your repo's CI produced and their test status, so Fonebrew can show and install
 * them in-app (docs/design/app-distribution.md). Pure, like [GitContentsApi]: it
 * builds [GitRequest]s and parses JSON; the network execution stays in GitTransport.
 *
 * Two APK sources are parsed (the ones actually in use): **Release assets** and a
 * **dist-branch** file (`apk-dist` → `fonebrew-sd.apk`, read via the contents API). CI
 * **checks** become the build's test badge. JVM-tested against sample host JSON.
 */
object BuildsApi {

    // ---- request builders ----

    /** GET the repo's releases (each carries the APK assets). Bitbucket has none and keeps such files under downloads. */
    fun listReleases(host: GitHost, token: String): GitRequest =
        GitRequest("GET", "${repoBase(host)}/" + (if (host.kind == GitHostKind.BITBUCKET) "downloads" else "releases"), headers(host, token), null)

    /** GET the CI verdict for a commit/branch ref. GitHub = check-runs; Gitea = combined status. */
    fun checks(host: GitHost, ref: String, token: String): GitRequest {
        val path = when (host.kind) {
            GitHostKind.GITHUB -> "commits/${enc(ref)}/check-runs"
            GitHostKind.GITEA -> "commits/${enc(ref)}/status"
            GitHostKind.GITLAB -> "repository/commits/${enc(ref)}/statuses"
            GitHostKind.BITBUCKET -> "commit/${enc(ref)}/statuses"
            GitHostKind.PLAIN -> error("a plain Git address has no builds")
        }
        return GitRequest("GET", "${repoBase(host)}/$path", headers(host, token), null)
    }

    /** What to send along when fetching [url]. The token goes to the host it is for and to nobody else. */
    fun download(host: GitHost, url: String, token: String): GitRequest {
        fun server(u: String) = runCatching { java.net.URI(u).let { "${it.scheme}://${it.host}:${it.port}".lowercase() } }.getOrNull()
        val own = url.startsWith("https://") && server(url) == server(repoBase(host))
        val file = mapOf("Accept" to "application/octet-stream")
        return GitRequest("GET", url, if (own && token.isNotBlank()) file + ("Authorization" to host.kind.authorization(token)) else file, null)
    }

    // ---- parsers ----

    /** All `.apk` assets across the repo's releases, newest-release-first as returned. */
    fun parseReleases(json: String): List<Build> {
        if (json.trimStart().startsWith("{")) return parseDownloads(json)
        val arr = JSONArray(json)
        val out = ArrayList<Build>()
        for (i in 0 until arr.length()) {
            val rel = arr.getJSONObject(i)
            val version = rel.optString("tag_name").ifEmpty { rel.optString("name") }
            val branch = rel.optString("target_commitish")
            val created = rel.optString("published_at").ifEmpty { rel.optString("created_at") }
            rel.optJSONObject("assets")?.optJSONArray("links")?.let { links ->
                // GitLab: a release carries links, each with a name and an address, and no size.
                for (j in 0 until links.length()) {
                    val l = links.getJSONObject(j)
                    val name = l.optString("name")
                    val url = l.optString("direct_asset_url").ifEmpty { l.optString("url") }
                    if (!name.endsWith(".apk", ignoreCase = true) && !url.endsWith(".apk", ignoreCase = true)) continue
                    out.add(Build("${l.opt("id") ?: "$version/$name"}", version.ifEmpty { name }, name, "", rel.optString("released_at").ifEmpty { created }, url, 0L, BuildSource.RELEASE_ASSET))
                }
            }
            val assets = rel.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                val name = a.optString("name")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                out.add(
                    Build(
                        id = a.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: "$version/$name",
                        version = version.ifEmpty { name },
                        name = name,
                        branch = branch,
                        createdAt = created,
                        // The address for browsers wants a browser's sign-in on a private repository; GitHub's own one takes the token.
                        downloadUrl = a.optString("url").takeIf { "/releases/assets/" in it } ?: a.optString("browser_download_url"),
                        sizeBytes = a.optLong("size"),
                        source = BuildSource.RELEASE_ASSET,
                    ),
                )
            }
        }
        return out
    }

    /** Bitbucket's downloads: a page of files with a name, a size and a self link that is the file. */
    private fun parseDownloads(json: String): List<Build> {
        val arr = JSONObject(json).optJSONArray("values") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("name").endsWith(".apk", ignoreCase = true) }.map { o ->
            val name = o.optString("name")
            Build(name, name.removeSuffix(".apk"), name, "", o.optString("created_on"), o.optJSONObject("links")?.optJSONObject("self")?.optString("href").orEmpty(), o.optLong("size"), BuildSource.RELEASE_ASSET)
        }
    }

    /** APK files on a dist-branch, from a contents-API directory listing (`GitContentsApi.listDir`). */
    fun parseDistBranchApks(contentsJson: String, branch: String): List<Build> {
        val arr = JSONArray(contentsJson)
        val out = ArrayList<Build>()
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            if (e.optString("type") != "file") continue
            val name = e.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            val sha = e.optString("sha")
            out.add(
                Build(
                    id = sha.ifEmpty { "$branch/$name" },
                    version = if (sha.length >= 7) sha.substring(0, 7) else branch,
                    name = name,
                    branch = branch,
                    createdAt = "",
                    downloadUrl = e.optString("download_url"),
                    sizeBytes = e.optLong("size"),
                    source = BuildSource.DIST_BRANCH,
                ),
            )
        }
        return out
    }

    /** Summarise a CI response into the build's test badge. Handles both host shapes. */
    fun parseChecks(json: String, kind: GitHostKind): ChecksSummary = when (kind) {
        GitHostKind.GITHUB -> parseGithubCheckRuns(json)
        GitHostKind.GITEA -> parseGiteaStatus(json)
        else -> when (val r = GitActionsApi.parseCombinedStatus(200, json)) {
            is GitApiResult.Ok -> GitActionsApi.ciState(null, r.value).let { summarise(it.passing, it.failing, it.pending) }
            is GitApiResult.Err -> ChecksSummary.NONE
        }
    }

    private fun parseGithubCheckRuns(json: String): ChecksSummary {
        val runs = JSONObject(json).optJSONArray("check_runs") ?: return ChecksSummary.NONE
        var passed = 0
        var failed = 0
        var pending = 0
        for (i in 0 until runs.length()) {
            val r = runs.getJSONObject(i)
            val status = r.optString("status") // queued / in_progress / completed
            val conclusion = r.optString("conclusion") // success / failure / ...
            when {
                status != "completed" -> pending++
                conclusion == "success" -> passed++
                conclusion in FAILED_CONCLUSIONS -> failed++
                else -> {} // neutral / skipped — not counted
            }
        }
        return summarise(passed, failed, pending)
    }

    private fun parseGiteaStatus(json: String): ChecksSummary {
        val obj = JSONObject(json)
        val total = obj.optJSONArray("statuses")?.length() ?: 0
        return when (obj.optString("state")) {
            "success" -> ChecksSummary(total, 0, 0, CheckConclusion.SUCCESS)
            "pending" -> ChecksSummary(0, 0, total, CheckConclusion.PENDING)
            "failure", "error" -> ChecksSummary(0, total, 0, CheckConclusion.FAILURE)
            else -> ChecksSummary.NONE
        }
    }

    private fun summarise(passed: Int, failed: Int, pending: Int): ChecksSummary {
        val conclusion = when {
            failed > 0 -> CheckConclusion.FAILURE
            pending > 0 -> CheckConclusion.PENDING
            passed > 0 -> CheckConclusion.SUCCESS
            else -> CheckConclusion.NONE
        }
        return ChecksSummary(passed, failed, pending, conclusion)
    }

    private val FAILED_CONCLUSIONS = setOf("failure", "timed_out", "cancelled", "action_required")

    private fun repoBase(host: GitHost) = GitPublishSupport.repoBase(host)

    private fun headers(host: GitHost, token: String): Map<String, String> = mapOf(
        "Authorization" to host.kind.authorization(token),
        "Accept" to host.kind.accept,
    )

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
