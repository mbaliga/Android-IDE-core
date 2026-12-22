package dev.fonebrew.domain.record

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role

/**
 * A run as a chat to carry on. It starts from the last time the run was summarised, because that is what
 * the model that did it still knew. Tools are told in a line each, so the next model knows what was done.
 */
object ChatFromRun {
    const val FROM_KEY = "imported.from"
    const val MODEL_KEY = "imported.model"
    const val RECORD_KEY = "imported.record"

    private class Said(val role: Role, var text: String, val at: Long?, val model: String?)

    /** Empty when the record holds no words to carry on from. */
    fun messages(r: RunRecord, now: Long, idGen: () -> String): List<MessageNode> {
        val said = ArrayList<Said>()
        fun say(role: Role, text: String?, at: Long?, model: String? = null) {
            if (text.isNullOrBlank()) return
            val last = said.lastOrNull()
            // One answer and the tools it used read as one message.
            if (role == Role.ASSISTANT && last?.role == role && last.model == model) last.text += "\n\n" + text.trim() else said += Said(role, text.trim(), at, model)
        }
        var model: String? = null
        for (e in r.entries) when (e.type) {
            RunFormat.RUN -> if (e.text("imported_from") == null && e.text("kind") in setOf(RunKind.AGENT.wire, RunKind.LOOP.wire)) say(Role.USER, e.words("objective")?.text, e.at)
            RunFormat.CONTEXT -> when (e.text("part")) {
                "message" -> if (e.text("name") == RunEvent.FROM_PERSON && e.text("fate") == Fate.INCLUDED.wire) say(Role.USER, e.words("text")?.text, e.at)
                "history", "summary" -> e.words("text")?.text?.takeIf { it.isNotBlank() }?.let { said.clear(); say(Role.SYSTEM, "Summary of what came before:\n\n$it", e.at) }
            }
            RunFormat.MODEL -> if (e.text("role") != RunEvent.HELPER) { model = e.text(RunFormat.REQUEST_MODEL); say(Role.ASSISTANT, e.words("output")?.text, e.at, model) }
            RunFormat.TOOL -> say(Role.ASSISTANT, "[${e.text(RunFormat.TOOL_NAME)}] ${gist(e.words("arguments")?.text.orEmpty())}".takeIf { e.words("arguments")?.text != null }, e.at, model)
            RunFormat.END -> if (r.start?.text("kind") == RunKind.AGENT.wire && r.start?.text("imported_from") == null) say(Role.ASSISTANT, e.words("summary")?.text, e.at, model)
        }
        if (said.none { it.role != Role.SYSTEM }) return emptyList()
        val from = r.start?.text("imported_from") ?: r.start?.text("title").orEmpty()
        val nodes = ArrayList<MessageNode>()
        for ((i, s) in said.withIndex()) {
            nodes += MessageNode(
                id = idGen(), parentId = nodes.lastOrNull()?.id, role = s.role, content = s.text,
                // In order even where a time is missing, and never in the future.
                createdAt = maxOf(minOf(s.at ?: 0, now - said.size + i), nodes.lastOrNull()?.createdAt?.plus(1) ?: 0),
                metadata = buildMap {
                    put(FROM_KEY, from); r.start?.text("id")?.let { put(RECORD_KEY, it) }; s.model?.let { put(MODEL_KEY, it) }
                    if (s.role == Role.SYSTEM) put("summary", "true")
                },
            )
        }
        return nodes
    }

    private fun gist(arguments: String): String {
        val a = if (arguments.startsWith("{")) RunJson.read(arguments) else null
        val v = a?.let { m -> KEYS.firstNotNullOfOrNull { m[it] } }
        return (if (v is List<*>) v.lastOrNull()?.toString().orEmpty() else v?.toString() ?: arguments).lineSequence().firstOrNull().orEmpty().take(200)
    }

    private val KEYS = listOf("cmd", "command", "file_path", "path", "pattern", "query", "url", "description", "prompt")
}
