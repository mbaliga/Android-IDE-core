package dev.fonebrew.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

import dev.fonebrew.domain.builds.ArtifactDownloadException
import dev.fonebrew.domain.builds.ArtifactVerificationException
import dev.fonebrew.domain.builds.BuildArtifactActions
import dev.fonebrew.domain.builds.BuildArtifactRequest
import dev.fonebrew.domain.builds.BuildArtifactStore
import dev.fonebrew.domain.builds.StoredBuildArtifact
import dev.fonebrew.domain.builds.StoredBuildArtifacts
import dev.fonebrew.domain.git.GitHostKind

import dev.fonebrew.domain.builds.Build
import dev.fonebrew.domain.builds.BuildsApi
import dev.fonebrew.domain.builds.ChecksSummary
import dev.fonebrew.domain.builds.FileCiRunJournal
import dev.fonebrew.domain.execution.CiActionsExecutionProvider
import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.net.Trouble
import java.io.File

/**
 * Data-layer facade over [BuildsApi]: fetches app-distribution artefacts from the
 * user's connected Git host and returns parsed [Build] lists. Follows the same
 * pattern as [GitBackup] and [GitBrowse] — injects [GitTransport] + a token
 * provider, returns empty/null when no host is wired up, and talks ONLY to the
 * user's own host.
 *
 * Two APK sources are tried in priority order:
 *  1. Release assets (newest-first, as returned by the host).
 *  2. Files on the dist-branch (`apk-dist` by default) read via the contents API.
 *
 * Network is owner-verified — there is no host to call in CI.
 *
 * @param tokenProvider Returns the decrypted token for a host ID, or null if none is
 *   stored. In production, pass `hostStore::token`; in tests, pass a lambda directly —
 *   this avoids touching Android SharedPreferences in JVM tests.
 */
class BuildsRepo(
    private val transport: GitTransport,
    private val tokenProvider: (hostId: String) -> String?,
) {

    /**
     * Convenience constructor for production use: token lookup delegates to
     * [GitHostStore.token] (Keystore-backed, never logged).
     */
    constructor(transport: GitTransport, hostStore: GitHostStore) :
        this(transport, hostStore::token)

    /** Use the application's private files directory so reconnect survives process death. */
    fun ciExecutionProvider(host: GitHost, appFilesDir: File): CiActionsExecutionProvider? {
        val token = tokenProvider(host.id) ?: return null
        return CiActionsExecutionProvider(
            host, token, transport, journal = FileCiRunJournal(File(appFilesDir, "ci-runs")),
        )
    }

    /**
     * List all APK builds visible on [host] under the current token.
     *
     * Priority: **releases** (richer metadata) then **dist-branch** contents. Both
     * lists are appended so the caller sees everything in one call — they can group
     * by [dev.fonebrew.domain.builds.BuildSource] if needed.
     *
     * Returns an empty list (not an error) when no token is stored for this host.
     */
    suspend fun listBuilds(host: GitHost): List<Build> = look(host).first

    /** The same, with why nothing could be seen, in words to show; null when the host answered. */
    suspend fun look(host: GitHost): Pair<List<Build>, String?> {
        val token = tokenProvider(host.id) ?: return emptyList<Build>() to "${host.displayName} needs a token. Add one in Settings, Dev."

        val out = ArrayList<Build>()

        // 1. Release assets
        val relR = try { transport.execute(BuildsApi.listReleases(host, token)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return emptyList<Build>() to Trouble.of(e, "${host.displayName} couldn't be reached. Try again.") }
        // A plain 404 is a repository with no releases on some hosts, and one this token can't see on others.
        val why = if (relR.code in 200..299 || relR.code == 404) null else Trouble.answered(host.displayName, relR.code, Trouble.reasonIn(relR.body))
        if (relR.code in 200..299) {
            runCatching { BuildsApi.parseReleases(relR.body) }.getOrNull()?.let { out += it }
        }

        // 2. Dist-branch contents (the `apk-dist` pattern)
        val distBranch = DIST_BRANCH
        val distHost = host.copy(branch = distBranch)
        val dirR = runCatching { transport.execute(GitContentsApi.listDir(distHost, "", token)) }.getOrNull()
        if (dirR != null && dirR.code in 200..299) {
            runCatching { BuildsApi.parseDistBranchApks(dirR.body, distBranch) }.getOrNull()?.let { out += it }
        }

        return out to why.takeIf { out.isEmpty() }
    }

    /**
     * Fetch the CI test verdict for a [build]'s branch ref. Returns [ChecksSummary.NONE]
     * on any error or when no host token is available — callers treat NONE as "no badge".
     */
    suspend fun checks(host: GitHost, build: Build): ChecksSummary {
        val token = tokenProvider(host.id) ?: return ChecksSummary.NONE
        val ref = build.branch.ifBlank { host.branch }
        val r = runCatching { transport.execute(BuildsApi.checks(host, ref, token)) }.getOrNull()
            ?: return ChecksSummary.NONE
        if (r.code !in 200..299) return ChecksSummary.NONE
        return runCatching { BuildsApi.parseChecks(r.body, host.kind) }.getOrDefault(ChecksSummary.NONE)
    }

    /**
     * Returns the download URL for a [build]'s APK asset, or null if the build has
     * no usable URL. The URL is always on the user's own host — not a third-party CDN.
     */
    fun findApkUrl(build: Build): String? = build.downloadUrl.takeIf { it.isNotBlank() }

    /** What fetching [url] needs, as [BuildsApi.download] has it. */
    fun headersFor(host: GitHost, url: String): Map<String, String> = BuildsApi.download(host, url, tokenProvider(host.id).orEmpty()).headers

    /** Revalidate the exact Actions run and keep verified bytes in internal app storage. */
    suspend fun retrieveArtifact(
        context: Context,
        host: GitHost,
        request: BuildArtifactRequest,
    ): StoredBuildArtifacts = retrieveArtifact(context.filesDir, host, request, ARTIFACT_HTTP)

    internal suspend fun retrieveArtifact(
        appFilesDir: java.io.File,
        host: GitHost,
        request: BuildArtifactRequest,
        client: OkHttpClient,
    ): StoredBuildArtifacts = withContext(Dispatchers.IO) {
        require(host.kind == GitHostKind.GITHUB) { "Verified Actions artifacts require a GitHub host" }
        require(request.repository.equals("${host.owner}/${host.repo}", ignoreCase = true))
        val token = tokenProvider(host.id)
            ?: throw ArtifactDownloadException(401, "GitHub credentials are required for artifact retrieval")
        val run = transport.execute(BuildArtifactActions.run(host, token, request.runId))
        BuildArtifactActions.checkStatus(run.code)
        BuildArtifactActions.requireSuccessfulRun(run.body, request)
        val artifacts = transport.execute(BuildArtifactActions.list(host, token, request.runId))
        BuildArtifactActions.checkStatus(artifacts.code)
        val archive = BuildArtifactActions.archive(artifacts.body, request)

        val download = BuildArtifactActions.download(host, token, request.artifactId)
        val http = Request.Builder().url(download.url).apply {
            download.headers.forEach { (name, value) -> header(name, value) }
        }.build()
        val scope = currentCoroutineContext()
        client.newCall(http).execute().use { response ->
            BuildArtifactActions.checkStatus(response.code)
            val body = response.body ?: throw ArtifactVerificationException("Artifact response was empty")
            body.byteStream().use { bytes ->
                BuildArtifactStore(appFilesDir.resolve("build-artifacts")).receive(
                    request, bytes, archive.size, archive.sha256, scope::ensureActive,
                )
            }
        }
    }

    /**
     * I09: the retrieval request for a self-build run this phone dispatched ([record] comes from the durable
     * journal). Fetches only the run's artifact list; [retrieveArtifact] then revalidates the whole run.
     */
    suspend fun selfBuildRequest(host: GitHost, record: dev.fonebrew.domain.builds.CiRunRecord): BuildArtifactRequest =
        withContext(Dispatchers.IO) {
            require(host.kind == GitHostKind.GITHUB && record.hostId == host.id) { "This run belongs to a different host" }
            val token = tokenProvider(host.id)
                ?: throw ArtifactDownloadException(401, "GitHub credentials are required for artifact retrieval")
            val runId = record.runId ?: throw ArtifactVerificationException("This run has no confirmed run ID yet; nothing can be fetched")
            val listed = transport.execute(BuildArtifactActions.list(host, token, runId))
            BuildArtifactActions.checkStatus(listed.code)
            dev.fonebrew.domain.builds.SelfBuild.artifactRequest(record, listed.body)
        }

    /** Every CI run this phone dispatched and journaled, newest first. */
    fun journaledRuns(appFilesDir: File): List<dev.fonebrew.domain.builds.CiRunRecord> =
        FileCiRunJournal(File(appFilesDir, "ci-runs")).records()

    /** Launch the system picker with this intent and pass its selected URI to [exportArtifact]. */
    fun artifactExportIntent(artifact: StoredBuildArtifact): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = artifact.entry.type.mimeType
            putExtra(Intent.EXTRA_TITLE, artifact.entry.name)
        }

    suspend fun exportArtifact(context: Context, artifact: StoredBuildArtifact, destination: Uri) {
        withContext(Dispatchers.IO) {
            val scope = currentCoroutineContext()
            artifact.exportTo(
                openOutput = {
                    context.contentResolver.openOutputStream(destination, "wt")
                        ?: throw IOException("Could not open the selected destination")
                },
                checkCancelled = scope::ensureActive,
            )
        }
    }

    private companion object {
        val ARTIFACT_HTTP = OkHttpClient.Builder().followSslRedirects(false).build()

        /** Branch name used for the dist-branch pattern (`apk-dist` in this repo). */
        const val DIST_BRANCH = "apk-dist"
    }
}
