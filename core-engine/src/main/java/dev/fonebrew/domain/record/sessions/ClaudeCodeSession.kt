package dev.fonebrew.domain.record.sessions

import dev.fonebrew.domain.record.Cost
import dev.fonebrew.domain.record.CostSource
import dev.fonebrew.domain.record.Fate
import dev.fonebrew.domain.record.FileAct
import dev.fonebrew.domain.record.Place
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.RunJson
import dev.fonebrew.domain.record.RunKind
import dev.fonebrew.domain.record.RunStart
import dev.fonebrew.domain.record.Sha
import dev.fonebrew.domain.record.TokenSource
import dev.fonebrew.domain.record.ToolStatus
import dev.fonebrew.domain.record.Words
import dev.fonebrew.domain.record.flag
import dev.fonebrew.domain.record.map
import dev.fonebrew.domain.record.num
import dev.fonebrew.domain.record.str
import java.time.Instant
import java.util.UUID

/**
 * A Claude Code session, from the JSON Lines file it keeps for each one. The file isn't a published format
 * and changes between versions, so nothing here is relied on to be there, and a line this doesn't know is
 * passed over.
 *
 * One answer is often split over several lines, each repeating its token counts, so an answer's lines are
 * put back together by message id before anything is counted.
 */
internal object ClaudeCodeSession {
    const val TOOL = "Claude Code"

    private class Turn(val step: Int, val at: Long?, val helper: Boolean) {
        val text = StringBuilder()
        var model: String? = null
        var request: String? = null
        var usage: Map<*, *>? = null
        var usd: Double? = null
    }

    private class Call(val step: Int, val id: String?, val name: String, val input: Map<*, *>, val at: Long?) {
        var result: String? = null
        var failed = false
        var structured: Map<*, *>? = null
    }

    fun read(lines: Sequence<Map<String, Any?>>, unreadable: () -> Int): ImportedSession {
        // Events in the order they came; an answer or a call holds its place until all of it has been seen.
        val order = ArrayList<Any>()
        val turns = HashMap<String, Turn>()
        val calls = HashMap<String, Call>()
        val seen = HashSet<String>()
        var id: String? = null; var cwd: String? = null; var branch: String? = null; var version: String? = null
        var began: Long? = null; var ended: Long? = null; var title: String? = null; var objective: String? = null; var mode: String? = null
        var steps = 0

        for (l in lines) {
            val type = l.str("type") ?: continue
            when (type) {
                "summary" -> title = l.str("summary") ?: title
                "custom-title" -> title = l.str("customTitle") ?: title
                "ai-title" -> title = title ?: l.str("aiTitle")
            }
            if (type !in CONVERSATION) continue
            val uuid = l.str("uuid")
            if (uuid != null && !seen.add(uuid)) continue // a resumed session repeats lines
            val at = l.str("timestamp")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            if (at != null) { if (began == null) began = at; ended = at }
            id = id ?: l.str("sessionId"); cwd = cwd ?: l.str("cwd"); version = l.str("version") ?: version
            branch = l.str("gitBranch")?.takeIf { it.isNotBlank() && it != "HEAD" } ?: branch
            val helper = l.flag("isSidechain")
            l.str("permissionMode")?.let { if (it != mode) { mode = it; order += RunEvent.Note(Words.of("Permission mode: $it"), at) } }

            if (type == "system") {
                if (l.str("subtype") == "compact_boundary") {
                    val c = l.map("compactMetadata")
                    order += RunEvent.ContextPart(
                        steps + 1, "history", fate = Fate.SUMMARISED, tokensBefore = c?.num("preTokens"), tokensAfter = c?.num("postTokens"),
                        why = if (c?.str("trigger") == "manual") "it was asked to" else "the conversation got too long", at = at,
                    )
                }
                continue
            }
            val m = l.map("message") ?: continue
            val blocks: List<*> = when (val c = m["content"]) { is String -> listOf(mapOf("type" to "text", "text" to c)); is List<*> -> c; else -> emptyList<Any>() }

            if (type == "assistant") {
                val model = m.str("model")
                if (model == "<synthetic>") {
                    // Something the tool said for itself, such as an error from the provider.
                    text(blocks).takeIf { it.isNotBlank() }?.let { order += RunEvent.Note(Words.of(it, SessionImport.MAX_TEXT), at) }
                    continue
                }
                val key = m.str("id") ?: l.str("uuid") ?: "line-${order.size}"
                val t = turns.getOrPut(key) { Turn(++steps, at, helper).also { order += it } }
                t.model = model ?: t.model; t.request = l.str("requestId") ?: t.request
                (l["costUSD"] as? Number)?.let { t.usd = maxOf(t.usd ?: 0.0, it.toDouble()) }
                m.map("usage")?.let { u -> if ((u.num("output_tokens") ?: 0) >= (t.usage?.num("output_tokens") ?: 0)) t.usage = u }
                val words = text(blocks)
                if (words.isNotBlank()) {
                    if (t.text.isNotEmpty()) t.text.append("\n\n")
                    t.text.append(words)
                }
                for (b in blocks) if (b is Map<*, *> && b.str("type") in setOf("tool_use", "server_tool_use")) {
                    val call = Call(t.step, b.str("id"), b.str("name") ?: "a tool", b.map("input") ?: emptyMap<Any, Any>(), at)
                    order += call
                    call.id?.let { calls[it] = call }
                }
                continue
            }
            // A user line is the person, a tool's result, or the summary the tool starts again from.
            for (b in blocks) if (b is Map<*, *> && b.str("type") == "tool_result") {
                val c = calls[b.str("tool_use_id")] ?: continue
                c.result = flat(b["content"]); c.failed = b.flag("is_error"); c.structured = l.map("toolUseResult")
            }
            val words = text(blocks)
            when {
                l.flag("isCompactSummary") ->
                    order += RunEvent.ContextPart(steps + 1, "summary", fate = Fate.INCLUDED, text = Words.of(words, SessionImport.MAX_TEXT), at = at)
                words.isBlank() || l.flag("isMeta") -> Unit
                else -> {
                    order += RunEvent.ContextPart(
                        steps + 1, if (helper) "instructions" else "message", if (helper) "to a helper" else RunEvent.FROM_PERSON, Fate.INCLUDED,
                        bytesAfter = words.toByteArray().size.toLong(), text = Words.of(words, SessionImport.MAX_TEXT), at = at,
                    )
                    if (!helper) objective = objective ?: words
                }
            }
        }
        if (order.none { it !is RunEvent.Note }) throw NotASession()

        val events = ArrayList<RunEvent>()
        for (o in order) when (o) {
            is RunEvent -> events += o
            is Turn -> events += turn(o)
            is Call -> events += call(o)
        }
        events += RunEvent.Ended("not_recorded", at = ended)
        return ImportedSession(
            TOOL,
            RunStart(
                id = UUID.randomUUID().toString(), kind = RunKind.AGENT, title = "$TOOL session", objective = (title ?: objective)?.let { Words.of(it, SessionImport.MAX_TEXT) },
                app = TOOL, appVersion = version, startedAt = began ?: 0, project = cwd?.trimEnd('/', '\\')?.substringAfterLast('/')?.substringAfterLast('\\'), branch = branch,
                directory = cwd, importedFrom = "$TOOL session ${id.orEmpty()}".trim(),
            ),
            events, unreadable(),
        )
    }

    private fun turn(t: Turn): RunEvent.ModelTurn {
        val u = t.usage
        // Cached input is billed differently but was still read, so it counts as input.
        val cached = u?.num("cache_read_input_tokens")
        val input = u?.let { (it.num("input_tokens") ?: 0) + (it.num("cache_creation_input_tokens") ?: 0) + (cached ?: 0) }
        return RunEvent.ModelTurn(
            step = t.step, role = if (t.helper) RunEvent.HELPER else null, model = t.model,
            // A request id of this shape comes from Anthropic's own service; the same model elsewhere has another.
            provider = if (t.request?.startsWith("req_") == true) "anthropic" else null, place = if (t.model?.startsWith("claude") == true) Place.CLOUD else Place.UNKNOWN,
            inputTokens = input, outputTokens = u?.num("output_tokens"), cachedInputTokens = cached, tokens = if (u == null) TokenSource.UNKNOWN else TokenSource.REPORTED,
            cost = t.usd?.let { Cost(CostSource.REPORTED, Math.round(it * 100), "USD") } ?: Cost.UNKNOWN, output = Words.of(t.text.toString(), SessionImport.MAX_TEXT), at = t.at,
        )
    }

    private fun call(c: Call): List<RunEvent> = buildList {
        add(
            RunEvent.ToolUse(
                step = c.step, name = c.name, callId = c.id, arguments = Words.of(plain(c.input), SessionImport.MAX_TEXT),
                status = when { c.result == null -> ToolStatus.UNKNOWN; c.failed -> ToolStatus.ERROR; else -> ToolStatus.OK },
                result = c.result?.let { Words.of(it, SessionImport.MAX_TEXT) }, at = c.at,
            ),
        )
        val path = c.input.str("file_path") ?: c.input.str("notebook_path") ?: return@buildList
        if (c.result == null || c.failed) return@buildList
        val before = c.structured?.str("originalFile")
        when (c.name) {
            "Read" -> add(RunEvent.FileTouch(path, FileAct.READ, step = c.step, at = c.at))
            "Write" -> add(
                RunEvent.FileTouch(
                    path, if (c.structured?.str("type") == "create") FileAct.CREATED else FileAct.MODIFIED,
                    beforeSha256 = before?.let(Sha::hex), afterSha256 = c.input.str("content")?.let(Sha::hex), step = c.step, at = c.at,
                ),
            )
            "Edit", "MultiEdit", "NotebookEdit" -> add(RunEvent.FileTouch(path, FileAct.MODIFIED, beforeSha256 = before?.let(Sha::hex), diff = swapped(c.input), step = c.step, at = c.at))
        }
    }

    /** An edit as the tool was given it: the old words out, the new ones in. */
    private fun swapped(input: Map<*, *>): Words? {
        val edits = (input["edits"] as? List<*>)?.filterIsInstance<Map<*, *>>() ?: listOf(input)
        val lines = edits.flatMap { e ->
            val old = e.str("old_string") ?: return null
            val new = e.str("new_string") ?: return null
            old.lines().map { "-$it" } + new.lines().map { "+$it" }
        }
        return Words.of(lines.joinToString("\n"), SessionImport.MAX_TEXT)
    }

    private val CONVERSATION = setOf("user", "assistant", "system")

    private fun text(blocks: List<*>): String = blocks.mapNotNull { b -> (b as? Map<*, *>)?.takeIf { it.str("type") == "text" }?.str("text") }.joinToString("\n\n")
}

/** A tool's result as text, whether it came as a string or in blocks. */
internal fun flat(content: Any?): String = when (content) {
    null -> ""
    is String -> content
    is List<*> -> content.joinToString("\n") { b -> if (b is Map<*, *>) b.str("text") ?: "[${b.str("type") ?: "something"}]" else b.toString() }
    is Map<*, *> -> plain(content)
    else -> content.toString()
}

@Suppress("UNCHECKED_CAST")
internal fun plain(m: Map<*, *>): String = RunJson.write(m as Map<String, Any?>)
