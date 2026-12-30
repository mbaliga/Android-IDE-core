// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import dev.fonebrew.data.dao.NodeSyncDao
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.RepoMirror
import dev.fonebrew.domain.git.remoteUrl
import dev.fonebrew.domain.gitcore.FileSystemPort
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.sync.NodePages
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The newest version of each connected repository, kept in the app's own cache so any Git server can
 * be read and written without a web API ([RepoMirror]). [clientFor] signs in with that host's own
 * token and nothing else's.
 */
class GitMirrors(
    private val root: File,
    private val fs: FileSystemPort = JvmFileSystem(),
    private val clientFor: (GitHost, token: String) -> GitClient,
) {
    private val made = ConcurrentHashMap<String, Pair<List<String>, RepoMirror>>()

    fun of(host: GitHost, token: String): RepoMirror {
        // A new address, branch, name or token is a new mirror object over the same folder.
        val what = listOf(host.remoteUrl, host.branch, host.owner, host.authorName, host.authorEmail, token)
        return made.compute(host.id) { _, had ->
            had?.takeIf { it.first == what } ?: (what to RepoMirror(
                fs, File(root, host.id).path, clientFor(host, token), host.remoteUrl, host.branch,
                Identity(host.authorName.ifBlank { "Fonebrew" }, host.authorEmail.ifBlank { "fonebrew@localhost" }),
            ))
        }!!.second
    }

    /** Asks the server what is there, which is also how a token or an address is tried. */
    suspend fun look(host: GitHost, token: String): dev.fonebrew.domain.gitcore.client.RemoteListing = clientFor(host, token).lsRemote(host.remoteUrl)

    /** Forgets a host that was taken out, and its copy with it. */
    suspend fun remove(hostId: String) {
        made.remove(hostId)?.second?.clear() ?: dev.fonebrew.domain.workspace.files.Trash.gone(File(root, hostId))
    }
}

/** The message table a page at a time, as [NodePages] wants it. */
class RoomNodePages(private val dao: NodeSyncDao, private val repository: MessageTreeRepository) : NodePages {
    override suspend fun ids(): Set<String> = dao.ids().toHashSet()

    override suspend fun page(after: NodePages.Cursor?, limit: Int): List<MessageNode> =
        dao.after(after?.createdAt ?: Long.MIN_VALUE, after?.id.orEmpty(), limit).map { it.toDomain() }

    override suspend fun insert(nodes: List<MessageNode>) = repository.insertAll(nodes)
}
