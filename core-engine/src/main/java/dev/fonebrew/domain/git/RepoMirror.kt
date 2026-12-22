// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.git

import dev.fonebrew.domain.gitcore.Commit
import dev.fonebrew.domain.gitcore.FileMode
import dev.fonebrew.domain.gitcore.FileSystemPort
import dev.fonebrew.domain.gitcore.GitErrorKind
import dev.fonebrew.domain.gitcore.GitException
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.ObjectId
import dev.fonebrew.domain.gitcore.ObjectType
import dev.fonebrew.domain.gitcore.Repository
import dev.fonebrew.domain.gitcore.Tree
import dev.fonebrew.domain.gitcore.TreeEntry
import dev.fonebrew.domain.gitcore.client.FetchOptions
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure
import dev.fonebrew.domain.gitcore.client.PushSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One branch of one repository, read and written with Git alone, so it works on any server that
 * speaks Git: GitLab, Bitbucket, your own machine over SSH. It keeps the newest version of that
 * branch in [dir] (no older history and no working files), and is only a cache: [clear] loses nothing.
 *
 * Changes are made by writing Git objects and pushing them. Nothing is ever forced; when someone
 * else pushed first, [commit] says so and the caller decides.
 */
class RepoMirror(
    private val fs: FileSystemPort,
    private val dir: String,
    private val client: GitClient,
    private val url: String,
    private val branch: String,
    private val author: Identity,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    data class Entry(val name: String, val path: String, val isDir: Boolean, val size: Long?)

    private val lock = Mutex()

    /** Brings the copy up to date. Asks the server where the branch is first, and stops there when nothing moved. */
    suspend fun refresh(): Unit = lock.withLock { refreshLocked(retry = true) }

    /** Only makes sure there is a copy. What was read stays what is read until the next [refresh]. */
    suspend fun ready(): Unit = lock.withLock { if (!withContext(io) { isOurs() }) refreshLocked(retry = true) }

    private suspend fun refreshLocked(retry: Boolean) {
        try {
            val tip = client.lsRemote(url).refs.firstOrNull { it.name == "refs/heads/$branch" }?.id
            withContext(io) { if (!isOurs()) create() }
            if (tip == null) {
                // An empty repository, or one without this branch yet: the first commit makes it.
                withContext(io) { open { r -> if (r.refs.read(TRACKING + branch) != null) r.refs.delete(TRACKING + branch) } }
                return
            }
            if (withContext(io) { open { it.refs.resolve(TRACKING + branch) == tip && it.db.has(tip) } }) return
            client.fetch(dir, options = FetchOptions(depth = 1, allTags = false))
        } catch (e: Exception) {
            // Android may clear part of a cache folder at any time. Start it again, once.
            if (!retry || !damaged(e)) throw e
            withContext(io) { fs.deleteRecursively(dir) }
            refreshLocked(retry = false)
        }
    }

    private fun damaged(e: Exception): Boolean = when (e) {
        is GitException -> true
        is GitClientException -> e.failure is GitFailure.LocalRepository || e.failure is GitFailure.Integrity
        else -> false
    }

    private fun isOurs(): Boolean = fs.stat("$dir/HEAD") != null && try {
        open { r -> r.config.getAll("remote", "origin", "url").firstOrNull() == url && r.config.getAll("remote", "origin", "fetch").firstOrNull() == spec }
    } catch (_: GitException) { false }

    private val spec get() = "+refs/heads/$branch:$TRACKING$branch"

    private fun create() {
        if (fs.stat(dir) != null) fs.deleteRecursively(dir)
        fs.mkdirs(dir)
        Repository.init(fs, dir, bare = true, initialBranch = branch, clock = clock).use { r ->
            r.config.set("remote", "origin", "url", url)
            r.config.set("remote", "origin", "fetch", spec)
            r.saveConfig()
        }
    }

    private fun <T> open(body: (Repository) -> T): T = Repository.open(fs, dir, clock = clock).use(body)

    private fun Repository.tip(): ObjectId? = refs.resolve(TRACKING + branch)

    private fun Repository.at(path: String): TreeEntry? {
        var tree = db.readCommit(tip() ?: return null).tree
        val parts = parts(path)
        parts.forEachIndexed { i, p ->
            val e = db.readTree(tree).find(p) ?: return null
            if (i == parts.lastIndex) return e
            if (!e.isTree) return null
            tree = e.id
        }
        return null
    }

    private fun Repository.folder(path: String): Tree? {
        val commit = tip() ?: return null
        if (parts(path).isEmpty()) return db.readTree(db.readCommit(commit).tree)
        return at(path)?.takeIf { it.isTree }?.let { db.readTree(it.id) }
    }

    /** What is in a folder ("" is the top), or null when there is no such folder. */
    suspend fun list(path: String): List<Entry>? = lock.withLock {
        withContext(io) {
            open { r ->
                val at = parts(path).joinToString("/")
                r.folder(path)?.entries?.filterNot { FileMode.isGitlink(it.mode) }?.map { e ->
                    Entry(e.name, if (at.isEmpty()) e.name else "$at/${e.name}", e.isTree, if (e.isTree) null else r.db.peek(e.id)?.second)
                }
            }
        }
    }

    /** The names in a folder, without looking at a single file. Empty when there is no such folder. */
    suspend fun names(path: String): List<String> = lock.withLock { withContext(io) { open { r -> r.folder(path)?.entries?.map { it.name }.orEmpty() } } }

    /** A file's bytes, or null when it isn't there. Refuses one over [maxBytes] rather than holding it. */
    suspend fun read(path: String, maxBytes: Long = MAX_FILE): ByteArray? = lock.withLock {
        withContext(io) { open { r -> r.at(path)?.takeIf { FileMode.isFile(it.mode) }?.let { r.blob(it.id, maxBytes) } } }
    }

    /** Several files of one folder, one at a time, opening the copy once. */
    suspend fun readEach(folder: String, names: List<String>, each: (name: String, bytes: ByteArray?) -> Unit): Unit = lock.withLock {
        withContext(io) {
            open { r ->
                val byName = HashMap<String, ObjectId>()
                val wanted = names.toHashSet()
                r.folder(folder)?.entries?.forEach { if (it.name in wanted && FileMode.isFile(it.mode)) byName[it.name] = it.id }
                for (n in names) each(n, byName[n]?.let { id -> try { r.blob(id, MAX_FILE) } catch (_: GitException) { null } })
            }
        }
    }

    private fun Repository.blob(id: ObjectId, maxBytes: Long): ByteArray {
        val size = db.peek(id)?.second ?: throw GitException(GitErrorKind.NOT_FOUND, "a file is missing from this copy")
        if (size > maxBytes) throw GitException(GitErrorKind.LIMIT_EXCEEDED, "that file is too large to open here")
        return (db.require(id) as? dev.fonebrew.domain.gitcore.Blob)?.data ?: throw GitException(GitErrorKind.MALFORMED, "not a file")
    }

    /**
     * One commit with [files] on top of the branch as last seen (null content takes a file out), pushed
     * to [toBranch]. Returns its id, or null when the files already read that way. Refused by the server
     * or overtaken by someone else's push, it throws and the branch there is as it was.
     */
    suspend fun commit(files: Map<String, ByteArray?>, message: String, toBranch: String = branch): String? = lock.withLock {
        val id = withContext(io) {
            open { r ->
                val parent = r.tip()
                val base = parent?.let { r.db.readCommit(it).tree }
                val tree = r.write(base, files.mapKeys { parts(it.key) }.also { m -> require(m.keys.none { it.isEmpty() }) { "a file needs a name" } }) ?: r.db.write(Tree(emptyList()))
                if (tree == base) return@open null
                val who = r.signature(r.identity(author))
                val text = if (message.endsWith("\n")) message else message + "\n"
                val c = r.db.write(Commit(tree, listOfNotNull(parent), who, who, text))
                r.refs.update("refs/heads/$toBranch", c)
                c
            }
        } ?: return@withLock null
        client.push(dir, specs = listOf(PushSpec.branch(toBranch))).requireOk()
        id.hex
    }

    /** The tree that is [base] with [files] changed under it; null when nothing is left in it. */
    private fun Repository.write(base: ObjectId?, files: Map<List<String>, ByteArray?>): ObjectId? {
        val entries = LinkedHashMap<String, TreeEntry>()
        base?.let { b -> db.readTree(b).entries.forEach { entries[it.name] = it } }
        for ((name, inside) in files.entries.groupBy { it.key.first() }) {
            val leaf = inside.firstOrNull { it.key.size == 1 }
            if (leaf != null) {
                require(inside.size == 1) { "$name is both a file and a folder" }
                val bytes = leaf.value
                if (bytes == null) entries.remove(name) else {
                    val mode = entries[name]?.mode?.takeIf { FileMode.isFile(it) } ?: FileMode.REGULAR
                    entries[name] = TreeEntry(mode, name, db.write(ObjectType.BLOB, bytes))
                }
            } else {
                val sub = write(entries[name]?.takeIf { it.isTree }?.id, inside.associate { it.key.drop(1) to it.value })
                if (sub == null) entries.remove(name) else entries[name] = TreeEntry(FileMode.TREE, name, sub)
            }
        }
        return if (entries.isEmpty()) null else db.write(Tree(entries.values.toList()))
    }

    /** Lets the space go. The next [refresh] fetches the newest version again. */
    suspend fun clear(): Unit = lock.withLock { withContext(io) { if (fs.stat(dir) != null) fs.deleteRecursively(dir) } }

    companion object {
        private const val TRACKING = "refs/remotes/origin/"
        const val MAX_FILE = 8L * 1024 * 1024

        /** A path in pieces, refusing the ones that would mean something to Git or leave the repository. */
        internal fun parts(path: String): List<String> = path.trim('/').split('/').filter { it.isNotEmpty() && it != "." }.onEach {
            require(it != ".." && !it.equals(".git", ignoreCase = true) && '\u0000' !in it) { "that is not a path inside the repository" }
        }
    }
}
