package dev.fonebrew.domain.agent

import dev.fonebrew.domain.drift.ActKind

/**
 * The plain-text tool protocol. A model asks for a tool with one block per call:
 *
 * ```
 * <<<TOOL name>>>
 * key: value
 * ---            (only for a tool that takes a body)
 * raw body
 * <<<END>>>
 * ```
 *
 * [ToolCallParser] only splits blocks into [RawCall]s; [ToolRegistry] validates them against the
 * registered [ToolSpec]s. Neither ever throws on model output. Pure.
 */
data class RawCall(val index: Int, val name: String, val args: Map<String, String>, val body: String?)

/** Why a block could not become a call. [message] is short and goes back to the model verbatim. */
data class ToolError(val index: Int, val tool: String?, val message: String)

data class ParsedTurn(val calls: List<RawCall>, val errors: List<ToolError>) {
    val isEmpty: Boolean get() = calls.isEmpty() && errors.isEmpty()
}

object ToolCallParser {
    const val OPEN = "<<<TOOL"
    const val END = "<<<END>>>"
    // Some models write the call the way they were taught elsewhere: name(), or name(path: a, end: 3).
    private val HEADER = Regex("^<<<TOOL\\s+([A-Za-z0-9_]{1,40})\\s*(?:\\(([^()]*)\\))?\\s*>>>\\s*$")
    // And some leave marks off the end of it. Nothing a file would hold looks like this.
    private val ENDS = Regex("^<{0,3}\\s*/?END\\s*>{2,3}$")

    /** Whether [line] ends a block. */
    fun endsBlock(line: String): Boolean = line.trim().let { it == END || (it.length in 5..12 && ENDS.matches(it)) }

    private val INLINE = Regex("([A-Za-z_][A-Za-z0-9_]{0,30})\\s*[:=]\\s*(\"[^\"]*\"|'[^']*'|[^,]*)")
    private val KEY = Regex("^([A-Za-z_][A-Za-z0-9_]{0,30})\\s*:\\s?(.*)$")

    fun parse(modelText: String): ParsedTurn {
        val lines = modelText.replace("\r\n", "\n").split('\n')
        val calls = mutableListOf<RawCall>()
        val errors = mutableListOf<ToolError>()
        var i = 0
        var block = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (!line.startsWith(OPEN)) { i++; continue }
            val idx = block++
            val m = HEADER.matchEntire(line)
            // Find the terminator even for a bad header so one bad block cannot swallow the next.
            var j = i + 1
            while (j < lines.size && !endsBlock(lines[j])) {
                if (lines[j].trim().startsWith(OPEN)) break
                j++
            }
            val closed = j < lines.size && endsBlock(lines[j])
            if (m == null) {
                errors += ToolError(idx, null, "malformed block header; write <<<TOOL name>>>")
                i = if (closed) j + 1 else j
                continue
            }
            val name = m.groupValues[1]
            if (!closed) {
                errors += ToolError(idx, name, "block for $name was never closed with $END (reply truncated?); nothing was run")
                i = j
                continue
            }
            val inner = lines.subList(i + 1, j)
            val sep = inner.indexOfFirst { it.trim() == "---" }
            val head = if (sep >= 0) inner.subList(0, sep) else inner
            val body = if (sep >= 0) inner.subList(sep + 1, inner.size).joinToString("\n") else null
            val args = LinkedHashMap<String, String>()
            var bad: String? = null
            for (kv in INLINE.findAll(m.groupValues[2])) args[kv.groupValues[1]] = kv.groupValues[2].trim().trim('"', '\'')
            for (h in head) {
                if (h.isBlank()) continue
                val km = KEY.matchEntire(h)
                if (km == null) { bad = "argument line is not 'key: value': ${h.take(60)}"; break }
                val key = km.groupValues[1]
                if (key in args) { bad = "argument '$key' given twice"; break }
                args[key] = km.groupValues[2].trim()
            }
            if (bad != null) errors += ToolError(idx, name, bad) else calls += RawCall(idx, name, args, body)
            i = j + 1
        }
        return ParsedTurn(calls, errors)
    }
}

/** What a tool may do. Declared per tool; the consent policy is per class. */
enum class SideEffect { READ_LOCAL, WRITE_LOCAL, NETWORK, DESTRUCTIVE }

enum class ParamType { TEXT, INT }

data class ParamSpec(val name: String, val type: ParamType = ParamType.TEXT, val required: Boolean = true, val doc: String = "")

/** Validated arguments handed to a tool. */
data class ToolArgs(val text: Map<String, String>, val ints: Map<String, Int>, val body: String?) {
    fun text(name: String): String = text[name].orEmpty()
    fun int(name: String): Int? = ints[name]
}

/** What a tool wrote: [before] null for a new file, [after] null for a deleted one. */
data class Wrote(val path: String, val before: String?, val after: String?)

/** A tool's result. [ok] false = a tool error fed back to the model. [data] is the untrusted payload. */
data class ToolResult(
    val ok: Boolean, val summary: String, val data: String = "", val wrote: Wrote? = null, val committed: String? = null,
    /** The app's own word on what usually comes next. Shown to the model outside the result, because a result is only data. */
    val next: String? = null,
    /** After a call that went wrong: the tool that will do instead. A model held to a grammar can't pick the first one again until that one has worked. */
    val instead: String? = null,
    /** The model did something it had already done, so its next answer should be allowed to differ more. */
    val again: Boolean = false,
) {
    companion object {
        fun ok(summary: String, data: String = "", wrote: Wrote? = null, committed: String? = null, next: String? = null, again: Boolean = false) =
            ToolResult(true, summary, data, wrote, committed, next, again = again)
        fun error(message: String, data: String = message, next: String? = null, instead: String? = null, again: Boolean = false) =
            ToolResult(false, message, data, next = next, instead = instead, again = again)
    }
}

class ToolSpec(
    val name: String,
    val effect: SideEffect,
    val doc: String,
    val params: List<ParamSpec> = emptyList(),
    val takesBody: Boolean = false,
    /** Ends the run after this call (finish). */
    val terminal: Boolean = false,
    /** What a call to it counts as when the run's course is watched. */
    val kind: ActKind = if (effect == SideEffect.READ_LOCAL) ActKind.READ else ActKind.OTHER,
    /** What goes inside the block, written out once, for a model that copies better than it reads. */
    val sample: String? = null,
    /** A line the body has to have in it, between its two halves. */
    val bodySplit: String? = null,
    /** Whether something has happened in this run that a standing yes to this tool didn't cover, so that this call is asked for. */
    val askAgain: () -> Boolean = { false },
    /** What the person should see when a call to it is asked for, when the call itself doesn't show it. */
    val asking: suspend (ToolArgs) -> Asking? = { null },
    /** Lets go of what the last call printed. Said when the person keeps it on the phone, so that no later answer can quote it. */
    val forget: () -> Unit = {},
    val execute: suspend (ToolArgs) -> ToolResult,
)

/** Per-class consent: what the loop does before running a tool of that class. */
enum class Consent { AUTO, PER_CALL, DENY }

data class ConsentPolicy(
    val readLocal: Consent = Consent.AUTO,
    val writeLocal: Consent = Consent.PER_CALL,
    val network: Consent = Consent.PER_CALL,
    val destructive: Consent = Consent.DENY,
    /** Tools the person allowed for the whole of this run when they started it. By name, never by class. */
    val allowedForRun: Set<String> = emptySet(),
) {
    fun forEffect(e: SideEffect): Consent = when (e) {
        SideEffect.READ_LOCAL -> readLocal
        SideEffect.WRITE_LOCAL -> writeLocal
        SideEffect.NETWORK -> network
        SideEffect.DESTRUCTIVE -> destructive
    }
}

/** [what] is what will happen, in full: where to, and with what. [why] is why it is asked, or what a yes lets in. */
data class Asking(val what: String? = null, val why: String? = null)

/**
 * [detail] is what the call carries, whole: the command itself, the new text of a file, the commit message.
 * [asking] is what the tool adds to that from what it knows about the project.
 */
data class ConsentRequest(val tool: String, val effect: SideEffect, val argsSummary: String, val detail: String? = null, val asking: Asking? = null)

/** Asked once per call for a [Consent.PER_CALL] tool. The default refuses everything. */
fun interface ConsentGate {
    suspend fun approve(request: ConsentRequest): Boolean

    companion object { val DENY_ALL = ConsentGate { false } }
}

class ToolRegistry {
    private val specs = LinkedHashMap<String, ToolSpec>()

    fun register(spec: ToolSpec): ToolRegistry {
        require(Regex("[A-Za-z0-9_]{1,40}").matches(spec.name)) { "bad tool name" }
        require(spec.name !in specs) { "tool already registered: ${spec.name}" }
        specs[spec.name] = spec
        return this
    }

    fun get(name: String): ToolSpec? = specs[name]
    val all: List<ToolSpec> get() = specs.values.toList()

    sealed interface Validated {
        data class Ok(val spec: ToolSpec, val args: ToolArgs) : Validated
        data class Bad(val message: String) : Validated
    }

    /**
     * Puts what the model wrote where it belongs, when there is only one place it can go: words in a body
     * for a tool that takes one argument, or an argument where the body should be. Anything less certain
     * is left as it is, for [validate] to send back.
     */
    fun settle(call: RawCall): RawCall {
        val spec = specs[call.name] ?: return call
        val known = spec.params.map { it.name }.toSet()
        val missing = spec.params.filter { it.required && call.args[it.name].isNullOrEmpty() }
        val strange = call.args.keys.filter { it !in known }
        return when {
            !spec.takesBody && call.body != null && call.body.isBlank() -> call.copy(body = null)
            !spec.takesBody && call.body != null && strange.isEmpty() && missing.size == 1 && missing[0].type == ParamType.TEXT ->
                call.copy(args = call.args + (missing[0].name to call.body.trim().replace(Regex("\\s*\\n\\s*"), " ")), body = null)
            spec.takesBody && call.body == null && strange.size == 1 && missing.isEmpty() ->
                call.copy(args = call.args - strange[0], body = call.args.getValue(strange[0]))
            !spec.takesBody && call.body == null && strange.size == 1 && missing.size == 1 && missing[0].type == ParamType.TEXT ->
                call.copy(args = (call.args - strange[0]) + (missing[0].name to call.args.getValue(strange[0])))
            else -> call
        }
    }

    /** Never throws: unknown tools, missing/unknown/ill-typed arguments and body mismatches are [Validated.Bad]. */
    fun validate(call: RawCall): Validated {
        val spec = specs[call.name]
            ?: return Validated.Bad("unknown tool '${call.name}'; available: ${specs.keys.joinToString(", ")}")
        val known = spec.params.map { it.name }.toSet()
        call.args.keys.firstOrNull { it !in known }?.let {
            return Validated.Bad("${spec.name}: unknown argument '$it'")
        }
        val text = LinkedHashMap<String, String>()
        val ints = LinkedHashMap<String, Int>()
        for (p in spec.params) {
            val v = call.args[p.name]
            if (v == null || v.isEmpty()) {
                if (p.required) return Validated.Bad("${spec.name}: missing argument '${p.name}'")
                continue
            }
            when (p.type) {
                ParamType.TEXT -> text[p.name] = v
                ParamType.INT -> ints[p.name] = v.toIntOrNull()?.takeIf { it in 0..10_000_000 }
                    ?: return Validated.Bad("${spec.name}: '${p.name}' must be a whole number")
            }
        }
        if (spec.takesBody && call.body == null) return Validated.Bad("${spec.name}: missing '---' line and body")
        if (!spec.takesBody && call.body != null) return Validated.Bad("${spec.name}: takes no body")
        return Validated.Ok(spec, ToolArgs(text, ints, call.body))
    }

    /** The tool list for the system prompt. */
    fun describe(): String = all.joinToString("\n") { s ->
        val ps = s.params.joinToString(", ") { it.name + if (it.required) "" else "?" } + if (s.takesBody) ", body" else ""
        "- ${s.name}($ps): ${s.doc}"
    }

    /** The same list with each tool's block written out, for a model that needs to see one. */
    fun describeWithSamples(): String = all.joinToString("\n\n") { s ->
        val optional = s.params.filter { !it.required }.takeIf { it.isNotEmpty() }?.joinToString(", ", " You can add: ") { it.name }.orEmpty()
        "${s.name}: ${s.doc}.$optional\n${ToolCallParser.OPEN} ${s.name}>>>\n${s.sample?.let { "$it\n" }.orEmpty()}${ToolCallParser.END}"
    }
}
