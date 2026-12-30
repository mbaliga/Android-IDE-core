package dev.fonebrew.data.organise

import android.content.Context
import dev.fonebrew.domain.organise.Tidying
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tags, and what has been suggested and refused, kept beside the chats and never in them: the tree only
 * grows. A refusal holds until the chat itself has moved on.
 */
class OrganiseStore(context: Context) {
    data class State(
        val on: Boolean = true,
        val tags: Map<String, List<String>> = emptyMap(),
        val waiting: Map<String, Tidying> = emptyMap(),
        /** Chat to the time it was last active when a suggestion was turned down or taken. */
        val settled: Map<String, Long> = emptyMap(),
    )

    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.organise", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<State> = _state.asStateFlow()

    fun setOn(on: Boolean) = save(_state.value.copy(on = on))
    fun setTags(rootId: String, tags: List<String>) = _state.value.let { s -> save(s.copy(tags = if (tags.isEmpty()) s.tags - rootId else s.tags + (rootId to tags))) }
    fun suggest(t: Tidying) = _state.value.let { s -> save(s.copy(waiting = if (t.isEmpty) s.waiting - t.rootId else s.waiting + (t.rootId to t))) }
    fun settle(rootId: String, lastActiveAt: Long) = _state.value.let { s -> save(s.copy(waiting = s.waiting - rootId, settled = s.settled + (rootId to lastActiveAt))) }
    fun unsettle(t: Tidying) = _state.value.let { s -> save(s.copy(waiting = s.waiting + (t.rootId to t), settled = s.settled - t.rootId)) }

    /** Adds what a copy brought, for chats that have none here yet. */
    fun bringIn(tags: Map<String, List<String>>, settled: Map<String, Long>) =
        _state.value.let { s -> if (tags.isNotEmpty() || settled.isNotEmpty()) save(s.copy(tags = tags + s.tags, settled = settled + s.settled)) }

    private fun save(s: State) {
        _state.value = s
        prefs.edit().putString("state", JSONObject().put("on", s.on)
            .put("tags", JSONObject().also { o -> s.tags.forEach { (k, v) -> o.put(k, JSONArray(v)) } })
            .put("settled", JSONObject().also { o -> s.settled.forEach { (k, v) -> o.put(k, v) } })
            .put("waiting", JSONArray().also { a ->
                s.waiting.values.forEach { t ->
                    a.put(JSONObject().put("root", t.rootId).put("title", t.title ?: JSONObject.NULL).put("tags", JSONArray(t.tags)).put("group", t.group ?: JSONObject.NULL).put("archive", t.archive).put("by", t.by ?: JSONObject.NULL))
                }
            }).toString()).apply()
    }

    private fun load(): State = runCatching {
        val o = JSONObject(prefs.getString("state", null) ?: return State())
        fun strings(a: JSONArray?) = a?.let { (0 until it.length()).map { i -> it.optString(i) } }.orEmpty()
        fun JSONObject.text(k: String) = if (isNull(k)) null else optString(k).ifBlank { null }
        val tags = LinkedHashMap<String, List<String>>(); val settled = LinkedHashMap<String, Long>(); val waiting = LinkedHashMap<String, Tidying>()
        o.optJSONObject("tags")?.let { t -> for (k in t.keys()) tags[k] = strings(t.optJSONArray(k)) }
        o.optJSONObject("settled")?.let { t -> for (k in t.keys()) settled[k] = t.optLong(k) }
        o.optJSONArray("waiting")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { t ->
                waiting[t.optString("root")] = Tidying(t.optString("root"), t.text("title"), strings(t.optJSONArray("tags")), t.text("group"), t.optBoolean("archive"), t.text("by"))
            }
        }
        State(o.optBoolean("on", true), tags, waiting, settled)
    }.getOrDefault(State())
}
