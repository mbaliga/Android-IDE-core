// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.report

import dev.fonebrew.domain.diff.ChangeSet
import dev.fonebrew.domain.loop.GraphStep
import dev.fonebrew.domain.record.RunFormat
import dev.fonebrew.domain.record.RunRecord

/** The words of a report about something a model made. The person sends it; the app never does. */
object AnswerReport {
    /** Android refuses to hand a very long text to another app, so a report never gets near that. */
    const val MOST = 50_000

    data class Made(val words: String, val model: String?)

    fun body(why: String, model: String?, words: String): String = buildString {
        appendLine("Fonebrew output report")
        appendLine("Why: $why")
        model?.takeIf { it.isNotBlank() }?.let { appendLine("Model: $it") }
        appendLine()
        val said = words.trim()
        when {
            said.isEmpty() -> append("The answer has no words in it. If it is a picture, a video or a 3D object, add it or a screenshot of it here.")
            said.length > MOST -> { append(whole(said)); append("\n\nOnly the start is here, because the rest is too long to send.") }
            else -> append(said)
        }
    }

    /** What an agent said it did, and every line it wants to change or has changed. */
    fun ofChanges(said: String?, changes: ChangeSet, model: String?): Made =
        Made(listOfNotNull(said, changes.unifiedDiff()).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n"), model)

    /** What the models wrote in a run of a loop. What a tool brought back is not theirs. */
    fun ofSteps(steps: List<GraphStep>): Made {
        val theirs = steps.filter { !it.isTool && it.output.isNotBlank() }
        return Made(theirs.joinToString("\n\n") { "${it.role}:\n${it.output.trim()}" }, theirs.mapNotNull { it.model }.named())
    }

    /** What the models wrote in a kept run: their answers, the changes they made and their closing words, without what they were given to read. */
    fun ofRecord(r: RunRecord): Made = Made(
        r.entries.mapNotNull { e ->
            when (e.type) {
                RunFormat.MODEL -> e.words("output")?.text
                RunFormat.FILE -> e.words("diff")?.text?.let { d -> listOfNotNull(e.text("path"), d).joinToString("\n") }
                RunFormat.END -> e.words("summary")?.text
                else -> null
            }?.trim()?.ifEmpty { null }
        }.distinct().joinToString("\n\n"),
        r.entries.filter { it.type == RunFormat.MODEL }.mapNotNull { it.text(RunFormat.REQUEST_MODEL) }.named(),
    )

    private fun List<String>.named(): String? = distinct().joinToString(", ").ifEmpty { null }

    /** Never ends in half of a character that takes two. */
    private fun whole(s: String): String = s.take(MOST).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
}
