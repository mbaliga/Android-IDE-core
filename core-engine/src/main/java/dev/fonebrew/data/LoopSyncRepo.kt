package dev.fonebrew.data

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopConfigBpmn
import dev.fonebrew.domain.sync.LoopSync

/**
 * Loops to and from the user's own Git host as `loops/<id>.bpmn`, with Git itself, so it works with
 * any server. Sending is one commit with the loops that changed. Bringing back adds the ones that
 * aren't here and never touches one that is.
 */
class LoopSyncRepo(
    private val mirrors: GitMirrors,
    private val gitHostStore: GitHostStore,
    private val loopStore: LoopStore,
    /** A loop from there arrives with no yes to its commands, even one that was here under the same id. */
    private val forgetYes: (loopId: String) -> Unit = {},
) {
    private fun first(): Pair<GitHost, String> {
        val host = gitHostStore.hosts.value.firstOrNull() ?: error("Connect a Git host first, in Settings, Dev.")
        if (!gitHostStore.canSignIn(host)) error("${host.displayName} needs a token.")
        return host to gitHostStore.token(host.id).orEmpty()
    }

    /** Sends every loop that has a diagram and differs from what is there. Returns how many went. */
    suspend fun push(to: Pair<GitHost, String>? = null): Result<Int> = kept {
        val (host, token) = to ?: first()
        val mirror = mirrors.of(host, token).also { it.refresh() }
        val changed = LinkedHashMap<String, ByteArray?>()
        for (loop in loopStore.loops.value) {
            val xml = loop.bpmnXml?.toByteArray() ?: continue
            val path = LoopSync.pathFor(loop.id)
            if (mirror.read(path)?.contentEquals(xml) != true) changed[path] = xml
        }
        if (changed.isNotEmpty()) mirror.commit(changed, if (changed.size == 1) "Save 1 loop" else "Save ${changed.size} loops")
        changed.size
    }

    /** Adds the loops there that aren't here. Returns how many came. */
    suspend fun pull(from: Pair<GitHost, String>? = null): Result<Int> = kept {
        val (host, token) = from ?: first()
        val mirror = mirrors.of(host, token).also { it.refresh() }
        val ids = mirror.names(LoopSync.LOOPS_DIR).mapNotNull { LoopSync.idForPath("${LoopSync.LOOPS_DIR}/$it") }
        var n = 0
        for (id in LoopSync.toPull(loopStore.loops.value.map { it.id }.toSet(), ids)) {
            val xml = mirror.read(LoopSync.pathFor(id))?.toString(Charsets.UTF_8) ?: continue
            // A file that isn't a loop diagram stays where it is.
            val graph = runCatching { BpmnArchive.read(xml) }.getOrNull() ?: continue
            val name = runCatching { LoopConfigBpmn.fromGraph(graph).name }.getOrNull() ?: continue
            val clean = dev.fonebrew.domain.loop.LoopProvenance.unsigned(graph)
            forgetYes(id)
            loopStore.save(Loop(id = id, name = name.ifBlank { id }, bpmnXml = if (clean === graph) xml else BpmnArchive.write(clean)))
            n++
        }
        n
    }
}
