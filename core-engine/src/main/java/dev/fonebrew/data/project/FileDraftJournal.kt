package dev.fonebrew.data.project

import dev.fonebrew.domain.project.Draft
import dev.fonebrew.domain.project.DraftJournal
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Crash journal for unsaved editor buffers: one small JSON file per (project, path) under
 * [dir] (inside app-private storage, NOT inside the working tree, so a draft can never be committed
 * by accident). Writes are atomic (temp + rename); a corrupt file reads as "no draft".
 */
class FileDraftJournal(private val dir: File) : DraftJournal {
    private fun fileFor(path: String): File {
        val h = MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
        return File(dir, "$h.json")
    }

    override fun put(draft: Draft) {
        dir.mkdirs()
        val f = fileFor(draft.path)
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(JSONObject().put("path", draft.path).put("base", draft.baseRevision ?: JSONObject.NULL).put("text", draft.text).put("at", draft.savedAtMs).toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    override fun get(path: String): Draft? = runCatching {
        val o = JSONObject(fileFor(path).readText())
        if (o.getString("path") != path) return null
        Draft(path, o.optString("base").takeIf { it.isNotEmpty() && it != "null" }, o.getString("text"), o.optLong("at"))
    }.getOrNull()

    override fun clear(path: String) { fileFor(path).delete() }
}
