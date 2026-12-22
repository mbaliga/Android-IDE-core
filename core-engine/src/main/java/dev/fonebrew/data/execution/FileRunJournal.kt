package dev.fonebrew.data.execution

import dev.fonebrew.domain.execution.RunJournal
import dev.fonebrew.domain.execution.RunJournalEntry
import org.json.JSONObject
import java.io.File

/**
 * One small JSON file per run in [dir] (app-private), written atomically. Versioned and tolerant: an
 * unknown or corrupt file is ignored, never a crash, and finished entries older than [keepFinishedMs]
 * are pruned when the journal is opened. No Room schema is involved, so there is nothing to migrate.
 */
class FileRunJournal(private val dir: File, private val keepFinishedMs: Long = 7L * 24 * 3600 * 1000, private val clock: () -> Long = System::currentTimeMillis) : RunJournal {
    init { dir.mkdirs(); prune() }

    private fun file(handleId: String): File {
        require(Regex("[A-Za-z0-9_-]{1,80}").matches(handleId)) { "bad handle id" }
        return File(dir, "$handleId.json")
    }

    @Synchronized override fun put(entry: RunJournalEntry) {
        val f = file(entry.handleId); val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(JSONObject().put("v", 1).put("handleId", entry.handleId).put("requestId", entry.requestId).put("targetId", entry.targetId)
            .put("token", entry.reconnectToken).put("jobId", entry.jobId).put("queuedAt", entry.queuedAtMs).put("startedAt", entry.startedAtMs)
            .put("wall", entry.wallClockSeconds ?: JSONObject.NULL).put("grant", entry.grantId ?: JSONObject.NULL).put("digest", entry.commandDigest)
            .put("label", entry.commandLabel).put("finalState", entry.finalState ?: JSONObject.NULL).put("finalReason", entry.finalReason ?: JSONObject.NULL)
            .put("exit", entry.exitCode ?: JSONObject.NULL).put("finishedAt", entry.finishedAtMs ?: JSONObject.NULL).put("excerpt", entry.excerpt ?: JSONObject.NULL).toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    @Synchronized override fun get(handleId: String): RunJournalEntry? = runCatching { read(file(handleId)) }.getOrNull()

    @Synchronized override fun byToken(token: String): RunJournalEntry? = all().firstOrNull { it.reconnectToken == token }

    @Synchronized override fun remove(handleId: String) { runCatching { file(handleId).delete() } }

    @Synchronized override fun all(): List<RunJournalEntry> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { runCatching { read(it) }.getOrNull() }

    private fun read(f: File): RunJournalEntry? {
        val o = JSONObject(f.readText())
        if (o.optInt("v", 0) != 1) return null
        fun s(k: String) = if (o.isNull(k)) null else o.getString(k)
        fun l(k: String) = if (o.isNull(k)) null else o.getLong(k)
        return RunJournalEntry(o.getString("handleId"), o.getString("requestId"), o.getString("targetId"), o.getString("token"), o.getString("jobId"),
            o.getLong("queuedAt"), o.getLong("startedAt"), l("wall"), s("grant"), o.getString("digest"), o.getString("label"),
            s("finalState"), s("finalReason"), l("exit")?.toInt(), l("finishedAt"), s("excerpt"))
    }

    private fun prune() {
        val cutoff = clock() - keepFinishedMs
        dir.listFiles { f -> f.name.endsWith(".json") || f.name.endsWith(".tmp") }.orEmpty().forEach { f ->
            val e = runCatching { read(f) }.getOrNull()
            if (e == null && f.name.endsWith(".json") && f.length() == 0L) f.delete()
            else if (f.name.endsWith(".tmp") || (e?.finishedAtMs != null && e.finishedAtMs < cutoff)) f.delete()
        }
    }
}
