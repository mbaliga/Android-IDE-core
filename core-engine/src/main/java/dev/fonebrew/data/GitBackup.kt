package dev.fonebrew.data

import dev.fonebrew.domain.backup.ChatRepoReaders
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.sync.NodePages
import dev.fonebrew.domain.sync.TreeSync

/**
 * Tree-sovereignty (docs/design/tree-sovereignty.md): the append-only message tree in a Git
 * repository the user owns, as open node files, sent and brought back with Git itself so it works
 * with any server ([TreeSync]). Nothing is changed or taken out on either side.
 *
 * Talks ONLY to the user's host. Secrets are never written (keys live in the
 * Keystore, never in the tree). Proven against a real Git server in TreeSyncTest; a person's own
 * account on GitHub, GitLab and the rest is owner-verified.
 */
class GitBackup(
    private val pages: NodePages,
    private val mirrors: GitMirrors,
    private val readers: ChatRepoReaders,
) {
    /**
     * Sends nothing until it is known who can read the repository and the person has said yes to that, whoever calls:
     * [byItself] is a send that nobody is there for.
     */
    suspend fun backUp(host: GitHost, token: String, byItself: Boolean = false, onProgress: (done: Int) -> Unit = {}): Result<TreeSync.Sent> =
        kept {
            readers.refusal(host, token, byItself)?.let { throw IllegalStateException(it) }
            TreeSync(mirrors.of(host, token), pages).send(onProgress)
        }

    suspend fun pull(host: GitHost, token: String, onProgress: (done: Int, of: Int) -> Unit = { _, _ -> }): Result<TreeSync.Received> =
        kept { TreeSync(mirrors.of(host, token), pages).receive(onProgress) }
}

/** runCatching that lets a stop through. */
internal suspend fun <T> kept(body: suspend () -> T): Result<T> = try {
    Result.success(body())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
