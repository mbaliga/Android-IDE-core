package dev.fonebrew.domain.docs

import org.json.JSONArray
import org.json.JSONObject

/** A document a chat was given, as its message remembers it. */
data class DocRef(val id: String, val title: String)

/** A place a reply was given to read. */
data class DocPlace(val docId: String, val docTitle: String, val section: Int, val label: String)

/** Documents and places as message metadata. Reading never throws: this is saved data. */
object DocMetadata {
    const val DOCS_KEY = "documents"
    const val PLACES_KEY = "documentPlaces"
    const val MISSING_KEY = "documentsMissing"

    fun encodeRefs(refs: List<DocRef>): String =
        JSONArray().apply { refs.forEach { put(JSONObject().put("id", it.id).put("title", it.title)) } }.toString()

    fun decodeRefs(json: String?): List<DocRef> = objects(json).mapNotNull {
        val id = it.optString("id")
        if (id.isEmpty()) null else DocRef(id, it.optString("title"))
    }

    /** The documents in force at the end of a path: each change records the whole set. */
    fun current(path: List<Map<String, String>>): List<DocRef> =
        decodeRefs(path.lastOrNull { it.containsKey(DOCS_KEY) }?.get(DOCS_KEY))

    fun encodePlaces(places: List<DocPlace>): String =
        JSONArray().apply {
            places.forEach { put(JSONObject().put("id", it.docId).put("title", it.docTitle).put("section", it.section).put("label", it.label)) }
        }.toString()

    fun decodePlaces(json: String?): List<DocPlace> = objects(json).mapNotNull {
        val id = it.optString("id")
        if (id.isEmpty()) null else DocPlace(id, it.optString("title"), it.optInt("section"), it.optString("label"))
    }

    private fun objects(json: String?): List<JSONObject> {
        if (json.isNullOrBlank()) return emptyList()
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull(a::optJSONObject)
    }
}

/** Puts passages in front of a model, each under the place it came from. */
object Grounding {
    /** At most this share of what a model can read goes to passages; the rest is the chat's. */
    private const val SHARE = 0.4
    /** Enough for a long answer from a long document, and a bound on what a cloud model is sent. */
    private const val MOST = 12_000
    private const val LEAST = 300

    /** Tokens to spend on passages, given a model's window and what the chat already uses. */
    fun budget(contextWindow: Int, used: Int, replyRoom: Int = 700): Int {
        val window = if (contextWindow <= 0) 4096 else contextWindow
        val free = window - used - replyRoom
        return minOf((window * SHARE).toInt(), free, MOST).coerceAtLeast(LEAST)
    }

    fun places(passages: List<Passage>): List<DocPlace> =
        passages.map { DocPlace(it.docId, it.docTitle, it.section, it.label) }.distinct()

    /** The question with what to read above it. */
    fun prompt(question: String, passages: List<Passage>): String {
        if (passages.isEmpty()) return question
        return buildString {
            append("These are passages from ")
            append(passages.map { it.docTitle }.distinct().joinToString(" and ") { "\"$it\"" })
            append(". Answer from them, and name the place each fact comes from in brackets, like (")
            append(passages.first().label).append("). If they don't hold the answer, say so plainly.\n\n")
            append(block(passages))
            append("\n\n").append(question)
        }
    }

    fun block(passages: List<Passage>): String {
        val several = passages.map { it.docId }.distinct().size > 1
        return passages.joinToString("\n\n") { p -> "[${if (several) "${p.docTitle}, " else ""}${p.label}]\n${p.text}" }
    }

    /** "Pages 3 to 5", "Slide 2", "Pages 1, 4 and 9", or the headings themselves. */
    fun placesText(labels: List<String>, most: Int = 3): String {
        val distinct = labels.distinct()
        if (distinct.isEmpty()) return ""
        val numbered = distinct.map { NUMBERED.matchEntire(it) }
        if (numbered.all { it != null } && numbered.map { it!!.groupValues[1] }.distinct().size == 1) {
            val noun = numbered.first()!!.groupValues[1]
            val runs = ArrayList<IntRange>()
            for (n in numbered.map { it!!.groupValues[2].toInt() }.sorted()) {
                if (runs.isNotEmpty() && n <= runs.last().last + 1) runs[runs.size - 1] = runs.last().first..n else runs += n..n
            }
            val shown = runs.map { if (it.first == it.last) "${it.first}" else if (it.last == it.first + 1) "${it.first} and ${it.last}" else "${it.first} to ${it.last}" }
            val single = distinct.size == 1
            return "$noun${if (single) "" else "s"} " + when {
                shown.size == 1 -> shown.first()
                shown.size > most + 1 -> shown.take(most).joinToString(", ") + " and ${shown.size - most} more"
                else -> shown.dropLast(1).joinToString(", ") + (if (shown.dropLast(1).any { it.contains("and") } || shown.last().contains("and")) ", " else " and ") + shown.last()
            }
        }
        return if (distinct.size <= most) distinct.joinToString(", ") else distinct.take(most).joinToString(", ") + " and ${distinct.size - most} more"
    }

    private val NUMBERED = Regex("(Page|Slide|Chapter|Part|Message) (\\d+)")
}
