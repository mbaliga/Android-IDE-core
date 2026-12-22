package dev.fonebrew.domain.agent

import dev.fonebrew.domain.Role

/**
 * Keeps a long run inside what the model can hold. The instructions, the objective and the newest exchange
 * always go in whole. Older results are the first to go, leaving one line that says what they were, so the
 * model can ask for one again; then the bodies it wrote itself; then whole old exchanges.
 */
object AgentMemory {
    data class Fitted(val messages: List<AgentMessage>, val leftOut: List<String>)

    private val RESULT = Regex("(<<<RESULT [^\\n]*>>>)\\n.*?\\n<<<END_RESULT>>>", RegexOption.DOT_MATCHES_ALL)
    private const val GONE = "[left out to save room; ask again if you need it]"

    fun fit(messages: List<AgentMessage>, maxChars: Int): Fitted {
        if (messages.sumOf { it.text.length.toLong() } <= maxChars) return Fitted(messages, emptyList())
        val out = messages.toMutableList()
        val left = ArrayList<String>()
        // 0 instructions, 1 objective, the last two the newest exchange.
        val old = 2 until (messages.size - 2).coerceAtLeast(2)
        fun size() = out.sumOf { it.text.length.toLong() }
        for (i in old) {
            if (size() <= maxChars) return Fitted(out, left)
            val m = out[i]
            val short = if (m.role == Role.USER) RESULT.replace(m.text) { r ->
                left += r.groupValues[1].removePrefix("<<<RESULT ").removeSuffix(">>>")
                "${r.groupValues[1]}\n$GONE\n<<<END_RESULT>>>"
            } else withoutBodies(m.text)
            out[i] = m.copy(text = short)
        }
        val dropped = old.toMutableList()
        while (size() > maxChars && dropped.size >= 2) {
            val i = dropped.removeAt(0); val j = dropped.removeAt(0)
            out[i] = out[i].copy(text = ""); out[j] = out[j].copy(text = "")
        }
        val kept = out.filter { it.text.isNotEmpty() }
        val gone = out.size - kept.size
        if (gone == 0) return Fitted(kept, left)
        left += "$gone earlier messages"
        return Fitted(kept.mapIndexed { i, m -> if (i == 1) m.copy(text = m.text + "\n[The first ${gone / 2} steps are left out to save room.]\n") else m }, left)
    }

    private fun withoutBodies(reply: String): String {
        val keep = ArrayList<String>()
        var skipping = false
        for (line in reply.split('\n')) {
            val t = line.trim()
            if (t == ToolCallParser.END) skipping = false
            if (!skipping) keep += line
            if (t == "---" && !skipping) { skipping = true; keep += "[the text you wrote is left out to save room]" }
        }
        return keep.joinToString("\n")
    }
}
