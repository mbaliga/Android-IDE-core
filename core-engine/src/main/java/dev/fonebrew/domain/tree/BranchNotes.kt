package dev.fonebrew.domain.tree

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.text.Thinking

/** A few words on what one branch came to, kept beside it. [leafId] is how far the branch had got. */
data class BranchNote(val text: String, val leafId: String, /** The model that wrote it; null when it is the branch's own last words. */ val by: String?)

object BranchNotes {
    /** The branch from where it parted to its tip. */
    fun segment(tree: MessageTree, childId: String, leafId: String): List<MessageNode> = tree.pathToRoot(leafId).dropWhile { it.id != childId }

    /** What a small model is asked. The end matters most, so when it is long the middle is what goes. */
    fun question(asked: String?, branch: List<MessageNode>): String = buildString {
        append("Below is one line of a conversation.\n\n")
        asked?.takeIf { it.isNotBlank() }?.let { append("It started from: ").append(it.trim().take(400)).append("\n\n") }
        val said = branch.filter { it.role != Role.SYSTEM && it.content.isNotBlank() }
        val kept = if (said.size <= 6) said else said.take(1) + said.takeLast(5)
        kept.forEach { append(if (it.role == Role.USER) "Person: " else "Answer: ").append(Thinking.answer(it.content).trim().take(700)).append('\n') }
        append("\nIn one or two plain sentences, say what this came to. Only what is written above. Start with the outcome itself.")
    }

    /** With no model to ask: how its last answer begins, in its own words. */
    fun lastWords(branch: List<MessageNode>, leafId: String): BranchNote? {
        val last = branch.lastOrNull { it.role == Role.ASSISTANT && it.content.isNotBlank() } ?: return null
        val plain = dev.fonebrew.domain.markdown.SpeechText.plain(Thinking.answer(last.content)).replace(Regex("\\s+"), " ").trim()
        val two = plain.split(Regex("(?<=[.!?])\\s+")).take(2).joinToString(" ")
        return BranchNote(if (two.length > MOST) two.take(MOST).substringBeforeLast(' ') + "\u2026" else two, leafId, null).takeIf { it.text.isNotBlank() }
    }

    private const val MOST = 240
}
