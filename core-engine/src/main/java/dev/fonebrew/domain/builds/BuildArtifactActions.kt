package dev.fonebrew.domain.builds

import dev.fonebrew.domain.cloud.words
import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitHostKind
import dev.fonebrew.domain.git.GitRequest
import dev.fonebrew.domain.net.Trouble
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

class ArtifactDownloadException(val httpStatus: Int, message: String) : IOException(message)

internal object BuildArtifactActions {
    data class Archive(val size: Long, val sha256: String?)

    fun run(host: GitHost, token: String, runId: Long): GitRequest =
        get(host, token, "runs/$runId")

    fun list(host: GitHost, token: String, runId: Long): GitRequest =
        get(host, token, "runs/$runId/artifacts?per_page=100")

    fun download(host: GitHost, token: String, artifactId: Long): GitRequest =
        get(host, token, "artifacts/$artifactId/zip")

    fun requireSuccessfulRun(body: String, request: BuildArtifactRequest) {
        val run = json(body)
        val expectedWorkflowPath = ".github/workflows/${request.workflow}"
        if (run.optLong("id") != request.runId || run.optLong("workflow_id") != request.workflowId ||
            run.words("path").substringBefore('@') != expectedWorkflowPath ||
            run.optJSONObject("actor")?.optLong("id") != request.actorId ||
            run.optJSONObject("repository")?.words("full_name")
                ?.equals(request.repository, ignoreCase = true) != true ||
            run.words("head_branch") != request.ref || run.words("head_sha") != request.dispatchHeadSha ||
            run.words("display_title") != "Fonebrew ${request.nonce} ${request.sourceSha}" ||
            run.words("event") != "workflow_dispatch" || run.optInt("run_attempt") != 1 ||
            run.words("status") != "completed" || run.words("conclusion") != "success"
        ) throw ArtifactVerificationException("No successful CI run matched the requested artifact")
    }

    fun archive(body: String, request: BuildArtifactRequest): Archive {
        val values = json(body).optJSONArray("artifacts")
            ?: throw ArtifactVerificationException("No artifacts were returned for this CI run")
        val matches = (0 until values.length()).mapNotNull(values::optJSONObject)
            .filter { it.optLong("id") == request.artifactId }
        val artifact = matches.singleOrNull() ?: throw ArtifactVerificationException("Artifact is missing or ambiguous")
        val owner = artifact.optJSONObject("workflow_run")?.optLong("id")
        if (owner != null && owner != request.runId) throw ArtifactVerificationException("Artifact belongs to a different run")
        if (artifact.optBoolean("expired", true)) throw ArtifactDownloadException(410, "That build isn't there any more. GitHub keeps them for a while only. Run it again.")
        val size = artifact.optLong("size_in_bytes")
        if (size !in 1..MAX_ARTIFACT_ARCHIVE) throw ArtifactVerificationException("Invalid artifact archive size")
        val digest = artifact.words("digest").takeUnless { it.isBlank() || it == "null" }?.let {
            val value = it.removePrefix("sha256:")
            if (value == it || !SHA256.matches(value)) throw ArtifactVerificationException("Invalid host archive digest")
            value
        }
        return Archive(size, digest)
    }

    fun checkStatus(code: Int) {
        if (code == 200) return
        val reason = when (code) {
            401, 403 -> "GitHub doesn't let this token fetch builds ($code). Check the token in Settings, Dev."
            404, 410 -> "That build isn't there any more ($code). GitHub keeps them for a while only. Run it again."
            429 -> "GitHub says that is too much for now ($code). Wait a little and try again."
            else -> dev.fonebrew.domain.net.Trouble.answered("GitHub", code)
        }
        throw ArtifactDownloadException(code, reason)
    }

    private fun json(body: String): JSONObject = try {
        JSONObject(body)
    } catch (_: JSONException) {
        throw ArtifactVerificationException("Invalid Actions artifact metadata")
    }

    private fun get(host: GitHost, token: String, path: String): GitRequest {
        require(host.kind == GitHostKind.GITHUB)
        return GitRequest(
            "GET", "${GitContentsApi.apiBase(host)}/repos/${host.owner}/${host.repo}/actions/$path",
            mapOf("Authorization" to "Bearer $token", "Accept" to "application/vnd.github+json"), null,
        )
    }
}
