package dev.fonebrew.data

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopCatalog
import dev.fonebrew.domain.loop.LoopConfigBpmn
import dev.fonebrew.domain.sync.LoopSync

/**
 * Loops to and from the user's own Git host as `loops/<id>.bpmn`, with Git itself, so it works with
 * any server. Sending is one commit with the loops that changed here. Bringing back adds the ones that
 * aren't here and puts right the ones that only changed there. One that changed in both places is never
 * written over: theirs comes in as a loop of its own.
 */
class LoopSyncRepo(
    private val mirrors: GitMirrors,
    private val gitHostStore: GitHostStore,
    private val loopStore: LoopStore,
    /** What each loop was, here and there, when the two last agreed. */
    private val agreed: android.content.SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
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
        val sent = ArrayList<Pair<String, String>>(); var theirs = 0; var unsure = 0
        for (loop in loopStore.loops.value) {
            val xml = loop.bpmnXml?.toByteArray() ?: continue
            val path = LoopSync.pathFor(loop.id)
            val file = mirror.read(path); val there = file?.let(::sum); val here = sum(xml)
            when (if (file == null) LoopSync.Move.SEND else move(host, loop, here, file)) {
                LoopSync.Move.NOTHING -> if (there == here) sent += loop.id to here
                LoopSync.Move.SEND -> { changed[path] = xml; sent += loop.id to here }
                LoopSync.Move.TAKE -> Unit // only theirs is new, and sending would undo it
                LoopSync.Move.BOTH -> if (last(host, loop.id) == null) unsure++ else theirs++
            }
        }
        if (changed.isNotEmpty()) mirror.commit(changed, if (changed.size == 1) "Save 1 loop" else "Save ${changed.size} loops")
        sent.forEach { (id, s) -> keep(host, id, s, s) }
        if (unsure > 0) error((if (unsure == 1) "1 loop is" else "$unsure loops are") + " different there, and it isn't known which is newer, so nothing was written over. Get loops from there first: theirs come in beside yours.")
        if (theirs > 0) error((if (theirs == 1) "1 loop was" else "$theirs loops were") + " changed there as well as here, so nothing was written over. Get loops from there first: theirs come in beside yours.")
        changed.size
    }

    private fun sum(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun move(host: GitHost, mine: Loop, here: String, file: ByteArray): LoopSync.Move {
        val there = sum(file)
        // One that came with an older version is nobody's work, and taking it would bring back what was wrong with it.
        if (here != there && LoopCatalog.isOutdated(mine.id, file.toString(Charsets.UTF_8))) return LoopSync.Move.SEND
        return LoopSync.move(here, there, last(host, mine.id), LoopCatalog.asItCame(mine))
    }
    /** A loop counts as here, and as agreed on, only once this phone has it. */
    private fun save(loop: Loop) { if (!loopStore.save(loop)) error("This phone is full. Make some room and try again.") }
    private fun last(host: GitHost, id: String) = agreed.getString("${host.id}/$id", null)?.split(' ')?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
    private fun keep(host: GitHost, id: String, here: String, there: String) = agreed.edit().putString("${host.id}/$id", "$here $there").apply()

    /** Brings in the loops that are new there, or newer. Returns how many came. */
    suspend fun pull(from: Pair<GitHost, String>? = null): Result<Int> = kept {
        val (host, token) = from ?: first()
        val mirror = mirrors.of(host, token).also { it.refresh() }
        val ids = mirror.names(LoopSync.LOOPS_DIR).mapNotNull { LoopSync.idForPath("${LoopSync.LOOPS_DIR}/$it") }
        var n = 0
        for (id in ids) {
            val bytes = mirror.read(LoopSync.pathFor(id)) ?: continue
            val there = sum(bytes); val xml = bytes.toString(Charsets.UTF_8)
            val mine = loopStore.loops.value.firstOrNull { it.id == id }
            val here = mine?.bpmnXml?.let { sum(it.toByteArray()) }
            val move = if (mine == null) LoopSync.Move.TAKE else if (here == null) LoopSync.Move.NOTHING else move(host, mine, here, bytes)
            if (here == there) keep(host, id, there, there)
            if (move == LoopSync.Move.NOTHING || move == LoopSync.Move.SEND) continue
            // A file that isn't a loop diagram stays where it is.
            val graph = runCatching { BpmnArchive.read(xml) }.getOrNull() ?: continue
            val name = runCatching { LoopConfigBpmn.fromGraph(graph).name }.getOrNull() ?: continue
            val clean = dev.fonebrew.domain.loop.LoopProvenance.unsigned(graph)
            val kept = if (clean === graph) xml else BpmnArchive.write(clean)
            if (move == LoopSync.Move.BOTH) {
                save(LoopSync.arrived(null, java.util.UUID.randomUUID().toString(), name.ifBlank { id } + ", the other one", kept, clock()))
                keep(host, id, "", there) // theirs is here now, so ours may be sent
            } else {
                forgetYes(id)
                val now = LoopCatalog.corrected(LoopSync.arrived(mine, id, name.ifBlank { id }, kept, clock()))
                save(now)
                keep(host, id, sum(now.bpmnXml.orEmpty().toByteArray()), there)
            }
            n++
        }
        n
    }
}
