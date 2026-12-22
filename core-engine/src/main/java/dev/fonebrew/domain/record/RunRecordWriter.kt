package dev.fonebrew.domain.record

import java.time.Instant

/** The names the format uses. `docs/format/run-record.md` says what each one means. */
object RunFormat {
    const val NAME = "fonebrew.run"
    const val VERSION = "1.0"
    const val EXTENSION = ".run.jsonl"
    const val MIME = "application/x-ndjson"

    const val RUN = "run"
    const val MODEL = "model"
    const val CONTEXT = "context"
    const val TOOL = "tool"
    const val APPROVAL = "approval"
    const val FILE = "file"
    const val COMMIT = "commit"
    const val CHOICE = "choice"
    const val CHECK = "check"
    const val NOTE = "note"
    const val END = "end"
    const val SEAL = "seal"

    // Where OpenTelemetry's generative AI conventions have a name for something, that name is used as it is.
    const val OPERATION = "gen_ai.operation.name"
    const val PROVIDER = "gen_ai.provider.name"
    const val REQUEST_MODEL = "gen_ai.request.model"
    const val INPUT_TOKENS = "gen_ai.usage.input_tokens"
    const val OUTPUT_TOKENS = "gen_ai.usage.output_tokens"
    const val CACHED_TOKENS = "gen_ai.usage.cache_read.input_tokens"
    const val TOOL_NAME = "gen_ai.tool.name"
    const val TOOL_CALL_ID = "gen_ai.tool.call.id"
    const val SERVER = "server.address"

    const val CONTENTS_INCLUDED = "included"
    const val CONTENTS_LEFT_OUT = "left_out"
}

/** Adds up a run as its lines go past, so its totals can't disagree with its lines. */
internal class RunTally {
    var steps = 0; var input = 0L; var output = 0L; var unknownTokens = 0; var approximate = 0
    var cost = 0L; var unknownCost = 0; var currency: String? = null; var phone = 0; var cloud = 0
    var tools = 0; var refused = 0; val from = sortedSetOf<String>()

    fun add(e: RunEvent) {
        when (e) {
            is RunEvent.ModelTurn -> {
                steps++
                if (e.inputTokens == null || e.outputTokens == null || e.tokens == TokenSource.UNKNOWN) unknownTokens++
                input += e.inputTokens ?: 0; output += e.outputTokens ?: 0
                if (e.tokens == TokenSource.ESTIMATED) approximate++
                if (e.cost.minor == null) unknownCost++ else {
                    cost += e.cost.minor
                    if (e.cost.minor != 0L) from += e.cost.source.wire
                    if (e.cost.currency != null) currency = e.cost.currency
                }
                when (e.place) { Place.DEVICE -> phone++; Place.CLOUD -> cloud++; Place.UNKNOWN -> Unit }
            }
            is RunEvent.ToolUse -> tools++
            is RunEvent.Approval -> if (e.decision == ApprovalDecision.REFUSED) refused++
            else -> Unit
        }
    }

    fun fields(): Map<String, Any?> = linkedMapOf(
        "model_turns" to steps, "on_device" to phone, "in_cloud" to cloud,
        "input_tokens" to input, "output_tokens" to output,
        "turns_with_unknown_tokens" to unknownTokens, "turns_with_estimated_tokens" to approximate,
        "cost_minor" to cost, "currency" to currency, "cost_from" to from.toList().takeIf { it.isNotEmpty() }, "turns_with_unknown_cost" to unknownCost,
        "tool_calls" to tools, "refusals" to refused,
    ).filterValues { it != null }
}

/**
 * Writes a run, one line at a time, to [sink]. Each line carries the SHA-256 of the line before it, so a
 * changed, missing or reordered line shows. That proves the file agrees with itself, not who wrote it.
 *
 * [clean] sees every piece of text first; it is where known secrets come out.
 */
class RunRecordWriter private constructor(
    private val sink: (String) -> Unit,
    private val clock: () -> Long,
    private val clean: (String) -> String,
    private var seq: Long,
    private var prev: String,
    override val id: String,
) : RunRecorder {
    private val tally = RunTally()
    /** Set once a line couldn't be written: the rest would only hide the gap. */
    var failed: Boolean = false
        private set

    companion object {
        /** What the first line points back to. */
        val NOTHING_BEFORE: String = "0".repeat(64)

        fun begin(start: RunStart, sink: (String) -> Unit, clock: () -> Long = System::currentTimeMillis, clean: (String) -> String = { it }): RunRecordWriter =
            RunRecordWriter(sink, clock, clean, 0, NOTHING_BEFORE, start.id).apply { writeStart(start) }

        /** Goes on from a record that is already closed: a commit made after the run, say. */
        fun goOn(id: String, lastLine: String, sink: (String) -> Unit, clock: () -> Long = System::currentTimeMillis, clean: (String) -> String = { it }): RunRecordWriter? {
            val seq = RunJson.read(lastLine)?.num("seq") ?: return null
            return RunRecordWriter(sink, clock, clean, seq + 1, Sha.hex(lastLine), id)
        }
    }

    private fun writeStart(s: RunStart) = line(
        s.startedAt,
        linkedMapOf(
            "type" to RunFormat.RUN, "format" to RunFormat.NAME, "version" to RunFormat.VERSION,
            "id" to s.id, "kind" to s.kind.wire, "title" to clean(s.title).take(200), "objective" to s.objective?.fields(),
            "app" to linkedMapOf("name" to s.app, "version" to s.appVersion).filterValues { it != null },
            "imported_from" to s.importedFrom, "project" to s.project, "branch" to s.branch, "directory" to s.directory,
            "limits" to s.limits.takeIf { it.isNotEmpty() }, "contents" to RunFormat.CONTENTS_INCLUDED,
        ),
    )

    @Synchronized
    override fun record(event: RunEvent) {
        if (failed) return
        tally.add(event)
        line(event.at ?: clock(), fieldsOf(event))
        if (event is RunEvent.Ended) seal()
    }

    /** Closes the record. A later line, and another seal, may still follow. */
    @Synchronized
    fun seal() {
        if (!failed) line(clock(), linkedMapOf("type" to RunFormat.SEAL, "entries" to seq))
    }

    private fun line(at: Long, fields: Map<String, Any?>) {
        val all = LinkedHashMap<String, Any?>()
        all["seq"] = seq
        all["at"] = Instant.ofEpochMilli(at).toString()
        for ((k, v) in fields) if (v != null) all[k] = v
        all["prev"] = prev
        val text = RunJson.write(all)
        try {
            sink(text)
        } catch (e: Exception) {
            failed = true
            return
        }
        seq++
        prev = Sha.hex(text)
    }

    private fun Words.fields(): Map<String, Any?> {
        val t = text
        val cleaned = t?.let(clean)
        // A hash of text that has had a secret taken out has to be of what is left.
        val w = if (t != null && cleaned != t) Words.of(cleaned!!).copy(cut = cut) else this
        return linkedMapOf("bytes" to w.bytes, "sha256" to w.sha256, "text" to w.text, "cut" to if (w.cut) true else null, "secret_removed" to if (cleaned != t) true else null)
            .filterValues { it != null }
    }

    private fun words(s: String?): Map<String, Any?>? = s?.takeIf { it.isNotEmpty() }?.let { Words.of(it).fields() }

    private fun Cost.fields() = linkedMapOf("source" to source.wire, "minor" to minor, "currency" to currency).filterValues { it != null }

    private fun fieldsOf(e: RunEvent): Map<String, Any?> = when (e) {
        is RunEvent.ModelTurn -> linkedMapOf(
            "type" to RunFormat.MODEL, "step" to e.step, "role" to e.role, "place" to e.place.wire,
            RunFormat.OPERATION to "chat", RunFormat.PROVIDER to e.provider, RunFormat.REQUEST_MODEL to e.model, RunFormat.SERVER to e.host,
            RunFormat.INPUT_TOKENS to e.inputTokens, RunFormat.OUTPUT_TOKENS to e.outputTokens, RunFormat.CACHED_TOKENS to e.cachedInputTokens,
            "tokens" to e.tokens.wire, "cost" to e.cost.fields(), "duration_ms" to e.durationMs, "output" to e.output?.fields(), "note" to words(e.note),
        )
        is RunEvent.ContextPart -> linkedMapOf(
            "type" to RunFormat.CONTEXT, "step" to e.step, "part" to e.part, "name" to e.name?.let(clean), "fate" to e.fate.wire,
            "bytes_before" to e.bytesBefore, "bytes_after" to e.bytesAfter, "tokens_before" to e.tokensBefore, "tokens_after" to e.tokensAfter,
            "why" to e.why, "text" to e.text?.fields(),
        )
        is RunEvent.ToolUse -> linkedMapOf(
            "type" to RunFormat.TOOL, "step" to e.step, RunFormat.OPERATION to "execute_tool", RunFormat.TOOL_NAME to e.name, RunFormat.TOOL_CALL_ID to e.callId,
            "effect" to e.effect, "arguments" to e.arguments?.fields(), "status" to e.status.wire, "exit_code" to e.exitCode, "result" to e.result?.fields(),
            "hosts" to e.hosts.takeIf { it.isNotEmpty() }, "shortened" to if (e.shortened) true else null, "duration_ms" to e.durationMs,
        )
        is RunEvent.Approval -> linkedMapOf(
            "type" to RunFormat.APPROVAL, "step" to e.step, RunFormat.TOOL_NAME to e.tool, "effect" to e.effect, "arguments" to words(e.argsSummary),
            "decision" to e.decision.wire, "by" to e.by,
        )
        is RunEvent.FileTouch -> linkedMapOf(
            "type" to RunFormat.FILE, "step" to e.step, "path" to clean(e.path), "act" to e.act.wire,
            "before_sha256" to e.beforeSha256, "after_sha256" to e.afterSha256, "diff" to e.diff?.fields(),
        )
        is RunEvent.CommitMade -> linkedMapOf("type" to RunFormat.COMMIT, "id" to e.id, "branch" to e.branch, "message" to e.message?.fields())
        is RunEvent.Choice -> linkedMapOf(
            "type" to RunFormat.CHOICE, "step" to e.step, "what" to e.what, "chosen" to e.chosen, "by" to e.by,
            "options" to e.options.takeIf { it.isNotEmpty() }, "reason" to e.reason?.fields(),
        )
        is RunEvent.Check -> linkedMapOf(
            "type" to RunFormat.CHECK, "step" to e.step, "name" to e.name, "result" to e.result.wire, "by" to e.by, "detail" to e.detail?.fields(),
        )
        is RunEvent.Note -> linkedMapOf("type" to RunFormat.NOTE, "text" to e.text.fields())
        is RunEvent.Ended -> linkedMapOf(
            "type" to RunFormat.END, "reason" to e.reason, "detail" to e.detail?.fields(), "summary" to e.summary?.fields(), "totals" to tally.fields(),
        )
    }
}
