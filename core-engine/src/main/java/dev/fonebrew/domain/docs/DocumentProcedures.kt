// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.docs

/** A set of numbered steps a document lays out, under the words that stand over it. */
data class Procedure(val name: String, val steps: List<Step>) {
    /** [section] is where in the document the step stands. */
    data class Step(val text: String, val section: Int)

    val sections: List<Int> get() = steps.map { it.section }.distinct()
}

/**
 * Finds the procedures a document describes by the way it numbers them: 1, 2, 3 in order, or Step 1, Step 2.
 * No model is asked, so what comes out is the document's own words in the document's own order. A procedure
 * written as plain sentences isn't found this way; the planner reads for those.
 */
object DocumentProcedures {
    private const val LEAST_STEPS = 3
    const val MOST = 40

    fun find(document: ReadDocument): List<Procedure> {
        val found = ArrayList<Procedure>()
        var title = ""
        var steps = ArrayList<Procedure.Step>()
        var name = ""
        var open = false // whether a line without a number still belongs to the last step

        fun close() {
            if (steps.size >= LEAST_STEPS && steps.count { tellsWhatToDo(it.text) } * 2 > steps.size) found += Procedure(name.ifEmpty { "Steps from ${document.title}" }, steps)
            steps = ArrayList(); open = false
        }

        document.sections.forEachIndexed { at, section ->
            // Outside pages and slides a section's label is a heading, and often the procedure's name.
            if (!document.kind.labelsArePlaces && section.label.isNotBlank()) { close(); title = section.label.trim() }
            for (raw in section.text.lineSequence()) {
                val line = raw.trim()
                val m = NUMBERED.matchEntire(line)
                val n = m?.groupValues?.get(1)?.toIntOrNull()
                when {
                    line.isEmpty() -> open = false
                    n == 1 -> { close(); name = title; steps += Procedure.Step(m.groupValues[2].trim(), at); open = true }
                    n != null && steps.isNotEmpty() && n == steps.size + 1 -> { steps += Procedure.Step(m.groupValues[2].trim(), at); open = true }
                    open && !(line.length < 60 && line.endsWith(':')) -> steps[steps.lastIndex] = steps.last().let { it.copy(text = "${it.text} $line") }
                    else -> { close(); if (line.length in 3..80 && line.last() !in ".,;") title = line.trim('#', '*', ':', ' ') }
                }
            }
            if (document.kind.labelsArePlaces) open = false // a page ends in the middle of things; the next number carries on
        }
        close()
        return found.distinctBy { p -> p.steps.map { it.text } }.take(MOST)
    }

    /** The procedure as a loop that carries out its steps as written and then checks that none was skipped. */
    fun loop(p: Procedure): ProposedLoop {
        val groups = p.steps.chunked((p.steps.size + DocumentLoopPlanner.MAX_STEPS - 1) / DocumentLoopPlanner.MAX_STEPS)
        var n = 0
        return ProposedLoop(
            name = p.name.take(60), goal = "Carry out “${p.name}” as the document sets it out.",
            steps = groups.map { group ->
                val first = n + 1
                n += group.size
                ProposedLoop.Step(
                    name = firstWords(group.first().text),
                    instruction = (if (group.size == 1) "Do step $first of “${p.name}”: " else "Do steps $first to $n of “${p.name}”: ") + group.joinToString(" ") { it.text.trimEnd('.') + "." },
                    sections = group.map { it.section }.distinct(),
                )
            },
            check = "Every one of the ${p.steps.size} steps was carried out, in order, and nothing was added that the document doesn't say.",
        )
    }

    private fun firstWords(text: String) = text.split(Regex("\\s+")).take(4).joinToString(" ").trimEnd('.', ',', ':', ';').take(40)

    /** A line in a table of contents or a list of names is numbered too, and tells nobody to do anything. */
    private fun tellsWhatToDo(text: String) = text.split(Regex("\\s+")).size >= 3 && !Regex(".*[.\\s]\\s*\\d{1,4}").matches(text)

    private val DocKind.labelsArePlaces get() = this == DocKind.PDF || this == DocKind.SLIDES || this == DocKind.SHEET || this == DocKind.CHAT || this == DocKind.IMAGE
    private val NUMBERED = Regex("(?i)(?:step\\s+)?(\\d{1,2})\\s*[.):]\\s*(\\S.*)")
}
