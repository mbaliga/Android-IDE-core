// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.tree

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.text.Thinking

/**
 * Several voices answer beside each other under one question, and the next question goes on from the question
 * itself, so none of them is on the way to it. A model asked next would not know what was said.
 */
object Voices {
    /** On an answer one of several voices gave: the id of the question they were all asked. */
    const val KEY = "council"
    /** Beside [KEY]: whether these were several models ([MODELS]) or one asked as several ([PERSONAS]). */
    const val KIND = "council.kind"
    /** On the place where a chat was changed over to one, several or personas. */
    const val SWITCH = "interactionSwitch"
    const val SINGLE = "SINGLE"
    const val PERSONAS = "PERSONAS"
    const val MODELS = "MODELS"

    /** Who answers in the chat that ends at [leaf], by what happened in it: [SINGLE], [PERSONAS] or [MODELS]. */
    fun answering(tree: MessageTree, leaf: String): String {
        for (node in tree.pathToRoot(leaf).asReversed()) {
            // A picture, an object or a video is made by one, whoever answers in this chat.
            if (made(node) || node.parentId?.let(tree::node)?.let { Conversations.ASKS_KEY in it.metadata } == true) continue
            node.metadata[SWITCH]?.let { return if (it == PERSONAS || it == MODELS) it else SINGLE }
            val question = node.metadata[KEY] ?: node.id.takeIf { node.role == Role.USER }
                ?: node.parentId.takeIf { "aggregator" in node.metadata } // the voices put together, beside them
            val voices = question?.let { q -> tree.childrenOf(q).filter { it.metadata[KEY] == q } }.orEmpty()
            if (voices.isNotEmpty()) return voices.firstNotNullOfOrNull { it.metadata[KIND] }
                // From before this was written down: as many models as voices.
                ?: if (voices.size > 1 && voices.mapNotNull { it.modelId }.toSet().size == voices.size) MODELS else PERSONAS
            if (node.role == Role.ASSISTANT) return SINGLE
        }
        return SINGLE
    }

    private fun made(n: MessageNode) = Conversations.ASKS_KEY in n.metadata || Conversations.IMAGE_KEY in n.metadata

    private fun asked(path: List<MessageNode>, i: Int) = path[i].role == Role.USER && path.getOrNull(i + 1)?.role == Role.USER

    /** Whether [path] may pass by answers like that at all, which is cheap to see. */
    fun mayBeIn(path: List<MessageNode>): Boolean = path.indices.any { asked(path, it) }

    /** [path] with what the voices said put after the question they were asked, each under its name. The chat itself stays as it is. */
    fun into(path: List<MessageNode>, childrenOf: (String) -> List<MessageNode>): List<MessageNode> = path.flatMapIndexed { i, node ->
        val said = if (!asked(path, i)) emptyList() else childrenOf(node.id).filter { it.metadata[KEY] == node.id }.sortedBy { it.createdAt }
            .mapNotNull { v -> Thinking.answer(v.content).trim().ifEmpty { null }?.let { "${v.metadata["agent"] ?: "One of them"}: $it" } }
        if (said.isEmpty()) listOf(node)
        else listOf(node, MessageNode("voices-${node.id}", node.id, Role.ASSISTANT, said.joinToString("\n\n"), createdAt = node.createdAt + 1))
    }

    /** Where a chat that ends with several voices is opened: at the question, with all of them under it. */
    fun leafFor(tree: MessageTree, leaf: String): String {
        val question = tree.node(leaf)?.metadata?.get(KEY) ?: return leaf
        return if (tree.childrenOf(question).count { it.metadata[KEY] == question } > 1) question else leaf
    }
}
