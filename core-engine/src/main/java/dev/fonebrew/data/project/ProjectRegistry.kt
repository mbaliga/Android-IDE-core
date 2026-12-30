package dev.fonebrew.data.project

import dev.fonebrew.domain.gitcore.GitConfig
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
 * migration story). The list as it was before the last change is kept beside it. A list that can't be read is
 * put aside, never written over, and made again from the one before and from the folders that are there, so
 * no project gets out of reach. The working trees live in `<root>/<dirName>`; [dirName] is generated so a hostile project name can never be a path.
 */
class ProjectRegistry(private val root: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val file = File(root, "projects.json")
    private val before = File(root, "projects.before.json")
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
        val dir = slug(clean) + "-" + id.take(MARK)
        return ProjectRecord(id, clean, dir, remoteUrl, clock())
    }

    @Synchronized fun commit(p: ProjectRecord) {
        val next = (state.value.filter { it.id != p.id } + p).sortedBy { it.name.lowercase() }
        save(next); state.value = next
    }

    /** Where a new project is put together. Its name says so, and until [finish] it counts as half made. */
    fun makingOf(p: ProjectRecord): File = File(root, "trees/${p.dirName}${CLONING}new")

    /** All of [p] is in [makingOf]: it gets its own folder and goes on the list. When either fails it is half made again. */
    @Synchronized fun finish(p: ProjectRecord) {
        val made = makingOf(p); val home = directoryOf(p)
        if (home.exists() || !made.renameTo(home)) throw java.io.IOException("the finished project couldn't be put in its place")
        try { commit(p) } catch (e: Throwable) { home.renameTo(made); throw e }
    }

    /** Forgets the project AND deletes its working tree (callers confirm with the user first). */
    @Synchronized fun remove(id: String) {
        val p = state.value.firstOrNull { it.id == id } ?: return
        deleteTree(directoryOf(p)); deleteTree(trashOf(p)); deleteTree(File(root, "drafts/${p.id}")); suggestionOf(p).delete()
        val next = state.value.filter { it.id != id }
        save(next); state.value = next
    }

    /** Half a clone, or half of what was in a zip, that the app was closed in the middle of. Ask before any clone starts. */
    fun leftovers(): List<File> {
        val listed = state.value.mapTo(HashSet()) { it.dirName }
        return File(root, "trees").listFiles().orEmpty().filter { it.isDirectory && CLONING in it.name && it.name !in listed }
    }
    fun clear(leftovers: List<File>) = leftovers.forEach(::deleteTree)

    fun find(id: String): ProjectRecord? = state.value.firstOrNull { it.id == id }

    /** [whole] is false when something in it couldn't be read, so a project may be missing. */
    private class Read(val list: List<ProjectRecord>, val whole: Boolean)

    private fun load(): List<ProjectRecord> {
        if (!file.isFile && !before.isFile) return emptyList()
        read(file)?.takeIf { it.whole }?.let { return it.list }
        val damaged = read(file)?.list.orEmpty()
        if (file.exists()) file.renameTo(File(root, "projects.damaged-${clock()}.json"))
        // The one before can still name a project that was deleted since, and miss one that was added.
        val known = (damaged + read(before)?.list.orEmpty()).distinctBy { it.dirName }.filter { directoryOf(it).isDirectory }
        val names = known.map { it.dirName }.toSet()
        val found = File(root, "trees").listFiles().orEmpty().filter { it.isDirectory && it.name !in names && CLONING !in it.name && !it.list().isNullOrEmpty() }.map(::recognise)
        return (known + found).sortedBy { it.name.lowercase() }.also { runCatching { save(it) } }
    }

    private fun read(from: File): Read? = runCatching {
        val a = JSONArray(from.readText())
        var whole = true
        val list = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i)
            val id = o?.optString("id").orEmpty(); val dir = o?.optString("dir").orEmpty()
            if (o == null || id.isEmpty() || dir.isEmpty()) { whole = false; return@mapNotNull null }
            if (dir.contains('/') || dir.contains("..")) return@mapNotNull null
            ProjectRecord(id, o.optString("name", dir), dir, o.optString("remote").takeIf { it.isNotEmpty() }, o.optLong("created"))
        }
        Read(list.sortedBy { it.name.lowercase() }, whole)
    }.getOrNull()

    /** A project known only by its folder: named after where it was cloned from, or else after the folder. */
    private fun recognise(dir: File): ProjectRecord {
        val url = runCatching { GitConfig.parseText(File(dir, ".git/config").readText()).run { remoteUrl("origin") ?: remoteNames().firstNotNullOfOrNull(::remoteUrl) } }.getOrNull()
            ?.takeIf { runCatching { checkAddress(it) }.isSuccess }
        val mark = dir.name.substringAfterLast('-', "")
        // Its unsaved changes and its trash are kept under its id, which the folder's name ends with the start of.
        val id = listOf("drafts", "trash").flatMap { File(root, it).list().orEmpty().toList() }.firstOrNull { mark.length == MARK && it.length > MARK && it.startsWith(mark) }
        return ProjectRecord(id ?: UUID.randomUUID().toString(), url?.let(::nameFromUrl) ?: dir.name.removeSuffix("-$mark").ifEmpty { dir.name }, dir.name, url, dir.lastModified())
    }

    private fun save(list: List<ProjectRecord>) {
        root.mkdirs()
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("dir", it.dirName).put("remote", it.remoteUrl ?: "").put("created", it.createdAtMs)) }
        val tmp = File(root, "projects.json.tmp")
        // On disk before it takes the other's place, or a phone that dies now could be left with an empty file.
        java.io.FileOutputStream(tmp).use { it.write(a.toString().toByteArray()); it.fd.sync() }
        if (read(file)?.whole == true) { before.delete(); file.renameTo(before) }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun slug(s: String) = s.lowercase().map { if (it.isLetterOrDigit() && it.code < 128) it else '-' }.joinToString("").trim('-').replace(Regex("-+"), "-").ifEmpty { "project" }.take(40)

    private fun deleteTree(f: File) {
        if (!java.nio.file.Files.isSymbolicLink(f.toPath()) && f.isDirectory) f.listFiles()?.forEach { deleteTree(it) }
        f.delete()
    }

    companion object {
        /** How much of a project's id its folder's name ends with. */
        private const val MARK = 6

        /** In the name of the folder a project is written into until all of it is there, also by the Git client while it clones. */
        private const val CLONING = dev.fonebrew.domain.gitcore.client.GitClient.HALF_MADE

        /** An address is kept in the open, so it can't carry a password. */
        fun checkAddress(url: String?) {
            val u = url?.trim() ?: return
            val who = u.substringAfter("://").substringBefore('/').substringBefore('@', "")
            // Over SSH a name in front is how it is written, as in git@github.com:you/repo.git, and the key is the sign-in.
            val ssh = u.startsWith("ssh://", ignoreCase = true) || "://" !in u && SSH.containsMatchIn(u)
            require(who.isEmpty() || ssh && ':' !in who) { "Put your sign-in under Git access, not in the address." }
        }
        private val SSH = Regex("^[^@:/]+@[^:/]+:.")

        /** `https://github.com/o/r.git` → `r` (a friendly default project name). */
        fun nameFromUrl(url: String): String = url.trim().trimEnd('/').removeSuffix(".git").substringAfterLast('/').substringAfterLast(':').ifEmpty { "project" }
    }
}
