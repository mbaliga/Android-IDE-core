package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.council.Council
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * One council member, defined individually like a person in a group chat (IA §B4): a name, its
 * own instructions, **its own model** (on-device or a watched cloud provider — null = the chat's
 * active model), **long-term memory** that's injected into its context every turn, and
 * **documents** only this member reads from, on top of the ones the chat has.
 */
data class Participant(
    val id: String,
    val name: String,
    val instructions: String,
    val modelId: String? = null,
    val memory: String = "",
    val documents: List<DocRef> = emptyList(),
    /** Answers when the chat has several voices. Off keeps the member without asking it. */
    val on: Boolean = true,
)

/**
 * Persists the council roster (IA §B4). Local-first JSON in private prefs; defaults to
 * [Council.defaultAgents] until the user edits it. The personas council fans out over this
 * roster, resolving each member's own model and folding in its memory.
 */
class CouncilStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("fonebrew.council", Context.MODE_PRIVATE)

    private val _participants = MutableStateFlow(load())
    val participants: StateFlow<List<Participant>> = _participants.asStateFlow()

    /** The cloud models that answer along when every model is asked: only ever what the person turned on. */
    private val _cloudModels = MutableStateFlow(prefs.getStringSet(KEY_CLOUD, null).orEmpty().toSet())
    val cloudModels: StateFlow<Set<String>> = _cloudModels.asStateFlow()

    fun askCloudModels(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_CLOUD, ids).apply()
        _cloudModels.value = ids
    }

    /** Replace the whole roster (the editor saves at once). Empty → the defaults. */
    fun setAll(list: List<Participant>) {
        val clean = list.filter { it.name.isNotBlank() }.ifEmpty { defaults() }
        val arr = JSONArray()
        for (p in clean) arr.put(
            JSONObject().put("id", p.id).put("name", p.name).put("instructions", p.instructions)
                .put("modelId", p.modelId ?: JSONObject.NULL).put("memory", p.memory)
                .put("documents", DocMetadata.encodeRefs(p.documents)).put("on", p.on),
        )
        prefs.edit().putString(KEY, arr.toString()).apply()
        _participants.value = clean
    }

    /** Keeps one member's changes, adding it when it is new. */
    fun put(p: Participant) {
        val now = _participants.value
        // Each is called by its name, with @ and in the answers, so no two have the same.
        val others = now.filter { it.id != p.id }.mapTo(HashSet()) { it.name.trim().lowercase() }
        val name = p.name.trim()
        val free = if (name.lowercase() !in others) name else generateSequence(2) { it + 1 }.map { "$name $it" }.first { it.lowercase() !in others }
        put(now, p.copy(name = free))
    }

    private fun put(now: List<Participant>, p: Participant) {
        setAll(if (now.any { it.id == p.id }) now.map { if (it.id == p.id) p else it } else now + p)
    }

    fun remove(id: String) = setAll(_participants.value.filterNot { it.id == id })

    /** The members asked when a chat has several voices. */
    fun turnOn(ids: Set<String>) = setAll(_participants.value.map { it.copy(on = it.id in ids) })

    private fun defaults(): List<Participant> =
        Council.defaultAgents.map { Participant(UUID.randomUUID().toString(), it.name, it.systemPrompt) }

    private fun load(): List<Participant> {
        val raw = prefs.getString(KEY, null) ?: return defaults()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return defaults()
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                Participant(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = o.getString("name"),
                    instructions = o.optString("instructions"),
                    modelId = o.optString("modelId").ifBlank { null }.takeIf { it != "null" },
                    memory = o.optString("memory"),
                    documents = DocMetadata.decodeRefs(o.optString("documents")),
                    on = o.optBoolean("on", true),
                )
            }.getOrNull()
        }
        return list.ifEmpty { defaults() }
    }

    companion object {
        private const val KEY = "participants"
        private const val KEY_CLOUD = "cloudModels"

        /** The system prompt a member runs with: its instructions plus any long-term memory. */
        fun systemPromptFor(p: Participant): String = buildString {
            append(p.instructions)
            if (p.memory.isNotBlank()) {
                append("\n\nLong-term memory (remember across this conversation):\n").append(p.memory)
            }
        }
    }
}
