package dev.fonebrew.domain.sync

import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.git.GitRequest
import dev.fonebrew.domain.loop.Loop
import org.json.JSONArray

/**
 * Syncs loop **definitions** to the user's own Git host as standard BPMN 2.0 files (P6,
 * docs/build-plan.md; complements `GitBackup`/`TreeArchive`, which already sync the message
 * tree). Sovereignty: a loop is an open `.bpmn` you own and can edit in any BPMN tool — Fonebrew
 * is just one lens over it. Pure request builders over [GitContentsApi] (like `BuildsApi`); the
 * transport + token live in the data layer (owner-verified — no host in CI). JVM-tested.
 */
object LoopSync {

    /** Loops live together under one directory so they read as a folder of `.bpmn` files. */
    const val LOOPS_DIR = "loops"

    /** What is to be done with a loop that is here and there. */
    enum class Move { NOTHING, SEND, TAKE, BOTH }

    /**
     * [here] and [there] are fingerprints of the two, [last] what they were when they last agreed. Without a [last]
     * nobody can say which is newer, so both stay, unless ours is [asItCame] with the app and so holds nobody's work.
     */
    fun move(here: String, there: String, last: Pair<String, String>?, asItCame: Boolean = false): Move = when {
        here == there -> Move.NOTHING
        last == null -> if (asItCame) Move.TAKE else Move.BOTH
        here == last.first && there == last.second -> Move.NOTHING
        there == last.second -> Move.SEND
        here == last.first -> Move.TAKE
        else -> Move.BOTH
    }

    /**
     * A loop as it is kept here once it has come from there: over [mine], or new under [id]. It counts as changed [now]. That is
     * what puts it at the top of the list, and what has the search read it again.
     */
    fun arrived(mine: Loop?, id: String, name: String, xml: String, now: Long): Loop =
        (mine ?: Loop(id = id, name = name, createdAt = now)).copy(name = name, bpmnXml = xml, updatedAt = now)

    /** The conventional path for a loop's BPMN file. */
    fun pathFor(loopId: String): String = "$LOOPS_DIR/$loopId.bpmn"

    /** The loop id encoded in a `loops/<id>.bpmn` path, or null if it isn't one. */
    fun idForPath(path: String): String? {
        val name = path.substringAfterLast('/')
        if (!path.startsWith("$LOOPS_DIR/") || !name.endsWith(".bpmn")) return null
        return name.removeSuffix(".bpmn")
    }

    /**
     * Push (create or update) [loop]'s BPMN to the host. Requires the loop to carry serialised
     * BPMN ([Loop.bpmnXml]); [sha] is the existing file's blob sha when updating (null to create).
     */
    fun push(host: GitHost, loop: Loop, sha: String?, token: String): GitRequest {
        val xml = loop.bpmnXml ?: error("loop ${loop.id} has no BPMN to sync")
        return GitContentsApi.putFile(
            host = host,
            path = pathFor(loop.id),
            content = xml,
            message = "Sync loop: ${loop.name.ifBlank { loop.id }}",
            sha = sha,
            token = token,
        )
    }

    /** Fetch one loop's BPMN file. */
    fun fetch(host: GitHost, loopId: String, token: String): GitRequest =
        GitContentsApi.getFile(host, pathFor(loopId), token)

    /** List the loops directory (to discover what's on the host). */
    fun list(host: GitHost, token: String): GitRequest =
        GitContentsApi.listDir(host, LOOPS_DIR, token)

    /** Parse a contents-API directory listing into the loop ids it contains (skips non-`.bpmn`). */
    fun parseLoopIds(listingJson: String): List<String> {
        val arr = runCatching { JSONArray(listingJson) }.getOrNull() ?: return emptyList()
        val ids = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val name = arr.optJSONObject(i)?.optString("name").orEmpty()
            if (name.endsWith(".bpmn")) ids += name.removeSuffix(".bpmn")
        }
        return ids
    }

    /**
     * Which local loops need pushing: those with BPMN that are absent from [remoteIds]. (Content
     * comparison for *changed* loops needs the remote blob sha/body and is the transport's job;
     * this is the cheap "what's missing remotely" plan callers start from.)
     */
    fun toPush(local: List<Loop>, remoteIds: Set<String>): List<Loop> =
        local.filter { it.bpmnXml != null && it.id !in remoteIds }

    /** Which remote loop ids aren't held locally (candidates to pull). */
    fun toPull(localIds: Set<String>, remoteIds: List<String>): List<String> =
        remoteIds.filter { it !in localIds }
}
