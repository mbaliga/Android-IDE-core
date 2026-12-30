package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.docs.DocRef
import org.json.JSONArray
import org.json.JSONObject

/**
 * What was in hand and not yet part of a chat, so that Android closing the app costs nothing: half-typed
 * messages by chat, photos and documents waiting to be sent, where someone was reading, and the answer
 * that was being written. Everything else is already in the tree. Incognito chats never come here.
 */
class PickUpStore(context: Context) {
    data class Place(val leafId: String, val nodeId: String, val offset: Int)
    /** [text] is empty when nothing had been written yet. */
    data class Unfinished(val id: String, val parentId: String, val modelId: String, val text: String, val at: Long)
    data class Photo(val id: String, val path: String, val mime: String)

    private val prefs = context.applicationContext.getSharedPreferences("fonebrew.pickup", Context.MODE_PRIVATE)
    private val drafts: LinkedHashMap<String, String> = LinkedHashMap<String, String>().also { m ->
        json(DRAFTS)?.let { o -> for (k in o.keys()) m[k] = o.optString(k) }
    }

    fun draft(chat: String): String = drafts[chat].orEmpty()

    fun setDraft(chat: String, text: String) {
        if (draft(chat) == text) return
        drafts.remove(chat)
        if (text.isNotEmpty()) drafts[chat] = text
        while (drafts.size > MOST_DRAFTS) drafts.remove(drafts.keys.first())
        put(DRAFTS, JSONObject().also { o -> drafts.forEach { (k, v) -> o.put(k, v) } }.takeIf { drafts.isNotEmpty() })
    }

    /** The message typed while a chat's first answer was still coming belongs to that chat, not to the next new one. */
    fun moveDraft(from: String, to: String) { val t = draft(from); setDraft(from, ""); if (t.isNotEmpty()) setDraft(to, t) }

    var place: Place?
        get() = json(PLACE)?.let { Place(it.optString("leaf"), it.optString("node"), it.optInt("offset")) }
        set(p) = put(PLACE, p?.let { JSONObject().put("leaf", it.leafId).put("node", it.nodeId).put("offset", it.offset) })

    var unfinished: Unfinished?
        get() = json(UNFINISHED)?.let { Unfinished(it.optString("id"), it.optString("parent"), it.optString("model"), it.optString("text"), it.optLong("at")) }
        set(u) = put(UNFINISHED, u?.let { JSONObject().put("id", it.id).put("parent", it.parentId).put("model", it.modelId).put("text", it.text).put("at", it.at) })

    var photos: List<Photo>
        get() = json(PHOTOS)?.optJSONArray("list")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Photo(it.optString("id"), it.optString("path"), it.optString("mime")) } }.orEmpty()
        set(l) = put(PHOTOS, l.takeIf { it.isNotEmpty() }?.let { JSONObject().put("list", JSONArray().also { a -> l.forEach { p -> a.put(JSONObject().put("id", p.id).put("path", p.path).put("mime", p.mime)) } }) })

    /** The picture being taken: the camera often costs the app its place in memory. */
    var camera: String?
        get() = json(CAMERA)?.optString("path")
        set(p) = put(CAMERA, p?.let { JSONObject().put("path", it) })

    /** Documents picked for a chat's next message; null when nothing has changed since its last one. */
    fun documents(chat: String): List<DocRef>? = json(DOCS)?.optString(chat)?.takeIf { it.isNotEmpty() }?.let { DocMetadata.decodeRefs(it) }
    fun setDocuments(chat: String, refs: List<DocRef>?) {
        val all = json(DOCS) ?: JSONObject()
        if (refs == null && !all.has(chat)) return
        if (refs == null) all.remove(chat) else all.put(chat, DocMetadata.encodeRefs(refs))
        while (all.length() > MOST_DRAFTS) all.remove(all.keys().next())
        put(DOCS, all.takeIf { it.length() > 0 })
    }

    private fun json(key: String): JSONObject? = prefs.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
    private fun put(key: String, o: JSONObject?) { prefs.edit().apply { if (o == null) remove(key) else putString(key, o.toString()) }.apply() }

    companion object {
        /** The chat that hasn't been started yet. */
        const val NEW = "new"
        private const val MOST_DRAFTS = 30
        private const val DRAFTS = "drafts"; private const val PLACE = "place"; private const val UNFINISHED = "unfinished"
        private const val PHOTOS = "photos"; private const val CAMERA = "camera"; private const val DOCS = "documents_by_chat"
    }
}
