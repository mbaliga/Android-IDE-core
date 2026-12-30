package dev.fonebrew.data.search

import dev.fonebrew.data.MessageTreeRepository
import dev.fonebrew.data.SessionStore
import dev.fonebrew.data.docs.DocumentStore
import dev.fonebrew.data.search.semantic.SemanticSearchService
import dev.fonebrew.domain.MessageNode
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.ask.Ask
import dev.fonebrew.domain.ask.AskSource
import dev.fonebrew.domain.docs.DocKind
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.docs.DocSection
import dev.fonebrew.domain.docs.ReadDocument
import dev.fonebrew.domain.search.SearchKind
import dev.fonebrew.domain.search.query.QueryParser
import dev.fonebrew.domain.text.Thinking
import dev.fonebrew.domain.tree.MessageTree
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Finds what bears on a question across every chat and every document on this phone. The search index
 * narrows the chats down, then the messages in them are weighed against the documents' passages on
 * one scale. All of it happens here: nothing leaves the phone until a model is asked to answer.
 */
class AskEverything(
    private val repository: MessageTreeRepository,
    private val session: SessionStore,
    private val index: SearchRepository,
    private val documents: DocumentStore,
    private val semantic: () -> SemanticSearchService?,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    suspend fun find(question: String, budget: Int): List<AskSource> = withContext(io) {
        val subject = DocSearch.subject(question)
        val now = System.currentTimeMillis()
        val query = Ask.anyOf(subject)
        val byWords = if (query.isEmpty()) emptyList() else index.search(QueryParser.parse(query, now, zone), now, zone = zone)
        val hits = semantic()?.takeIf { it.isActive }?.fuse(QueryParser.parse(question, now, zone), byWords)?.hits ?: byWords
        val tree = repository.tree()
        val chats = hits.filter { it.doc.kind == SearchKind.TEXT || it.doc.kind == SearchKind.MIXED }.take(CHATS).mapNotNull { hit ->
            chat(tree, hit.doc.id, session.conversationTitles.value[hit.doc.id] ?: hit.doc.title, zone)
        }
        var words = 0
        val papers = documents.documents.value.filter { (words + it.words <= DOCUMENT_WORDS).also { fits -> if (fits) words += it.words } }.mapNotNull { documents.search(it.id) }
        val messages = chats.associate { it.search.docId to it.messageIds }
        DocSearch.bestAcross(chats.map { it.search } + papers, question, budget, Ask.MOST).mapIndexed { i, p ->
            val ids = messages[p.docId]
            AskSource(i + 1, p, chatId = p.docId.takeIf { ids != null }, messageId = ids?.getOrNull(p.section))
        }
    }

    internal class Chat(val search: DocSearch, val messageIds: List<String>)

    companion object {
        private const val CHATS = 12
        /** Reading back more than this at once takes a phone too long; the newest documents come first. */
        private const val DOCUMENT_WORDS = 400_000

        /**
         * A chat with every branch in it, one section for each exchange. A question on its own shares
         * the most words with the same question asked again and answers nothing, so it is only ever
         * read together with the reply it got; one that never got a reply stands alone.
         */
        internal fun chat(tree: MessageTree, rootId: String, title: String, zone: ZoneId): Chat? {
            val said = ArrayList<MessageNode>()
            val next = ArrayDeque(listOfNotNull(tree.node(rootId)))
            while (next.isNotEmpty()) next.removeFirst().let { n -> said += n; next.addAll(tree.childrenOf(n.id)) }
            val replies = said.filter { it.role == Role.ASSISTANT && words(it).isNotEmpty() }
            val replied = replies.mapNotNull { it.parentId }.toSet()
            val alone = said.filter { it.role == Role.USER && it.id !in replied && words(it).isNotEmpty() }
            val kept = (replies + alone).sortedBy { it.createdAt }
            if (kept.isEmpty()) return null
            val day = DateTimeFormatter.ofPattern("d MMM yyyy")
            val sections = kept.map { n ->
                val asked = n.parentId?.takeIf { n.role == Role.ASSISTANT }?.let(tree::node)?.takeIf { it.role == Role.USER }
                DocSection(Instant.ofEpochMilli(n.createdAt).atZone(zone).format(day), listOfNotNull(asked?.let(::words), words(n)).filter { it.isNotEmpty() }.joinToString("\n\n"))
            }
            return Chat(DocSearch(rootId, ReadDocument(title, DocKind.CHAT, sections, sections.size)), kept.map { it.id })
        }

        private fun words(n: MessageNode): String = Thinking.answer(n.content).trim()
    }
}
