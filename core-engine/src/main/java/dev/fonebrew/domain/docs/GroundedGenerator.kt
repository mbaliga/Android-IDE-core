package dev.fonebrew.domain.docs

import dev.fonebrew.domain.council.Generator
import dev.fonebrew.domain.loop.StreamingGenerator

/**
 * Gives a loop step the passages it needs before its model answers. The passages come from the
 * places the step was given, then from the rest of the document where its words match, so a step
 * works from the document itself and not from an earlier summary of it.
 */
class GroundedGenerator(
    private val inner: Generator,
    private val search: DocSearch,
    private val sections: Set<Int>,
    private val budget: Int,
    /** What the loop is for: it steers the search along with the step's own instruction. */
    private val goal: String,
) : StreamingGenerator {
    override suspend fun stream(system: String, user: String, onDelta: suspend (String) -> Unit): String {
        val asked = prompt(system, user)
        return if (inner is StreamingGenerator) inner.stream(system, asked, onDelta) else inner.complete(system, asked)
    }

    internal fun prompt(system: String, user: String): String {
        val passages = DocSearch.select(listOf(search), "$goal $system", budget, mapOf(search.docId to sections))
        if (passages.isEmpty()) return user
        return "Work from these passages of \"${search.document.title}\". Name the place each fact comes from in brackets, like (${passages.first().label}). " +
            "Where they say nothing, say that and do not fill it in.\n\n${Grounding.block(passages)}\n\n$user"
    }
}
