package dev.fonebrew.domain.tree

import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role

/**
 * Groups the append-only tree by root into conversations for the map view. The
 * storage stays one tree (handoff §2) — a conversation is just the subtree under
 * one parentless node, which is what "new chat" creates. Pure, tested.
 */
object Conversations {

    data class Summary(
        val rootId: String,
        val title: String,
        /** Distinct models that produced turns in this conversation, in first-use order. */
        val modelIds: List<String>,
        val lastUpdatedAt: Long,
        val nodeCount: Int,
        /** The tip of the most recent branch — where "open" lands. */
        val latestLeafId: String,
        /** True if any turn in the conversation is a generated image (for the Text-only filter). */
        val hasImage: Boolean = false,
        /** Epoch millis of the earliest turn — the chat's creation time (drives a CREATED sort). */
        val createdMillis: Long = 0L,
        /** Number of leaf tips in the subtree — a linear chat is 1; each live fork adds one
         *  (drives a MOST_BRANCHED sort). Computed from the tree, never fabricated. */
        val branchCount: Int = 1,
        /** True if any non-image turn carries text — for contains-semantics kind filtering
         *  (a chat can be BOTH text and image). */
        val hasText: Boolean = true,
    )

    /** One summary per root, newest activity first. */
    fun summarize(tree: MessageTree): List<Summary> =
        tree.roots().map { root ->
            val nodes = subtree(tree, root.id)
            Summary(
                rootId = root.id,
                title = titleOf(nodes),
                modelIds = nodes.sortedBy { it.createdAt }.mapNotNull { it.modelId }.distinct(),
                lastUpdatedAt = nodes.maxOf { it.createdAt },
                nodeCount = nodes.size,
                latestLeafId = tree.descendToLeaf(root.id) ?: root.id,
                hasImage = nodes.any { it.metadata.containsKey(IMAGE_KEY) },
                createdMillis = nodes.minOf { it.createdAt },
                branchCount = nodes.count { tree.childrenOf(it.id).isEmpty() }.coerceAtLeast(1),
                hasText = nodes.any { !it.metadata.containsKey(IMAGE_KEY) },
            )
        }.sortedByDescending { it.lastUpdatedAt }

    /** The root of the conversation containing [nodeId], or null if unknown. */
    fun rootOf(tree: MessageTree, nodeId: String): String? =
        tree.pathToRoot(nodeId).firstOrNull()?.id

    /** Metadata key marking a turn whose payload is a generated image file. */
    const val IMAGE_KEY = "image"

    /** On a question that wasn't for the chat's model: what was asked to answer it, one of the ASKS_ values. */
    const val ASKS_KEY = "asks"
    const val ASKS_IMAGE = "image"
    const val ASKS_OBJECT = "object3d"
    const val ASKS_VIDEO = "video"

    /** Metadata key a conversation's ROOT may carry to name itself. Minted once at insert, like every
     *  node key (the tree is append-only, so a title is never added or changed afterward). Absent on
     *  every ordinary chat, whose title stays "the first words of its opening ask"; the relayed
     *  Wrist conversation ([dev.fonebrew.data.watch.WristConversation]) is the one writer today. */
    const val TITLE_KEY = "conversation.title"

    /** Metadata key for user-node attachments — a JSON array of {path, mime}
     *  (see [Attachments]). Path-only in v1: no width/height/kind fields. */
    const val ATTACHMENTS_KEY = "attachments"

    /** "true" on a user turn that was spoken in voice mode. */
    const val SPOKEN_KEY = "spoken"

    /** Metadata key for W2 web-search result sources on an assistant node — a JSON array of
     *  {title, url} (see [Sources]). Present only when the provider's server-side search tool
     *  actually returned at least one source that turn. */
    const val SOURCES_KEY = "sources"

    /** Metadata key marking a turn where server-side web search was allowed (W2) — set
     *  whenever the composer's globe toggle was on for that turn, regardless of whether the
     *  model actually used it or any source came back. That "the model was allowed to search"
     *  fact is itself the watched-object event worth recording, not just realized search use. */
    const val WEB_SEARCH_KEY = "webSearch"

    /** Metadata key marking a turn where the provider's server-side search loop paused
     *  mid-turn (W2 — e.g. Anthropic's `stop_reason:"pause_turn"` hitting its round cap). */
    const val SEARCH_PAUSED_KEY = "searchPaused"

    /** On an answer cut off because the app was closed while it was being written. */
    const val INTERRUPTED_KEY = "interrupted"

    /** On an answer that used a provider's free allowance: who was asked and why, in a sentence. */
    const val FREE_KEY = "freeAllowance"

    /** On an answer from a model that this phone chose: who chose, whom, and why, in a sentence. */
    const val CHOSEN_KEY = "chosenBy"

    /**
     * Every image turn in the tree, newest first — "browse images" is a filter
     * over nodes (redesign §6), not a separate store.
     */
    fun imageNodes(tree: MessageTree): List<MessageNode> =
        tree.roots()
            .flatMap { subtree(tree, it.id) }
            .filter { it.metadata.containsKey(IMAGE_KEY) }
            .sortedByDescending { it.createdAt }

    private fun subtree(tree: MessageTree, rootId: String): List<MessageNode> {
        val out = mutableListOf<MessageNode>()
        fun walk(node: MessageNode) {
            out += node
            tree.childrenOf(node.id).forEach(::walk)
        }
        tree.node(rootId)?.let(::walk)
        return out
    }

    private const val TITLE_WORDS = 8

    /** First words of the first user turn (a conversation is named by its opening ask). */
    private fun titleOf(nodes: List<MessageNode>): String {
        // A root that named itself at insert time wins; every other conversation falls through unchanged.
        nodes.firstOrNull { it.isRoot }?.metadata?.get(TITLE_KEY)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val opening = nodes.asSequence()
            .filter { it.role == Role.USER }
            .minByOrNull { it.createdAt }
            ?: nodes.minByOrNull { it.createdAt }
        val text = opening?.content.orEmpty().trim()
        if (text.isEmpty()) return "Untitled"
        val words = text.split(Regex("\\s+"))
        return words.take(TITLE_WORDS).joinToString(" ") +
            if (words.size > TITLE_WORDS) "…" else ""
    }
}
