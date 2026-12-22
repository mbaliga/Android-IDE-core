// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.portable

import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** How one kind of row is written down, and what tells two rows apart. rooms.py writes one for each entity. */
class RowForm<E : Any>(val name: String, val key: (E) -> String, val write: (E) -> JSONObject, val read: (JSONObject) -> E, val number: ((E, Long) -> E)? = null)

/**
 * A table: every row in memory, and a file that only grows, one line for each row put in or taken out.
 * The file is written again from scratch when more than half of it is out of date. A last line cut short by a
 * crash is left out; every line before it is kept.
 */
class Table<E : Any>(private val file: File, private val form: RowForm<E>) {
    private val lock = HostLock(); private var next = 1L; private var lines = 0
    private val state: MutableStateFlow<Map<String, E>>

    init {
        val m = LinkedHashMap<String, E>()
        if (file.exists()) {
            val text = file.readText()
            text.split('\n').forEach { l ->
                if (l.length < 2) return@forEach
                runCatching { if (l[0] == '-') m.remove(JSONObject(l.substring(1)).getString("k")) else form.read(JSONObject(l.substring(1))).let { m[form.key(it)] = it } }; lines++
            }
            if (!text.endsWith("\n") && text.isNotEmpty()) file.appendText("\n")
        }
        if (form.number != null) next = (m.keys.maxOfOrNull { it.toLong() } ?: 0) + 1
        state = MutableStateFlow(m)
    }

    val rows: Collection<E> get() = state.value.values
    fun <R> watch(f: (Collection<E>) -> R): Flow<R> = state.map { f(it.values) }.distinctUntilChanged()

    private inline fun <T> held(f: () -> T): T { lock.lock(); try { return f() } finally { lock.unlock() } }
    private fun log(sign: Char, o: JSONObject) { file.parentFile?.mkdirs(); file.appendText("$sign$o\n"); lines++ }

    fun insert(row: E, replace: Boolean) = held {
        val e = if (form.number != null && form.key(row) == "0") form.number.invoke(row, next) else row
        val k = form.key(e)
        if (!replace && k in state.value) throw IllegalStateException("${form.name}: a row with this key is already here")
        log('+', form.write(e)); if (form.number != null) next = maxOf(next, k.toLong() + 1)
        state.value = LinkedHashMap(state.value).also { if (replace) it.remove(k); it[k] = e }
    }
    fun update(row: E) = held { val k = form.key(row); if (k in state.value) { log('+', form.write(row)); state.value = LinkedHashMap(state.value).also { it[k] = row }; tidy() } }
    fun delete(row: E) = held { val k = form.key(row); if (k in state.value) { log('-', JSONObject().put("k", k)); state.value = LinkedHashMap(state.value).also { it.remove(k) }; tidy() } }

    private fun tidy() {
        val live = state.value.values; if (lines < 200 || lines < live.size * 2) return
        val t = File(file.path + ".new")
        FileOutputStream(t).use { o -> live.forEach { o.write("+${form.write(it)}\n".encodeToByteArray()) } }
        if (t.renameTo(file)) lines = live.size
    }
}
