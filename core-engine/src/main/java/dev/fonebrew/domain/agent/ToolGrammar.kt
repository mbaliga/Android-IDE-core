package dev.fonebrew.domain.agent

/**
 * The tool blocks written down as a grammar (llama.cpp's GBNF), so that a model on this phone can only
 * answer with a block that reads back: a few words if it wants them, then one call to one of the tools it
 * really has. It fixes the shape, not the choice; whether the call makes sense is still the model's doing.
 */
object ToolGrammar {
    /** Lines a model may use to say what it is about to do. */
    const val WORDS_FIRST = 4

    /** [without] names tools that aren't offered this turn. */
    fun of(registry: ToolRegistry, without: Set<String> = emptySet()): String = buildString {
        val tools = registry.all.filter { it.name !in without }
        require(tools.isNotEmpty()) { "no tools" }
        append("root ::= ").append("(word \"\\n\"?)? ".repeat(WORDS_FIRST)).append("(").append(tools.indices.joinToString(" | ") { "t$it" }).append(")\n")
        append("word ::= [^<\\n] [^\\n]* \"\\n\"\n")
        append("text ::= [^ \\t\\r\\n] [^\\r\\n]*\n")
        append("whole ::= [0-9] [0-9]? [0-9]? [0-9]? [0-9]? [0-9]?\n")
        // A line of a body can start with one or two of the block's own marks, never with three.
        append("line ::= ([^<\\r\\n] [^\\r\\n]*)? \"\\n\" | \"<\" ([^<\\r\\n] [^\\r\\n]*)? \"\\n\" | \"<<\" ([^<\\r\\n] [^\\r\\n]*)? \"\\n\"\n")
        append("full ::= [^< \\t\\r\\n] [^\\r\\n]* \"\\n\"\n")
        tools.forEachIndexed { i, t ->
            append("t$i ::= ").append(quoted("${ToolCallParser.OPEN} ${t.name}>>>\n"))
            for (p in t.params) {
                val value = if (p.type == ParamType.INT) "whole" else "text"
                val one = quoted("${p.name}: ") + " $value \"\\n\""
                append(' ').append(if (p.required) one else "($one)?")
            }
            if (t.takesBody) {
                append(' ').append(quoted("---\n"))
                append(if (t.bodySplit == null) " line* full line*" else " line* full line* ${quoted(t.bodySplit + "\n")} line*")
            }
            append(' ').append(quoted(ToolCallParser.END)).append('\n')
        }
    }

    private fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
}
