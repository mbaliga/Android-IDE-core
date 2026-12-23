package dev.fonebrew.domain.record

/** What a list needs to say about a run without reading all of it. */
data class RunSummary(
    val id: String,
    val kind: RunKind?,
    val title: String,
    val app: String,
    val startedAt: Long,
    val reason: String?,
    val turns: Long?,
    val inCloud: Long?,
    val importedFrom: String?,
) {
    companion object {
        /** From the first line of a record and the line that ended it, if it ended. */
        fun of(first: String, end: String?): RunSummary? {
            val s = RunJson.read(first)?.takeIf { it.str("format") == RunFormat.NAME } ?: return null
            val e = end?.let(RunJson::read)
            val totals = e?.map("totals")
            return RunSummary(
                id = s.str("id") ?: return null,
                kind = RunKind.entries.firstOrNull { it.wire == s.str("kind") },
                title = s.map("objective")?.str("text")?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(120)?.takeIf { s.str("kind") != RunKind.LOOP.wire }
                    ?: s.str("title").orEmpty(),
                app = s.map("app")?.str("name").orEmpty(),
                startedAt = s.str("at")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0,
                reason = e?.str("reason"),
                turns = totals?.num("model_turns"),
                inCloud = totals?.num("in_cloud"),
                importedFrom = s.str("imported_from"),
            )
        }
    }
}

/**
 * A record in words. Everything on the page says what kind of thing it is in text, so nothing hangs on a
 * colour or a sign. [money] renders minor units in a currency; [size] renders bytes.
 */
class RunRecordView(private val money: (Long, String?) -> String, private val size: (Long) -> String = ::plainSize) {
    data class Line(
        val title: String,
        val detail: String? = null,
        /** Longer text, shown when asked for. */
        val more: String? = null,
        val place: Place? = null,
        val kind: String,
        val step: Long? = null,
    )

    /** The few facts at the top: where it ran, what it used, what it cost, and whether the file is whole. */
    fun facts(r: RunRecord): List<Pair<String, String>> = buildList {
        val s = r.start ?: return@buildList
        val t = r.end?.fields?.map("totals")
        s.fields.map("app")?.let { a -> add("Made by" to listOfNotNull(a.str("name"), a.str("version")).joinToString(" ")) }
        s.text("project")?.let { p -> add("Project" to p + (s.text("branch")?.let { " on $it" } ?: "")) }
        add("Ended" to (r.end?.let(::ending) ?: "It didn't get to the end"))
        val phone = t?.num("on_device") ?: turns(r, Place.DEVICE)
        val cloud = t?.num("in_cloud") ?: turns(r, Place.CLOUD)
        val servers = r.entries.filter { it.type == RunFormat.MODEL && it.text("place") == Place.CLOUD.wire }
            .mapNotNull { it.text(RunFormat.SERVER) ?: it.text(RunFormat.PROVIDER) }.distinct()
        if (phone + cloud > 0) {
            add(
                "Answered by" to listOfNotNull(
                    if (phone > 0) "this phone, ${times(phone)}".takeIf { s.text("imported_from") == null } ?: "a model on the same device, ${times(phone)}" else null,
                    if (cloud > 0) (servers.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "a cloud model") + ", ${times(cloud)}" else null,
                ).joinToString("\n"),
            )
        }
        t?.let { add("Tokens" to tokens(it)); add("Cost" to cost(it)) }
        val hosts = r.entries.filter { it.type == RunFormat.TOOL }.flatMap { it.fields.list("hosts").orEmpty().map(Any?::toString) }.distinct()
        if (hosts.isNotEmpty()) add("Tools reached" to hosts.joinToString(", "))
        val left = r.entries.count { it.type == RunFormat.CONTEXT && it.text("fate") == Fate.LEFT_OUT.wire }
        val cut = r.entries.count { it.type == RunFormat.CONTEXT && it.text("fate") in setOf(Fate.SHORTENED.wire, Fate.SUMMARISED.wire) }
        if (left + cut > 0) add("Not all remembered" to listOfNotNull(if (left > 0) "$left left out" else null, if (cut > 0) "$cut shortened" else null).joinToString(", "))
        dev.fonebrew.domain.drift.RecordWatch.signs(r).takeIf { it.isNotEmpty() }?.let { s ->
            add("Worth a look" to s.take(4).joinToString("\n") { "Step ${it.step}: ${it.kind.label.replaceFirstChar(Char::lowercase)}. ${it.detail}" } + if (s.size > 4) "\nand ${s.size - 4} more" else "")
        }
        add(
            "This file" to when (val c = r.chain) {
                Chain.Whole -> "Its lines agree with each other"
                Chain.Open -> "Not closed yet"
                is Chain.Broken -> "Changed after it was written, from line ${c.line}"
            },
        )
    }

    fun lines(r: RunRecord): List<Line> = r.entries.mapNotNull(::line)

    private fun line(e: RunEntry): Line? = when (e.type) {
        RunFormat.RUN -> e.words("objective")?.let { Line("Asked", preview(it), it.text, kind = e.type) }
        RunFormat.MODEL -> {
            val place = Place.entries.firstOrNull { it.wire == e.text("place") }
            val used = listOfNotNull(e.number(RunFormat.INPUT_TOKENS)?.let { "$it in" }, e.number(RunFormat.OUTPUT_TOKENS)?.let { "$it out" })
            val about = if (e.text("tokens") == TokenSource.ESTIMATED.wire) "about " else ""
            Line(
                e.text("role") ?: "Answered",
                listOfNotNull(
                    e.text(RunFormat.REQUEST_MODEL),
                    when (place) { Place.DEVICE -> "on the phone"; Place.CLOUD -> "in the cloud" + (e.text(RunFormat.SERVER)?.let { ", at $it" } ?: ""); else -> null },
                    if (used.isEmpty()) "tokens unknown" else about + used.joinToString(", ") + " tokens",
                ).joinToString("  ·  "),
                e.words("output")?.text, place, e.type, e.step,
            )
        }
        RunFormat.CONTEXT -> {
            val fate = when (e.text("fate")) {
                Fate.SHORTENED.wire -> "Shortened for the model"; Fate.SUMMARISED.wire -> "Summarised for the model"
                Fate.LEFT_OUT.wire -> "Kept from the model"; else -> "Given to the model"
            }
            val before = e.number("bytes_before"); val after = e.number("bytes_after")
            val tb = e.number("tokens_before"); val ta = e.number("tokens_after")
            Line(
                fate,
                listOfNotNull(
                    PARTS[e.text("part")] ?: e.text("part"), e.text("name"),
                    if (before != null && after != null && before != after) "${size(before)} became ${size(after)}" else (after ?: before)?.let(size),
                    if (tb != null && ta != null) "$tb tokens became $ta" else tb?.let { "$it tokens" },
                    e.text("why"),
                ).joinToString("  ·  "),
                e.words("text")?.text, kind = e.type, step = e.step,
            )
        }
        RunFormat.TOOL -> Line(
            "Used ${e.text(RunFormat.TOOL_NAME) ?: "a tool"}",
            listOfNotNull(
                when (e.text("status")) { "ok" -> "worked"; "error" -> "failed"; "refused" -> "not run"; else -> null },
                e.number("exit_code")?.let { "exit $it" },
                e.fields.list("hosts")?.joinToString(", ")?.takeIf { it.isNotEmpty() }?.let { "reached $it" },
                e.words("result")?.let(::preview) ?: e.words("arguments")?.let(::preview),
            ).joinToString("  ·  "),
            listOfNotNull(e.words("arguments")?.text, e.words("result")?.text).joinToString("\n\n").ifBlank { null }, kind = e.type, step = e.step,
        )
        RunFormat.APPROVAL -> Line(
            when (e.text("decision")) {
                ApprovalDecision.ALLOWED_ONCE.wire -> "Allowed once"; ApprovalDecision.ALLOWED_FOR_RUN.wire -> "Allowed for this run"; else -> "Refused"
            },
            listOfNotNull(e.text(RunFormat.TOOL_NAME), if (e.text("by") == RunEvent.Approval.PERSON) "by a person" else e.text("by")?.let { "by $it" }, e.words("arguments")?.let(::preview)).joinToString("  ·  "),
            kind = e.type, step = e.step,
        )
        RunFormat.FILE -> Line(
            when (e.text("act")) { "read" -> "Read"; "proposed" -> "Proposed a change to"; "created" -> "Made"; "modified" -> "Changed"; "deleted" -> "Deleted"; else -> "Touched" } + " a file",
            e.text("path"), e.words("diff")?.text, kind = e.type, step = e.step,
        )
        RunFormat.COMMIT -> Line("Committed", listOfNotNull(e.text("id")?.take(10), e.text("branch")?.let { "on $it" }).joinToString("  ·  "), e.words("message")?.text, kind = e.type)
        RunFormat.CHOICE -> Line("Chose ${e.text("what") ?: "a way on"}", listOfNotNull(e.text("chosen"), e.text("by")?.let { "by $it" }).joinToString("  ·  "), e.words("reason")?.text, kind = e.type, step = e.step)
        RunFormat.CHECK -> Line(
            "Checked ${e.text("name") ?: "the run"}",
            when (e.text("result")) { "ok" -> "Fine"; "warning" -> "Worth a look"; "stopped" -> "It stopped the run"; else -> "Not run" },
            e.words("detail")?.text, kind = e.type, step = e.step,
        )
        RunFormat.NOTE -> e.words("text")?.let { Line("Note", preview(it), it.text, kind = e.type) }
        RunFormat.END -> Line("Ended", ending(e), e.words("summary")?.text, kind = e.type)
        else -> null
    }

    private fun ending(e: RunEntry): String {
        val how = when (e.text("reason")) {
            "finished" -> "Finished"; "stopped" -> "You stopped it"; "limit" -> "Reached a limit"; "error" -> "Something went wrong"; null -> "Ended"
            else -> e.text("reason")!!.replaceFirstChar(Char::uppercase)
        }
        return how + (e.words("detail")?.text?.takeIf { it.isNotBlank() }?.let { ": ${it.lineSequence().first().take(160)}" } ?: "")
    }

    private fun turns(r: RunRecord, p: Place): Long = r.entries.count { it.type == RunFormat.MODEL && it.text("place") == p.wire }.toLong()
    private fun times(n: Long) = if (n == 1L) "once" else "$n times"

    private fun tokens(t: Map<*, *>): String {
        val unknown = t.num("turns_with_unknown_tokens") ?: 0
        val turns = t.num("model_turns") ?: 0
        if (turns == 0L) return "None"
        if (unknown == turns) return "Not reported"
        val about = if ((t.num("turns_with_estimated_tokens") ?: 0) > 0) "About " else ""
        return "$about${t.num("input_tokens") ?: 0} in, ${t.num("output_tokens") ?: 0} out" + if (unknown > 0) ", and ${times(unknown)} not reported" else ""
    }

    private fun cost(t: Map<*, *>): String {
        val unknown = t.num("turns_with_unknown_cost") ?: 0
        val turns = t.num("model_turns") ?: 0
        val minor = t.num("cost_minor") ?: 0
        val sum = money(minor, t.str("currency"))
        return when {
            turns == 0L || unknown == 0L -> if (minor == 0L) "Nothing" else if (t.list("cost_from") == listOf(CostSource.REPORTED.wire)) "$sum, as reported" else "$sum, by your price list"
            unknown == turns -> "Unknown"
            else -> "At least $sum, with ${times(unknown)} unknown"
        }
    }

    private fun preview(w: Words): String = w.text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(140) ?: "${size(w.bytes)}, left out of this file"

    companion object {
        private val PARTS = mapOf(
            "instructions" to "instructions", "objective" to "what was asked", "file" to "a file", "document" to "a document", "message" to "a message",
            "tool_result" to "what a tool said", "summary" to "a summary", "history" to "the conversation so far",
        )
        fun plainSize(b: Long): String = when {
            b < 1024 -> "$b bytes"
            b < 1024 * 1024 -> "${b / 1024} KB"
            else -> "${b * 10 / (1024 * 1024) / 10.0} MB"
        }
    }
}
