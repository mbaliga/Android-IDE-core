package dev.fonebrew.domain.docs

import dev.fonebrew.domain.search.Segmenter
import dev.fonebrew.domain.search.Stemmer
import kotlin.math.ln

/** A stretch of a document short enough to hand a model, and the place it came from. */
data class Passage(
    val docId: String,
    val docTitle: String,
    /** Index into [ReadDocument.sections]. */
    val section: Int,
    val label: String,
    val text: String,
    /** Where it falls in the document, so passages can be put back in reading order. */
    val order: Int,
)

/**
 * Finds the passages of a document that answer a question, by the words they share (BM25, the same
 * measure search engines rank pages by). It needs no second model and no network, so it works the
 * moment a document is added. It matches words and not meanings: a question that shares no words
 * with the document gets a spread across it instead.
 */
class DocSearch(val docId: String, val document: ReadDocument) {

    private class Entry(val passage: Passage, val counts: Map<String, Int>, val length: Int)

    private val entries: List<Entry>
    private val seenIn = HashMap<String, Int>()
    private val averageLength: Double

    init {
        val list = ArrayList<Entry>()
        document.sections.forEachIndexed { i, s ->
            for (chunk in chunks(s.text)) {
                val tokens = tokens(chunk)
                val counts = HashMap<String, Int>()
                for (t in tokens) counts[t] = (counts[t] ?: 0) + 1
                // A heading says what a passage is about, so its words count twice over.
                for (t in tokens(s.label)) counts[t] = (counts[t] ?: 0) + 2
                for (t in counts.keys) seenIn[t] = (seenIn[t] ?: 0) + 1
                list += Entry(Passage(docId, document.title, i, s.label, chunk, list.size), counts, tokens.size)
            }
        }
        entries = list
        averageLength = if (list.isEmpty()) 1.0 else list.sumOf { it.length }.toDouble() / list.size
    }

    val passages: List<Passage> get() = entries.map { it.passage }
    val tokens: Int by lazy { entries.sumOf { cost(it.passage) } }

    /** Best first. [within] limits it to some sections; an empty set means the whole document. */
    fun ranked(query: String, within: Set<Int> = emptySet()): List<Pair<Passage, Double>> {
        val terms = tokens(query).filterNot { it in COMMON }.distinct()
        val places = placesNamed(query)
        return entries.asSequence()
            .filter { within.isEmpty() || it.passage.section in within }
            .map { e -> e.passage to score(e, terms) + if (e.passage.section in places) PLACE_BONUS else 0.0 }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Passage, Double>> { it.second }.thenBy { it.first.order })
            .toList()
    }

    private fun score(e: Entry, terms: List<String>): Double = terms.sumOf { t ->
        val n = e.counts[t] ?: return@sumOf 0.0
        val rare = seenIn[t] ?: 0
        val idf = ln(1 + (entries.size - rare + 0.5) / (rare + 0.5))
        idf * n * (K1 + 1) / (n + K1 * (1 - B + B * e.length / averageLength))
    }

    /** "What does page 12 say" names its own answer. */
    private fun placesNamed(query: String): Set<Int> {
        val named = PLACE.findAll(query).map { "${it.groupValues[1]} ${it.groupValues[2]}".lowercase() }.toSet()
        if (named.isEmpty()) return emptySet()
        return document.sections.indices.filter { i ->
            val label = document.sections[i].label.lowercase()
            named.any { label == it || label.startsWith("$it,") || label.startsWith("$it:") }
        }.toSet()
    }

    /** The opening, then an even walk through the rest: what a summary needs to see. */
    fun spread(budget: Int): List<Passage> {
        val all = passages
        if (all.isEmpty()) return emptyList()
        val fit = (budget / maxOf(tokens / all.size, 1)).coerceIn(1, all.size)
        if (fit == all.size) return all
        return (0 until fit).map { all[(it.toLong() * all.size / fit).toInt()] }.distinct()
    }

    companion object {
        private const val K1 = 1.2
        private const val B = 0.75
        private const val PLACE_BONUS = 100.0
        private const val CHUNK_WORDS = 170
        private const val OVERLAP_WORDS = 30
        /** A passage this far below the best one is about something else. */
        private const val WORTH_READING = 0.3
        private val PLACE = Regex("\\b(page|slide|chapter|part|message|sheet)s?\\s+(\\d{1,4})\\b", RegexOption.IGNORE_CASE)
        private val WHOLE = Regex(
            "\\b(summar\\w*|overview|gist|tl;?dr|key points|main points|outline|what is (this|it) about|what's (this|it) about|whole (document|thing|book))\\b",
            RegexOption.IGNORE_CASE,
        )
        private val COMMON = (
            "a an and are as at be by can could do does did for from had has have how i if in into is it its may me my of on or our " +
                "should so some such than that the their them then there these they this those to was we were what when where which who why " +
                "will with would you your about tell say document page file please"
            ).split(' ').map(Stemmer::maybeStem).toSet()

        fun tokens(text: String): List<String> = Segmenter.segment(text).map { Stemmer.maybeStem(it.normalized) }

        /** What a passage costs in a prompt, its label line included. */
        fun cost(p: Passage): Int = roughTokens(p.text) + roughTokens(p.label) + 6

        /** Whether a question wants the document as a whole and not a place in it. */
        fun wantsWhole(query: String): Boolean = WHOLE.containsMatchIn(query)

        internal fun chunks(text: String): List<String> {
            val spans = Segmenter.segment(text)
            if (spans.size <= CHUNK_WORDS * 5 / 4) return listOf(text)
            val out = ArrayList<String>()
            var start = 0
            while (true) {
                val end = minOf(start + CHUNK_WORDS, spans.size)
                val from = if (start == 0) 0 else spans[start].startOriginal
                val to = if (end == spans.size) text.length else spans[end].startOriginal
                out += text.substring(from, to).trim()
                if (end == spans.size) break
                start = end - OVERLAP_WORDS
            }
            return out
        }

        /**
         * What to put in front of a model for [query], from any number of documents, in no more than
         * [budget] tokens and in reading order. Everything goes in when everything fits.
         */
        fun select(docs: List<DocSearch>, query: String, budget: Int, within: Map<String, Set<Int>> = emptyMap()): List<Passage> {
            if (docs.isEmpty() || budget <= 0) return emptyList()
            if (docs.sumOf { it.tokens } <= budget) return docs.flatMap { it.passages }
            val ranked = if (wantsWhole(query)) emptyList() else docs.flatMap { d ->
                val inside = within[d.docId].orEmpty()
                val best = d.ranked(query, inside)
                // The places a step was given come first; the rest of the document fills what is left.
                if (inside.isEmpty()) best
                else best.map { it.first to it.second + 1000 } +
                    d.passages.filter { it.section in inside && best.none { b -> b.first.order == it.order } }.map { it to 500.0 } +
                    d.ranked(query).filter { it.first.section !in inside }
            }.sortedByDescending { it.second }.map { it.first }
            val candidates = ranked.ifEmpty { docs.flatMap { it.spread(budget / docs.size) } }
            val taken = ArrayList<Passage>()
            var spent = 0
            for (p in candidates) {
                val c = cost(p)
                if (spent + c > budget) { if (taken.isEmpty()) taken += p.copy(text = clip(p.text, budget)); continue }
                taken += p
                spent += c
            }
            val position = docs.withIndex().associate { it.value.docId to it.index }
            return taken.sortedWith(compareBy({ position[it.docId] }, { it.order }))
        }

        /** The words of a question that say what it is about, as they were typed. */
        fun subject(query: String): List<String> =
            Segmenter.segment(query).map { it.normalized }.filterNot { Stemmer.maybeStem(it) in COMMON }.distinct()

        /**
         * The passages that answer [query] best across everything in [docs], best first. Rarity is
         * counted over all of them together, so a word every chat uses weighs little wherever it is
         * found, and one long document can't outrank a short chat by its length alone.
         */
        fun bestAcross(docs: List<DocSearch>, query: String, budget: Int, most: Int): List<Passage> {
            val terms = tokens(query).filterNot { it in COMMON }.distinct()
            val entries = docs.sumOf { it.entries.size }
            if (terms.isEmpty() || entries == 0) return emptyList()
            val seen = terms.associateWith { t -> docs.sumOf { it.seenIn[t] ?: 0 } }
            val average = docs.sumOf { d -> d.entries.sumOf { it.length } }.toDouble().coerceAtLeast(1.0) / entries
            val scored = docs.flatMap { d ->
                d.entries.mapNotNull { e ->
                    val matched = terms.count { it in e.counts }
                    if (matched == 0) return@mapNotNull null
                    val words = terms.sumOf { t ->
                        val n = e.counts[t] ?: return@sumOf 0.0
                        ln(1 + (entries - seen.getValue(t) + 0.5) / (seen.getValue(t) + 0.5)) * n * (K1 + 1) / (n + K1 * (1 - B + B * e.length / average))
                    }
                    // Two of the question's words together say more than one of them said twice.
                    e.passage to words * matched / terms.size
                }
            }.sortedByDescending { it.second }
            val floor = (scored.firstOrNull()?.second ?: return emptyList()) * WORTH_READING
            val taken = ArrayList<Passage>()
            var spent = 0
            for ((p, score) in scored) {
                if (taken.size == most || score < floor) break
                val c = cost(p)
                if (spent + c > budget) { if (taken.isEmpty()) return listOf(p.copy(text = clip(p.text, budget))); continue }
                taken += p
                spent += c
            }
            return taken
        }

        private fun clip(text: String, budget: Int): String {
            var cut = text
            while (cut.length > 80 && roughTokens(cut) > budget) cut = cut.substring(0, cut.length * 3 / 4)
            return cut
        }
    }
}
