package dev.fonebrew.data

import dev.fonebrew.domain.agent.AgentRepo
import dev.fonebrew.domain.agent.RepoEntry
import dev.fonebrew.domain.agent.RepoOutcome
import dev.fonebrew.domain.cloud.words
import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.net.Trouble
import org.json.JSONArray

/**
 * The agent's read-only view of the user's own repo over the Contents API (the host the user
 * picked, at its branch). Reads only; the token is used for request headers and never appears in
 * an error string. Network behaviour is owner-verified; JVM tests drive it with a fake transport.
 */
class AgentContentsRepo(
    private val transport: GitTransport,
    private val host: GitHost,
    private val token: String,
) : AgentRepo {

    override suspend fun list(path: String): RepoOutcome<List<RepoEntry>> = try {
        val r = transport.execute(GitContentsApi.listDir(host, path, token))
        when {
            r.code == 404 -> RepoOutcome.Missing
            r.code !in 200..299 -> RepoOutcome.Failed(Trouble.answered(host.displayName, r.code))
            !r.body.trimStart().startsWith("[") -> RepoOutcome.Failed("That isn't a folder.")
            else -> {
                val arr = JSONArray(r.body)
                RepoOutcome.Ok((0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
                    RepoEntry(
                        name = o.words("name"), path = o.words("path"),
                        isDir = o.words("type") == "dir",
                        size = if (o.has("size")) o.optLong("size") else null,
                    )
                }.filter { it.name.isNotEmpty() && it.path.isNotEmpty() })
            }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        RepoOutcome.Failed(Trouble.of(e, "It couldn't be read."))
    }

    override suspend fun read(path: String): RepoOutcome<String> = try {
        val r = transport.execute(GitContentsApi.getFile(host, path, token))
        when {
            r.code == 404 -> RepoOutcome.Missing
            r.code !in 200..299 -> RepoOutcome.Failed(Trouble.answered(host.displayName, r.code))
            else -> decodeContentsBody(r.body)?.let { RepoOutcome.Ok(it) }
                ?: RepoOutcome.Failed("That isn't a file that can be read. It may be a folder, a link, too large, or not text in UTF-8.")
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        RepoOutcome.Failed(Trouble.of(e, "It couldn't be read."))
    }
}

/**
 * The same view where files come by Git ([dev.fonebrew.domain.git.GitHostKind.usesGitForFiles]). The
 * branch is fetched once, before the first look, and stays as it was for the whole run.
 */
class AgentMirrorRepo(private val mirror: dev.fonebrew.domain.git.RepoMirror) : AgentRepo {
    private val fetched = kotlinx.coroutines.sync.Mutex()
    private var fresh = false

    private suspend fun <T> look(body: suspend () -> T?): RepoOutcome<T> = try {
        fetched.lock()
        try { if (!fresh) { mirror.refresh(); fresh = true } } finally { fetched.unlock() }
        body()?.let { RepoOutcome.Ok(it) } ?: RepoOutcome.Missing
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        RepoOutcome.Failed(Trouble.of(e, "It couldn't be read."))
    }

    override suspend fun list(path: String): RepoOutcome<List<RepoEntry>> =
        look { mirror.list(path)?.map { RepoEntry(name = it.name, path = it.path, isDir = it.isDir, size = it.size) } }

    override suspend fun read(path: String): RepoOutcome<String> = when (val r = look { mirror.read(path) }) {
        is RepoOutcome.Ok -> exactText(r.value)?.let { RepoOutcome.Ok(it) } ?: RepoOutcome.Failed("That file isn't text in UTF-8, so it can't be read here.")
        is RepoOutcome.Missing -> r
        is RepoOutcome.Failed -> r
    }
}

/** The right view of [host] for the agent. */
internal fun agentRepoFor(transport: GitTransport, mirrors: GitMirrors?, host: GitHost, token: String): AgentRepo =
    if (host.kind.usesGitForFiles) AgentMirrorRepo((mirrors ?: error("Git isn't set up here.")).of(host, token)) else AgentContentsRepo(transport, host, token)
