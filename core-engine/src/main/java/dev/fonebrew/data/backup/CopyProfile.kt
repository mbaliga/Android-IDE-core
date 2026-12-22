package dev.fonebrew.data.backup

import dev.fonebrew.data.Incident
import dev.fonebrew.data.IncidentTrend
import dev.fonebrew.data.Note
import dev.fonebrew.data.Participant
import dev.fonebrew.data.docs.DocRecord
import dev.fonebrew.data.entity.TaskEntity
import dev.fonebrew.domain.docs.DocKind
import dev.fonebrew.domain.docs.DocMetadata
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopState
import dev.fonebrew.domain.tasks.TaskSource
import dev.fonebrew.domain.tasks.TaskState
import org.json.JSONArray
import org.json.JSONObject

/** Everything in a copy that isn't a chat message or a file. Never a key or a token. */
data class CopyProfile(
    /** Where this app kept its files on the phone the copy came from; messages point at pictures by it. */
    val filesDir: String = "",
    val looks: Map<String, String> = emptyMap(),
    val starred: Set<String> = emptySet(),
    val archived: Set<String> = emptySet(),
    val titles: Map<String, String> = emptyMap(),
    val projects: Map<String, String> = emptyMap(),
    val notes: List<Note> = emptyList(),
    val incidents: List<Incident> = emptyList(),
    val loops: List<Loop> = emptyList(),
    val tasks: List<TaskEntity> = emptyList(),
    val council: List<Participant> = emptyList(),
    val documents: List<DocRecord> = emptyList(),
) {
    fun toJson(at: Long): String = JSONObject()
        .put("format", "fonebrew-copy").put("version", 2).put("madeAt", at).put("filesDir", filesDir)
        .put("looks", obj(looks)).put("bookmarks", JSONArray(starred.toList())).put("archived", JSONArray(archived.toList()))
        .put("conversationTitles", obj(titles)).put("conversationProjects", obj(projects))
        .put("notes", arr(notes) { it.put("id", id).put("text", text).put("updatedAt", updatedAt) })
        .put("incidents", arr(incidents) { it.put("id", id).put("title", title).put("detail", detail).put("trend", trend.name).put("createdAt", createdAt) })
        .put("loops", arr(loops) {
            it.put("id", id).put("name", name).put("bpmn", bpmnXml ?: "").put("state", state.name).put("createdAt", createdAt).put("updatedAt", updatedAt).put("lastRunAt", lastRunAt ?: 0L)
        })
        .put("tasks", arr(tasks) {
            it.put("id", id).put("projectId", projectId ?: "").put("title", title).put("notes", notes).put("state", state.name).put("orderKey", orderKey)
                .put("dueAt", dueAt ?: 0L).put("startAt", startAt ?: 0L).put("endAt", endAt ?: 0L).put("dependsOn", JSONArray(dependsOn)).put("tags", JSONArray(tags))
                .put("source", source.name).put("sourceRef", sourceRef ?: "").put("createdAt", createdAt).put("updatedAt", updatedAt).put("doneAt", doneAt ?: 0L)
        })
        .put("councilParticipants", arr(council) { it.put("id", id).put("name", name).put("instructions", instructions).put("modelId", modelId ?: "").put("memory", memory).put("documents", DocMetadata.encodeRefs(documents)).put("on", on) })
        .put("documents", arr(documents) {
            it.put("id", id).put("title", title).put("kind", kind.name).put("units", units).put("words", words).put("addedAt", addedAt).put("original", original ?: "")
        })
        .toString(2)

    companion object {
        /** Reads this version's profile, and the single JSON file the app exported before it. A damaged item is skipped. */
        fun fromJson(json: String): CopyProfile {
            val o = JSONObject(json)
            val old = o.optString("format") == "fonebrew.export.v1"
            return CopyProfile(
                filesDir = o.optString("filesDir"),
                looks = map(o.optJSONObject("looks")),
                starred = strings(o.optJSONArray("bookmarks")).toSet(),
                archived = strings(o.optJSONArray("archived")).toSet(),
                titles = map(o.optJSONObject("conversationTitles")),
                projects = map(o.optJSONObject("conversationProjects")),
                notes = list(o, "notes") { n -> Note(n.text("id") ?: "copy-${n.optLong("updatedAt")}-${n.getString("text").hashCode()}", n.getString("text"), n.optLong("updatedAt")) },
                incidents = list(o, "incidents") { i ->
                    Incident(i.text("id") ?: "copy-${i.optLong("createdAt")}", i.getString("title"), i.optString("detail"), IncidentTrend.valueOf(i.getString("trend")), i.optLong("createdAt"))
                },
                loops = list(o, "loops") { l ->
                    val xml = l.text("bpmn")
                    Loop(
                        l.text("id") ?: "copy-${l.optString("name").hashCode()}-${xml.hashCode()}", l.optString("name"), xml,
                        // A loop never comes back running, whatever it was doing when the copy was made.
                        if (l.optString("state") == LoopState.RETIRED.name) LoopState.RETIRED else LoopState.UNUSED,
                        l.optLong("createdAt"), l.optLong("updatedAt"), l.time("lastRunAt"),
                    )
                },
                tasks = list(o, "tasks") { t ->
                    TaskEntity(
                        id = t.getString("id"), projectId = t.text("projectId"), title = t.getString("title"), notes = t.optString("notes"),
                        state = TaskState.entries.firstOrNull { it.name == t.optString("state") } ?: TaskState.TODO, orderKey = t.optDouble("orderKey", 0.0),
                        dueAt = t.time("dueAt"), startAt = t.time("startAt"), endAt = t.time("endAt"),
                        dependsOn = strings(t.optJSONArray("dependsOn")), tags = strings(t.optJSONArray("tags")),
                        source = TaskSource.entries.firstOrNull { it.name == t.optString("source") } ?: TaskSource.MANUAL, sourceRef = t.text("sourceRef"),
                        createdAt = t.optLong("createdAt"), updatedAt = t.optLong("updatedAt"), doneAt = t.time("doneAt"),
                    )
                },
                council = list(o, "councilParticipants") { p ->
                    Participant(
                        p.text("id") ?: "copy-${p.getString("name").hashCode()}", p.getString("name"), p.optString("instructions"), p.text("modelId"), p.optString("memory"),
                        DocMetadata.decodeRefs(p.optString("documents")), p.optBoolean("on", true),
                    )
                },
                documents = if (old) emptyList() else list(o, "documents") { d ->
                    DocRecord(d.getString("id"), d.optString("title"), DocKind.valueOf(d.getString("kind")), d.optInt("units"), d.optInt("words"), d.optLong("addedAt"), d.text("original"))
                },
            )
        }

        private fun obj(m: Map<String, String>) = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, v) } }
        private fun map(o: JSONObject?): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            if (o != null) for (k in o.keys()) out[k] = o.optString(k)
            return out
        }
        private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }
        private fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k).ifEmpty { null }
        private fun JSONObject.time(k: String): Long? = optLong(k).takeIf { it > 0 }
        private fun <T> arr(items: List<T>, fill: T.(JSONObject) -> Unit) = JSONArray().also { a -> items.forEach { i -> a.put(JSONObject().also { o -> i.fill(o) }) } }
        private fun <T> list(o: JSONObject, key: String, read: (JSONObject) -> T): List<T> {
            val a = o.optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { e -> runCatching { read(e) }.getOrNull() } }
        }
    }
}
