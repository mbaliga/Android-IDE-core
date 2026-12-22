package dev.fonebrew.domain.ask

import dev.fonebrew.domain.docs.Passage

/** One place an answer was read from. Its number is how the answer points at it. */
data class AskSource(
    val number: Int,
    val passage: Passage,
    /** The chat it is from, and the message in it; null for a document. */
    val chatId: String? = null,
    val messageId: String? = null,
)

/** Asking everything you have, in plain words. Pure: what to ask, and what the answer pointed at. */
object Ask {
    /** At most this many places go in front of the model. */
    const val MOST = 8

    const val SYSTEM =
        "Answer the question using only the numbered notes, which come from the person's own chats and documents. " +
            "After each fact, put the number of the note it came from in square brackets, like [1]. " +
            "If the notes don't hold the answer, say that plainly and stop. Keep it short."

    /** Worth offering an answer for: a few words with a subject, or something that ends in a question mark. */
    fun worthAnswering(text: String, subject: List<String>): Boolean {
        val asked = text.trim()
        return subject.isNotEmpty() && (asked.endsWith("?") || asked.split(Regex("\\s+")).size >= 3)
    }

    /** A search for any of the question's own words. The search itself reads "or" and "not" as commands. */
    fun anyOf(subject: List<String>): String = subject.filterNot { it in COMMANDS }.joinToString(" OR ")

    fun prompt(question: String, sources: List<AskSource>): String = buildString {
        for (s in sources) {
            append("[").append(s.number).append("] ").append(s.passage.docTitle).append(", ").append(s.passage.label).append("\n")
            append(s.passage.text.trim()).append("\n\n")
        }
        append("Question: ").append(question.trim())
    }

    /** The sources an answer names, in the order it names them. A number that was never given is ignored. */
    fun named(answer: String, sources: List<AskSource>): List<AskSource> =
        CITED.findAll(answer).flatMap { m -> NUMBER.findAll(m.value).map { it.value.toIntOrNull() } }
            .mapNotNull { n -> sources.firstOrNull { it.number == n } }.distinct().toList()

    private val COMMANDS = setOf("or", "and", "not")
    private val CITED = Regex("\\[\\s*\\d{1,2}(\\s*,\\s*\\d{1,2})*\\s*]")
    private val NUMBER = Regex("\\d+")
}
