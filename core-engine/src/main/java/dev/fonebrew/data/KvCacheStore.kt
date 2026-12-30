package dev.fonebrew.data

import android.content.Context
import java.io.File

/**
 * Stores llama.cpp KV-cache session snapshots keyed by the node they were saved
 * at (handoff §8.3). Snapshotting at a node lets a later branch from it resume
 * without reprocessing the whole prefix. Lives in the cache dir: the OS may
 * reclaim it, and a missing snapshot simply means a full prefill (correct, slower).
 *
 * One is as large as everything the model has read, often hundreds of megabytes, so only the newest
 * [KEPT] stay, and none is written when the phone is short of room.
 */
class KvCacheStore(context: Context, private val room: (File) -> Long = File::getUsableSpace) {
    private val dir: File = File(context.cacheDir, "kv").apply { mkdirs() }

    init { runCatching { prune(KEPT) } }

    fun pathFor(nodeId: String): String = file(nodeId).absolutePath
    fun exists(nodeId: String): Boolean = file(nodeId).exists()

    /** Where the snapshot for [nodeId] goes, after making room for it; null when there is none. [reading] is the one about to be read. */
    fun pathToSave(nodeId: String, reading: String? = null): String? {
        prune(KEPT - 1, reading?.let(::File))
        return if (room(dir) < LEAST_ROOM) null else pathFor(nodeId)
    }

    private fun prune(keep: Int, reading: File? = null) {
        val all = dir.listFiles().orEmpty()
        // What a save that was cut off left behind.
        all.filter { it.extension == "tmp" }.forEach { it.delete() }
        all.filter { it.extension == "session" && it != reading }.sortedByDescending { it.lastModified() }.drop(if (reading == null) keep else maxOf(keep - 1, 0)).forEach { it.delete() }
    }

    private fun file(nodeId: String) = File(dir, "$nodeId.session")

    companion object {
        const val KEPT = 3
        /** Below this the room is better left to what the person makes. */
        const val LEAST_ROOM = 2_000_000_000L
    }
}
