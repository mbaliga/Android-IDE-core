// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.sync

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.git.RepoMirror
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure

/** The phone's own history, a page at a time. */
interface NodePages {
    suspend fun ids(): Set<String>

    /** Up to [limit] messages after [after] (null: from the start), oldest first. */
    suspend fun page(after: Cursor?, limit: Int): List<MessageNode>

    /** All of them or none, a parent before its children. */
    suspend fun insert(nodes: List<MessageNode>)

    data class Cursor(val createdAt: Long, val id: String)
}

/**
 * Chats to and from a Git repository, one page at a time. A page is one commit and one push, so
 * stopping halfway loses nothing: the next run looks at which files are there and carries on. Nothing
 * is ever changed or taken out on either side, and the whole history is never held at once, only ids.
 */
class TreeSync(
    private val mirror: RepoMirror,
    private val pages: NodePages,
    private val pageSize: Int = PAGE,
) {
    data class Sent(val sent: Int, val alreadyThere: Int)
    data class Received(val added: Int, val alreadyHad: Int, val missingParent: Int, val unreadable: Int)

    suspend fun send(onProgress: (done: Int) -> Unit = {}): Sent {
        mirror.refresh()
        var there = there()
        val needsManifest = mirror.read(TreeArchive.MANIFEST_PATH) == null
        var after: NodePages.Cursor? = null
        var sent = 0
        var skipped = 0
        var first = true
        while (true) {
            val page = pages.page(after, pageSize)
            if (page.isEmpty()) break
            after = page.last().let { NodePages.Cursor(it.createdAt, it.id) }
            var missing = page.filter { "${it.id}.json" !in there }
            if (missing.isNotEmpty()) {
                val extra = if (first && needsManifest) mapOf(TreeArchive.MANIFEST_PATH to TreeArchive.manifest().toByteArray()) else emptyMap()
                try {
                    push(missing, extra)
                } catch (e: GitClientException) {
                    if (e.failure !is GitFailure.NonFastForward) throw e
                    // Another phone pushed meanwhile. Files here are only ever added, so take its version and add ours.
                    mirror.refresh()
                    there = there()
                    missing = missing.filter { "${it.id}.json" !in there }
                    if (missing.isNotEmpty()) push(missing, extra)
                }
                first = false
            }
            sent += missing.size
            skipped += page.size - missing.size
            onProgress(sent + skipped)
        }
        // Every new file was also written here on its own. A long first upload leaves thousands of them.
        if (sent > pageSize * 4) mirror.clear()
        return Sent(sent, skipped)
    }

    private suspend fun there(): Set<String> = mirror.names(TreeArchive.NODES_DIR_PATH).toHashSet()

    private suspend fun push(nodes: List<MessageNode>, extra: Map<String, ByteArray>) {
        val files = nodes.associate { n -> TreeArchive.nodeFile(n).let { (name, text) -> "${TreeArchive.NODES_DIR_PATH}/$name" to text.toByteArray() } }
        mirror.commit(extra + files, if (nodes.size == 1) "Add 1 message" else "Add ${nodes.size} messages")
    }

    /** Adds what isn't here. Older copies kept their files under `aarso/`; both places are read. */
    suspend fun receive(onProgress: (done: Int, of: Int) -> Unit = { _, _ -> }): Received {
        mirror.refresh()
        val here = pages.ids()
        val parents = LinkedHashMap<String, String?>()
        val where = HashMap<String, Pair<String, String>>()
        var had = 0
        var unreadable = 0
        for (folder in listOf(TreeArchive.NODES_DIR_PATH, TreeArchive.LEGACY_NODES_DIR_PATH)) {
            val names = mirror.names(folder).filter { it.endsWith(".json") }
            val (known, new) = names.partition { it.removeSuffix(".json") in here }
            had += known.size
            for (some in new.chunked(pageSize)) mirror.readEach(folder, some) { name, bytes ->
                val node = bytes?.let { TreeArchive.readNode(String(it, Charsets.UTF_8)) }
                when {
                    node == null -> unreadable++
                    node.id in here -> had++
                    node.id !in parents -> { parents[node.id] = node.parentId; where[node.id] = folder to name }
                }
            }
        }
        val order = TreeBackup.order(parents, here)
        var added = 0
        for (ids in order.chunked(pageSize)) {
            val found = HashMap<String, MessageNode>()
            for ((folder, of) in ids.groupBy { where.getValue(it).first }) {
                mirror.readEach(folder, of.map { where.getValue(it).second }) { _, bytes ->
                    bytes?.let { TreeArchive.readNode(String(it, Charsets.UTF_8)) }?.let { found[it.id] = it }
                }
            }
            pages.insert(ids.map { found.getValue(it) })
            added += ids.size
            onProgress(added, order.size)
        }
        return Received(added, had, parents.size - order.size, unreadable)
    }

    companion object { const val PAGE = 500 }
}

/** What a sync came to, in a sentence. */
object GitSyncWords {
    fun sent(s: TreeSync.Sent, loops: Int): String = "Saved. " + listOfNotNull(
        if (s.sent == 0) "No new messages" else count(s.sent, "new message"),
        "${s.alreadyThere} already there".takeIf { s.alreadyThere > 0 },
        count(loops, "loop").takeIf { loops > 0 },
    ).joinToString(", ") + "."

    fun received(r: TreeSync.Received, loops: Int): String = "Done. " + listOfNotNull(
        if (r.added == 0) "Nothing new" else count(r.added, "new message"),
        count(loops, "new loop").takeIf { loops > 0 },
        "${r.alreadyHad} you already had".takeIf { r.alreadyHad > 0 },
    ).joinToString(", ") + "." +
        (if (r.missingParent > 0) " ${count(r.missingParent, "message")} left out, because what they answer isn't there yet." else "") +
        (if (r.unreadable > 0) " ${count(r.unreadable, "file")} couldn't be read." else "")

    fun stopped(e: Throwable): String = "It stopped. " + (e.message?.trim()?.trimEnd('.')?.takeIf { it.isNotBlank() } ?: "Something went wrong") + ". Try again to carry on from there."

    private fun count(n: Int, what: String) = "$n $what" + if (n == 1) "" else "s"
}
