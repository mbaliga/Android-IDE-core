package dev.fonebrew.domain.record

import java.time.Instant

/** One line of a record, with every field it came with, known here or not. */
data class RunEntry(val seq: Long?, val at: Long?, val type: String, val fields: Map<String, Any?>) {
    fun text(key: String): String? = fields.str(key)
    fun number(key: String): Long? = fields.num(key)
    fun words(key: String): Words? = fields.map(key)?.let { w ->
        Words(w.str("text"), w.num("bytes") ?: 0, w.str("sha256").orEmpty(), w.flag("cut"))
    }
    val step: Long? get() = number("step")
}

/** Whether the lines still agree with one another. */
sealed interface Chain {
    /** Every line follows the one before it, and the last one closes the record. */
    data object Whole : Chain
    /** Sound as far as it goes, but never closed: the run is still going, or the app was closed on it. */
    data object Open : Chain
    /** The first line (counted from 1) that doesn't follow from the one before. */
    data class Broken(val line: Int) : Chain
}

/** A run record as read. [skipped] lines weren't JSON; everything else is kept, understood or not. */
data class RunRecord(val entries: List<RunEntry>, val chain: Chain, val skipped: Int, val problem: String? = null) {
    val start: RunEntry? get() = entries.firstOrNull { it.type == RunFormat.RUN }
    val end: RunEntry? get() = entries.lastOrNull { it.type == RunFormat.END }
    val contentsLeftOut: Boolean get() = start?.text("contents") == RunFormat.CONTENTS_LEFT_OUT
}

object RunRecordFile {
    class NotARecord : Exception("That file isn't a run record.")

    fun read(text: String): RunRecord = read(text.split('\n').asSequence())

    fun read(lines: Sequence<String>): RunRecord {
        val entries = ArrayList<RunEntry>()
        var skipped = 0
        var before = RunRecordWriter.NOTHING_BEFORE
        var broken: Int? = null
        var n = 0
        var last: String? = null
        for (raw in lines) {
            val line = raw.removeSuffix("\r")
            if (line.isBlank()) continue
            n++
            val map = RunJson.read(line)
            if (map == null) { skipped++; if (broken == null) broken = n; before = Sha.hex(line); continue }
            if (broken == null && (map.str("prev") != before || map.num("seq") != (n - 1).toLong())) broken = n
            before = Sha.hex(line)
            last = map.str("type")
            entries += RunEntry(map.num("seq"), map.str("at")?.let(::instant), map.str("type").orEmpty(), map)
        }
        val start = entries.firstOrNull()
        if (start?.type != RunFormat.RUN || start.text("format") != RunFormat.NAME) throw NotARecord()
        val newer = (start.text("version")?.substringBefore('.')?.toIntOrNull() ?: 1) > RunFormat.VERSION.substringBefore('.').toInt()
        val chain = when {
            broken != null -> Chain.Broken(broken)
            last == RunFormat.SEAL -> Chain.Whole
            else -> Chain.Open
        }
        return RunRecord(entries, chain, skipped, if (newer) "A newer version made this. Some of it may not show." else null)
    }

    /**
     * The same run without anything anyone wrote, a model produced or a file held: sizes and hashes stay,
     * text goes. Fields this version doesn't know go too, because they could hold text. The lines are
     * chained afresh, and the first one names the last line of the record it came from.
     */
    fun withoutContents(record: RunRecord, lastLine: String?): List<String> {
        val out = ArrayList<String>()
        var prev = RunRecordWriter.NOTHING_BEFORE
        for (e in record.entries) {
            val known = KNOWN[e.type] ?: continue
            val m = LinkedHashMap<String, Any?>()
            m["seq"] = out.size.toLong()
            e.fields["at"]?.let { m["at"] = it }
            m["type"] = e.type
            for ((k, v) in e.fields) if (k in known && k !in m && k != "prev") m[k] = if (v is Map<*, *> && "sha256" in v) v.filterKeys { it != "text" } else v
            if (e.type == RunFormat.RUN) {
                m["contents"] = RunFormat.CONTENTS_LEFT_OUT
                if (lastLine != null) m["original_last_line_sha256"] = Sha.hex(lastLine)
            }
            if (e.type == RunFormat.SEAL) m["entries"] = out.size.toLong()
            m["prev"] = prev
            val line = RunJson.write(m)
            prev = Sha.hex(line)
            out += line
        }
        return out
    }

    private fun instant(s: String): Long? = runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()

    private val KNOWN: Map<String, Set<String>> = mapOf(
        RunFormat.RUN to setOf("format", "version", "id", "kind", "title", "objective", "app", "imported_from", "project", "branch", "directory", "limits", "contents"),
        RunFormat.MODEL to setOf(
            "step", "role", "place", RunFormat.OPERATION, RunFormat.PROVIDER, RunFormat.REQUEST_MODEL, RunFormat.SERVER, RunFormat.INPUT_TOKENS,
            RunFormat.OUTPUT_TOKENS, RunFormat.CACHED_TOKENS, "tokens", "cost", "duration_ms", "output", "note",
        ),
        RunFormat.CONTEXT to setOf("step", "part", "name", "fate", "bytes_before", "bytes_after", "tokens_before", "tokens_after", "why", "text"),
        RunFormat.TOOL to setOf(
            "step", RunFormat.OPERATION, RunFormat.TOOL_NAME, RunFormat.TOOL_CALL_ID, "effect", "arguments", "status", "exit_code", "result", "hosts", "shortened", "duration_ms",
        ),
        RunFormat.APPROVAL to setOf("step", RunFormat.TOOL_NAME, "effect", "arguments", "decision", "by"),
        RunFormat.FILE to setOf("step", "path", "act", "before_sha256", "after_sha256", "diff"),
        RunFormat.COMMIT to setOf("id", "branch", "message"),
        RunFormat.CHOICE to setOf("step", "what", "chosen", "by", "options", "reason"),
        RunFormat.CHECK to setOf("step", "name", "result", "by", "detail"),
        RunFormat.NOTE to setOf("text"),
        RunFormat.END to setOf("reason", "detail", "summary", "totals"),
        RunFormat.SEAL to setOf("entries"),
    )
}

/** Takes known secrets out of text before it is kept: the values this phone holds, and shapes that are only ever keys. */
class SecretRemover(private val values: () -> Collection<String>) : (String) -> String {
    override fun invoke(text: String): String {
        var out = text
        for (v in values()) if (v.length >= MIN) out = out.replace(v, GONE)
        for (r in SHAPES) out = r.replace(out, GONE)
        return out
    }

    companion object {
        const val GONE = "[secret removed]"
        /** Shorter than this and a value could be an ordinary word. */
        private const val MIN = 8
        private val SHAPES = listOf(
            Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?(-----END [A-Z ]*PRIVATE KEY-----|\\z)"),
            Regex("\\bgh[pousr]_[A-Za-z0-9]{36,}\\b"),
            Regex("\\bgithub_pat_[A-Za-z0-9_]{40,}\\b"),
            Regex("\\bglpat-[A-Za-z0-9_-]{20,}"),
            Regex("\\bsk-[A-Za-z0-9_-]{24,}"),
            Regex("\\bAIza[A-Za-z0-9_-]{35}"),
            Regex("\\bAKIA[A-Z0-9]{16}\\b"),
            Regex("\\bxox[abprs]-[A-Za-z0-9-]{10,}"),
        )
        /** For text from elsewhere, where only the shapes can be known. */
        val SHAPES_ONLY = SecretRemover { emptyList() }
    }
}
