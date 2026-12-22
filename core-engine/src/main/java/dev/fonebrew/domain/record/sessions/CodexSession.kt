package dev.fonebrew.domain.record.sessions

import dev.fonebrew.domain.record.Cost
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
import dev.fonebrew.domain.record.map
import dev.fonebrew.domain.record.num
import dev.fonebrew.domain.record.str
import java.time.Instant
import java.util.UUID

/**
 * A Codex session, from the rollout file its command line tool keeps. The file holds two logs in one: what
 * the model and the tool exchanged, and what the screen showed. The first is read, and the second only for
 * what the first lacks: exit codes, token counts, and the words of sessions that have nothing else.
 */
internal object CodexSession {
    const val TOOL = "Codex"

    private class Turn(val step: Int, val at: Long?, val model: String?) {
        val text = StringBuilder()
        var usage: Map<*, *>? = null
    }

    private class Call(val step: Int, val id: String?, val name: String, val arguments: String, val at: Long?) {
        var result: String? = null
        var exit: Int? = null
        var ms: Long? = null
        var failed: Boolean? = null
    }

    fun read(lines: Sequence<Map<String, Any?>>, unreadable: () -> Int): ImportedSession {
        val order = ArrayList<Any>()
        val calls = HashMap<String, Call>()
        /** From the display log, used only when the other log has no messages. */
        val shown = ArrayList<Any>()
        var id: String? = null; var cwd: String? = null; var branch: String? = null; var version: String? = null; var provider: String? = null
        var model: String? = null; var rules: String? = null; var objective: String? = null; var began: Long? = null; var ended: Long? = null
        var steps = 0
        var open: Turn? = null
        var lastTurn: Turn? = null
        var records = false
        var total: Map<*, *>? = null

        fun turn(at: Long?): Turn = open ?: Turn(++steps, at, model).also { open = it; lastTurn = it; order += it }
        fun used(u: Map<*, *>?) {
            if (u == null) return
            (open ?: lastTurn?.takeIf { it.usage == null })?.usage = u
            open = null
        }

        for (l in lines) {
            val at = l.str("timestamp")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            if (at != null) { if (began == null) began = at; ended = at }
            val wrapped = l.map("payload")
            val p: Map<*, *> = wrapped ?: l
            val type = when {
                wrapped != null -> l.str("type")
                "type" !in l && l["id"] is String -> "session_meta"
                "type" in l -> "response_item"
                else -> null
            }
            when (type) {
                "session_meta" -> if (id == null) {
                    id = p.str("id"); cwd = p.str("cwd"); version = p.str("cli_version"); provider = p.str("model_provider")
                    branch = p.map("git")?.str("branch")
                }
                "turn_context" -> {
                    model = p.str("model") ?: model
                    cwd = cwd ?: p.str("cwd")
                    val sandbox = p.str("sandbox_policy") ?: p.map("sandbox_policy")?.let { it.str("type") ?: it.str("mode") }
                    val now = listOfNotNull(p.str("approval_policy")?.let { "Asks for approval: $it" }, sandbox?.let { "sandbox: $it" }).joinToString(", ")
                    if (now.isNotEmpty() && now != rules) { rules = now; order += RunEvent.Note(Words.of(now), at) }
                }
                "compacted" -> {
                    open = null
                    val summary = p.str("message").orEmpty()
                    order += RunEvent.ContextPart(
                        steps + 1, "history", fate = Fate.SUMMARISED, why = "the conversation got too long",
                        text = summary.takeIf { it.isNotBlank() }?.let { Words.of(it, SessionImport.MAX_TEXT) }, at = at,
                    )
                }
                "token_usage_record" -> { records = true; used(p.map("usage")) }
                "response_item" -> when (p.str("type")) {
                    "message" -> {
                        val text = flat(p["content"])
                        when (p.str("role")) {
                            "assistant" -> {
                                val t = turn(at)
                                if (t.text.isNotEmpty()) t.text.append("\n\n")
                                t.text.append(text)
                            }
                            "user" -> {
                                val own = own(p)
                                if (own != null) {
                                    open = null
                                    objective = objective ?: own
                                    order += asked(steps + 1, own, at)
                                } else if (text.isNotBlank()) order += instructions(steps + 1, text, at)
                            }
                            else -> if (text.isNotBlank()) order += instructions(steps + 1, text, at)
                        }
                    }
                    "function_call", "custom_tool_call", "local_shell_call", "web_search_call" -> {
                        val name = p.str("name") ?: if (p.str("type") == "web_search_call") "web_search" else "shell"
                        val input = p.str("arguments") ?: p.str("input") ?: p.map("action")?.let(::plain).orEmpty()
                        val c = Call(turn(at).step, p.str("call_id") ?: p.str("id"), name, input, at)
                        order += c
                        c.id?.let { calls[it] = c }
                    }
                    "function_call_output", "custom_tool_call_output" -> calls[p.str("call_id")]?.let { c ->
                        val raw = flat(p["output"])
                        // Some versions put the text and the exit code in JSON inside the string.
                        val inner = if (raw.startsWith("{")) RunJson.read(raw) else null
                        c.result = inner?.str("output") ?: raw
                        c.exit = c.exit ?: inner?.map("metadata")?.num("exit_code")?.toInt() ?: EXIT.find(raw.take(400))?.groupValues?.get(1)?.toIntOrNull()
                        open = null
                    }
                }
                "event_msg" -> when (p.str("type")) {
                    "user_message" -> p.str("message")?.takeIf { it.isNotBlank() }?.let { shown += asked(null, it, at) }
                    "agent_message" -> p.str("message")?.takeIf { it.isNotBlank() }?.let { shown += Turn(0, at, model).apply { text.append(it) } }
                    "exec_command_end" -> calls[p.str("call_id")]?.let { c ->
                        c.exit = p.num("exit_code")?.toInt() ?: c.exit
                        c.result = c.result ?: p.str("aggregated_output")
                        p.map("duration")?.let { d -> c.ms = (d.num("secs") ?: 0) * 1000 + (d.num("nanos") ?: 0) / 1_000_000 }
                    }
                    "patch_apply_end" -> if (p["success"] != false) p.map("changes")?.forEach { (path, how) -> order += touched(path.toString(), how as? Map<*, *>, steps, at) }
                    "token_count" -> if (!records) p.map("info")?.let { info ->
                        // The same figure can be sent twice.
                        val sum = info.map("total_token_usage")
                        if (sum == null || sum != total) { total = sum; used(info.map("last_token_usage")) }
                    }
                    "turn_aborted" -> { open = null; order += RunEvent.Note(Words.of("This turn was stopped before it finished."), at) }
                    "error" -> p.str("message")?.let { order += RunEvent.Note(Words.of(it, SessionImport.MAX_TEXT), at) }
                }
            }
        }
        if (order.none { it is Turn }) for (m in shown) when (m) {
            is RunEvent.ContextPart -> { objective = objective ?: m.text?.text; order += m.copy(step = steps + 1) }
            is Turn -> order += Turn(++steps, m.at, m.model).apply { text.append(m.text) }
        }
        if (order.isEmpty()) throw NotASession()

        val onDevice = provider in LOCAL
        val events = order.flatMap { o ->
            when (o) {
                is Turn -> listOf(turnOf(o, provider, onDevice))
                is Call -> listOf(callOf(o))
                else -> listOf(o as RunEvent)
            }
        } + RunEvent.Ended("not_recorded", at = ended)
        return ImportedSession(
            TOOL,
            RunStart(
                id = UUID.randomUUID().toString(), kind = RunKind.AGENT, title = "$TOOL session", objective = objective?.let { Words.of(it, SessionImport.MAX_TEXT) }, app = TOOL,
                appVersion = version, startedAt = began ?: 0, project = cwd?.trimEnd('/', '\\')?.substringAfterLast('/')?.substringAfterLast('\\'), branch = branch, directory = cwd,
                importedFrom = "$TOOL session ${id.orEmpty()}".trim(),
            ),
            events, unreadable(),
        )
    }

    private fun turnOf(t: Turn, provider: String?, onDevice: Boolean): RunEvent.ModelTurn {
        val u = t.usage
        return RunEvent.ModelTurn(
            step = t.step, model = t.model, provider = provider.takeIf { !onDevice }, place = when { onDevice -> Place.DEVICE; provider != null -> Place.CLOUD; else -> Place.UNKNOWN },
            // Cached input is already inside input_tokens here.
            inputTokens = u?.num("input_tokens"), outputTokens = u?.num("output_tokens"), cachedInputTokens = u?.num("cached_input_tokens"),
            tokens = if (u == null) TokenSource.UNKNOWN else TokenSource.REPORTED,
            cost = if (onDevice) Cost.FREE else Cost.UNKNOWN,
            output = Words.of(t.text.toString(), SessionImport.MAX_TEXT), at = t.at,
        )
    }

    private fun callOf(c: Call) = RunEvent.ToolUse(
        step = c.step, name = c.name, callId = c.id, arguments = Words.of(c.arguments, SessionImport.MAX_TEXT),
        status = when { c.exit != null -> if (c.exit == 0) ToolStatus.OK else ToolStatus.ERROR; c.result == null -> ToolStatus.UNKNOWN; else -> ToolStatus.OK },
        result = c.result?.let { Words.of(it, SessionImport.MAX_TEXT) }, exitCode = c.exit, durationMs = c.ms, at = c.at,
    )

    /** Two shapes of the same thing: {"type":"add","content":…} and {"add":{"content":…}}. */
    private fun touched(path: String, how: Map<*, *>?, step: Int, at: Long?): RunEvent.FileTouch {
        val kind = how?.str("type") ?: how?.keys?.firstOrNull { it in setOf("add", "update", "delete") }?.toString()
        val inner = how?.let { it.map(kind.orEmpty()) ?: it }
        return RunEvent.FileTouch(
            path, when (kind) { "add" -> FileAct.CREATED; "delete" -> FileAct.DELETED; else -> FileAct.MODIFIED },
            afterSha256 = if (kind == "add") inner?.str("content")?.let(Sha::hex) else null, diff = inner?.str("unified_diff")?.let { Words.of(it, SessionImport.MAX_TEXT) }, step = step, at = at,
        )
    }

    private fun instructions(step: Int, text: String, at: Long?) =
        RunEvent.ContextPart(step, "instructions", fate = Fate.INCLUDED, bytesAfter = text.toByteArray().size.toLong(), text = Words.of(text, SessionImport.MAX_TEXT), at = at)

    private fun asked(step: Int?, text: String, at: Long?) = RunEvent.ContextPart(
        step, "message", RunEvent.FROM_PERSON, Fate.INCLUDED, bytesAfter = text.toByteArray().size.toLong(), text = Words.of(text, SessionImport.MAX_TEXT), at = at,
    )

    /** What the person typed, or null for a message that is only what the tool puts in around it. */
    private fun own(p: Map<*, *>): String? {
        val parts = (p["content"] as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.str("text") } ?: listOfNotNull(p.str("content"))
        return parts.filterNot { t -> INJECTED.any { t.trimStart().startsWith(it) } }.joinToString("\n\n").trim().takeIf { it.isNotEmpty() }
    }

    private val EXIT = Regex("(?:exited with code|Exit code:)\\s*(-?\\d+)")
    private val LOCAL = setOf("ollama", "lmstudio", "oss", "llama.cpp", "llamacpp")
    private val INJECTED = listOf("<environment_context", "<user_instructions", "# AGENTS.md instructions", "<permissions", "<skills", "<plugins", "<turn_aborted", "<INSTRUCTIONS")
}
