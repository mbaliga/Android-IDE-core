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
