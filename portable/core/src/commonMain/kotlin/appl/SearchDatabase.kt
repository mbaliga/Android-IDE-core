// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.search

import dev.fonebrew.portable.HostLock

/**
 * The search tables, in memory and without SQLite. They are built again from the chats each time the app opens,
 * which for one person's chats takes a moment and leaves nothing on disk to go out of date. The questions are
 * Search.sq's, and [Fts] reads the expressions QueryCompiler writes for FTS5.
 */
class SearchDatabase { val searchQueries = SearchQueries() }

class Rows<T>(private val all: List<T>) { fun executeAsList() = all; fun executeAsOne() = all.single() }

class ConvRow(r: SearchProjector.Row) {
    val conv_id = r.convId; val title_raw = r.titleRaw; val snippet_raw = r.snippetRaw; val body_raw = r.bodyRaw; val updated_at = r.updatedAt
    val starred: Long? = if (r.starred) 1 else 0; val archived: Long? = if (r.archived) 1 else 0
    val project_id = r.projectId; val model_ids: String? = r.modelIds; val turn_count: Long? = r.turnCount; val branch_count: Long? = r.branchCount
    val has_image: Long? = if (r.hasImage) 1 else 0; val has_code: Long? = if (r.hasCode) 1 else 0; val cost_minor: Long? = r.costMinor
}
class LoopFound(r: LoopSearchProjector.Row) { val loop_id = r.loopId; val title_raw = r.titleRaw; val body_raw = r.bodyRaw; val state = r.state; val updated_at = r.updatedAt }
class TaskFound(r: TaskSearchProjector.Row) { val task_id = r.taskId; val title_raw = r.titleRaw; val body_raw = r.bodyRaw; val state = r.state; val updated_at = r.updatedAt }

class SearchQueries {
    internal class Kept<R>(val row: R, val updatedAt: Long, val words: List<List<String>>)
    private val lock = HostLock()
    private var convs = LinkedHashMap<String, Kept<SearchProjector.Row>>(); private var loops = LinkedHashMap<String, Kept<LoopSearchProjector.Row>>(); private var tasks = LinkedHashMap<String, Kept<TaskSearchProjector.Row>>()
    private inline fun <T> held(f: () -> T): T { lock.lock(); try { return f() } finally { lock.unlock() } }

    private fun <R> swap(old: LinkedHashMap<String, Kept<R>>, rows: List<R>, id: (R) -> String, at: (R) -> Long, text: (R) -> List<String>): Pair<LinkedHashMap<String, Kept<R>>, IntArray> {
        val new = LinkedHashMap<String, Kept<R>>(); var changed = 0
        for (r in rows) { val was = old[id(r)]; new[id(r)] = if (was != null && was.row == r) was else { changed++; Kept(r, at(r), text(r).map(Fts::words)) } }
        return new to intArrayOf(changed, old.keys.count { it !in new })
    }
    internal fun setConversations(rows: List<SearchProjector.Row>): IntArray { val (n, c) = swap(held { convs }, rows, { it.convId }, { it.updatedAt }) { listOf(it.title, it.snippet, it.body) }; held { convs = n }; return c }
    internal fun setLoops(rows: List<LoopSearchProjector.Row>): IntArray { val (n, c) = swap(held { loops }, rows, { it.loopId }, { it.updatedAt }) { listOf(it.title, it.body) }; held { loops = n }; return c }
    internal fun setTasks(rows: List<TaskSearchProjector.Row>): IntArray { val (n, c) = swap(held { tasks }, rows, { it.taskId }, { it.updatedAt }) { listOf(it.title, it.body) }; held { tasks = n }; return c }

    private fun <R, O> pick(m: Map<String, Kept<R>>, fts: String?, limit: Long, make: (R) -> O): Rows<O> {
        val ask = fts?.let(Fts::read)
        return Rows(m.values.asSequence().filter { k -> ask == null || ask(k.words) }.sortedByDescending { it.updatedAt }.take(limit.toInt()).map { make(it.row) }.toList())
    }
    fun countProjections() = Rows(listOf(held { convs.size.toLong() }))
    fun selectRecentWithFacets(limit: Long) = pick(held { convs }, null, limit, ::ConvRow)
    fun searchCandidatesWithFacets(fts: String, limit: Long) = pick(held { convs }, fts, limit, ::ConvRow)
    fun selectRecentLoops(limit: Long) = pick(held { loops }, null, limit, ::LoopFound)
    fun searchLoopCandidates(fts: String, limit: Long) = pick(held { loops }, fts, limit, ::LoopFound)
    fun selectRecentTasks(limit: Long) = pick(held { tasks }, null, limit, ::TaskFound)
    fun searchTaskCandidates(fts: String, limit: Long) = pick(held { tasks }, fts, limit, ::TaskFound)
}

/** FTS5's expressions, as far as QueryCompiler writes them: `"a b"`, `"a"*`, `( … OR … )`, a space for and, `NOT ( … )`. */
internal object Fts {
    fun words(s: String): List<String> { val out = ArrayList<String>(); var from = -1; for (i in 0..s.length) { val w = i < s.length && (s[i].isLetterOrDigit() || s[i].isSurrogate() || s[i].category.code.startsWith("M") || s[i].category.code.startsWith("N")); if (w && from < 0) from = i else if (!w && from >= 0) { out += s.substring(from, i).lowercase(); from = -1 } }; return out }

    fun read(expr: String): (List<List<String>>) -> Boolean { val r = Reader(expr); return r.and() }
    private class Reader(private val s: String) {
        private var i = 0
        private fun gap() { while (i < s.length && s[i] == ' ') i++ }
        private fun word(w: String): Boolean { gap(); if (!s.startsWith(w, i)) return false; i += w.length; return true }
        fun and(): (List<List<String>>) -> Boolean {
            val yes = ArrayList<(List<List<String>>) -> Boolean>(); var no: ((List<List<String>>) -> Boolean)? = null
            while (true) { gap(); if (i >= s.length || s[i] == ')' || s.startsWith("OR ", i)) break; if (word("NOT ")) { no = item(); break }; yes += item() }
            return { d -> yes.all { it(d) } && no?.invoke(d) != true }
        }
        private fun item(): (List<List<String>>) -> Boolean {
            gap()
            if (s[i] == '(') { i++; val any = arrayListOf(and()); while (word("OR ")) any += and(); gap(); check(s[i] == ')') { "unbalanced search" }; i++; return { d -> any.any { it(d) } } }
            check(s[i] == '"') { "unexpected in search: ${s.substring(i)}" }; i++
            val t = StringBuilder(); while (true) { if (s[i] == '"') { if (i + 1 < s.length && s[i + 1] == '"') { t.append('"'); i += 2; continue }; i++; break }; t.append(s[i++]) }
            val prefix = i < s.length && s[i] == '*'; if (prefix) i++
            val want = words(t.toString()); if (want.isEmpty()) return { true }
            return { d -> d.any { col -> (0..col.size - want.size).any { at -> want.indices.all { k -> if (prefix && k == want.size - 1) col[at + k].startsWith(want[k]) else col[at + k] == want[k] } } } }
        }
    }
}

object SearchIndexer {
    const val TOKENIZER_VERSION = 0L; const val SCHEMA_VERSION = 0L
    class Changed(val updated: Int, val removed: Int) { val isNoOp get() = updated == 0 && removed == 0 }
    private fun of(c: IntArray) = Changed(c[0], c[1])
    fun reindex(database: SearchDatabase, rows: List<SearchProjector.Row>, nowMillis: Long) { database.searchQueries.setConversations(rows) }
    fun sync(database: SearchDatabase, rows: List<SearchProjector.Row>, nowMillis: Long) = of(database.searchQueries.setConversations(rows))
    fun syncLoops(database: SearchDatabase, rows: List<LoopSearchProjector.Row>, nowMillis: Long) = of(database.searchQueries.setLoops(rows))
    fun syncTasks(database: SearchDatabase, rows: List<TaskSearchProjector.Row>, nowMillis: Long) = of(database.searchQueries.setTasks(rows))
}
