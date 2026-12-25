package dev.fonebrew.data.project

import dev.fonebrew.domain.project.Draft
import dev.fonebrew.domain.project.DraftJournal
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Crash journal for the unsaved editor buffers of ONE project: one small JSON file per path under
 * [dir] (inside app-private storage, NOT inside the working tree, so a draft can never be committed
 * by accident). Writes are atomic (temp + rename); a corrupt file reads as "no draft".
 *
 * Every project used to share one folder, so a README in two of them was one draft. [shared] is that
 * folder: a draft there is moved here the first time it is asked for, if [mine] says it was written on
 * top of this project's file. Any other is left where it is.
 */
class FileDraftJournal(private val dir: File, private val shared: File? = null, private val mine: (Draft) -> Boolean = { false }) : DraftJournal {
    private fun fileFor(path: String, dir: File = this.dir): File {
        val h = MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
        return File(dir, "$h.json")
    }

    override fun put(draft: Draft): Boolean {
        val f = fileFor(draft.path)
        val tmp = File(dir, f.name + ".tmp")
        return try {
            dir.mkdirs()
            tmp.writeText(JSONObject().put("path", draft.path).put("base", draft.baseRevision ?: JSONObject.NULL).put("text", draft.text).put("at", draft.savedAtMs).toString())
            tmp.renameTo(f) || run { f.delete(); tmp.renameTo(f) }
        } catch (_: IOException) { tmp.delete(); false }
    }

    override fun get(path: String): Draft? = read(fileFor(path))?.takeIf { it.path == path } ?: old(path)

    private fun old(path: String): Draft? {
        val f = fileFor(path, shared ?: return null)
        val d = read(f)?.takeIf { it.path == path && mine(it) } ?: return null
        if (put(d)) f.delete()
        return d
    }

    private fun read(f: File): Draft? = runCatching {
        val o = JSONObject(f.readText())
        Draft(o.getString("path"), o.optString("base").takeIf { it.isNotEmpty() && it != "null" }, o.getString("text"), o.optLong("at"))
    }.getOrNull()

    override fun clear(path: String) { fileFor(path).delete() }

    override fun paths(): Set<String> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { read(it)?.path }.toSet()
}
