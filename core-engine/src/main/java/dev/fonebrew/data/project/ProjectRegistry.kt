package dev.fonebrew.data.project

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One project on this phone: a Git working tree under the app-private projects directory. */
data class ProjectRecord(
    val id: String,
    val name: String,
    /** Directory name under the projects root (a single path component, never a path). */
    val dirName: String,
    /** The clone URL, with no credentials in it (it is also what relative submodule URLs resolve against). */
    val remoteUrl: String?,
    val createdAtMs: Long,
)

/**
 * The list of projects, persisted as one JSON file written atomically (no Room: nothing here needs a
 * migration story, and a corrupt/missing file just means an empty list, never a crash). The working
 * trees live in `<root>/<dirName>`; [dirName] is generated so a hostile project name can never be a path.
 */
class ProjectRegistry(private val root: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val file = File(root, "projects.json")
    private val state = MutableStateFlow(load())
    val projects: StateFlow<List<ProjectRecord>> = state.asStateFlow()

    fun directoryOf(p: ProjectRecord): File = File(root, "trees/${p.dirName}")

    /** Where what was deleted from [p] waits, and goes with the project when that is deleted. */
    fun trashOf(p: ProjectRecord): File = File(root, "trash/${p.id}")

    /** Where what the agent suggested for [p] waits for the person. */
    fun suggestionOf(p: ProjectRecord): File = File(root, "suggestions/${p.id}.json")

    /** Reserves a record (and its not-yet-existing directory) for a new project. Call [commit] only after the clone worked. */
    fun reserve(name: String, remoteUrl: String?): ProjectRecord {
        val clean = name.trim().ifEmpty { "project" }.take(80)
        checkAddress(remoteUrl)
        val id = UUID.randomUUID().toString()
        val dir = slug(clean) + "-" + id.take(6)
        return ProjectRecord(id, clean, dir, remoteUrl, clock())
    }

    @Synchronized fun commit(p: ProjectRecord) {
        val next = (state.value.filter { it.id != p.id } + p).sortedBy { it.name.lowercase() }
        save(next); state.value = next
    }

    /** Forgets the project AND deletes its working tree (callers confirm with the user first). */
    @Synchronized fun remove(id: String) {
        val p = state.value.firstOrNull { it.id == id } ?: return
        deleteTree(directoryOf(p)); deleteTree(trashOf(p)); deleteTree(File(root, "drafts/${p.id}")); suggestionOf(p).delete()
        val next = state.value.filter { it.id != id }
        save(next); state.value = next
    }

    fun find(id: String): ProjectRecord? = state.value.firstOrNull { it.id == id }

    private fun load(): List<ProjectRecord> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { o ->
            val dir = o.optString("dir")
            if (dir.isEmpty() || dir.contains('/') || dir.contains("..")) null
            else ProjectRecord(o.getString("id"), o.optString("name", dir), dir, o.optString("remote").takeIf { it.isNotEmpty() }, o.optLong("created"))
        }.sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    private fun save(list: List<ProjectRecord>) {
        root.mkdirs()
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("dir", it.dirName).put("remote", it.remoteUrl ?: "").put("created", it.createdAtMs)) }
        val tmp = File(root, "projects.json.tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun slug(s: String) = s.lowercase().map { if (it.isLetterOrDigit() && it.code < 128) it else '-' }.joinToString("").trim('-').replace(Regex("-+"), "-").ifEmpty { "project" }.take(40)

    private fun deleteTree(f: File) {
        if (!java.nio.file.Files.isSymbolicLink(f.toPath()) && f.isDirectory) f.listFiles()?.forEach { deleteTree(it) }
        f.delete()
    }

    companion object {
        /** An address is kept in the open, so it can't carry a password. */
        fun checkAddress(url: String?) = require(url == null || !url.contains('@') || url.startsWith("ssh://") || url.substringAfter("://").substringBefore('/').let { !it.contains('@') }) {
            "Put your sign-in under Git access, not in the address."
        }

        /** `https://github.com/o/r.git` → `r` (a friendly default project name). */
        fun nameFromUrl(url: String): String = url.trim().trimEnd('/').removeSuffix(".git").substringAfterLast('/').substringAfterLast(':').ifEmpty { "project" }
    }
}
