package dev.fonebrew.domain.text

/**
 * Some models write out their reasoning between `<think>` tags before they answer. It is kept in the
 * record as they wrote it; this separates it from the answer wherever only the answer is wanted.
 */
data class Thinking(val thought: String, val answer: String, /** Still inside the tags: no answer yet. */ val open: Boolean) {
    companion object {
        private const val OPEN = "<think>"
        private const val SHUT = "</think>"

        fun split(text: String): Thinking {
            val start = text.trimStart()
            val opened = start.startsWith(OPEN)
            val shut = text.indexOf(SHUT)
            return when {
                // Some templates open the tag in the prompt, so only the closing one is in the reply.
                shut >= 0 && (opened || text.indexOf(OPEN).let { it < 0 || it < shut }) && (opened || OPEN !in text) ->
                    Thinking(text.substring(0, shut).trim().removePrefix(OPEN).trim(), text.substring(shut + SHUT.length).trimStart(), false)
                opened -> Thinking(start.removePrefix(OPEN).trim(), "", true)
                else -> Thinking("", text, false)
            }
        }

        /** What the model answered, without how it got there. */
        fun answer(text: String): String = split(text).answer
    }
}
