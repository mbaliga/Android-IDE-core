package dev.fonebrew.data

import dev.fonebrew.domain.git.GitContentsApi
import dev.fonebrew.domain.git.GitHost
import dev.fonebrew.domain.net.Trouble
import org.json.JSONArray

/**
 * Read-only repo browse — the first step of the coding assistant
 * (docs/design/coding-assistant.md): list a directory, open a file. Talks only to
 * the user's host: the contents REST API, or Git itself where there is none
 * ([dev.fonebrew.domain.git.GitHostKind.usesGitForFiles]). Network is owner-verified.
 */
class GitBrowse(private val transport: GitTransport, private val mirrors: GitMirrors? = null) {

    data class Entry(val name: String, val path: String, val isDir: Boolean)

    /** List [path] ("" = repo root); directories first, then files, alphabetical. */
    suspend fun list(host: GitHost, token: String, path: String): Result<List<Entry>> = kept {
        if (host.kind.usesGitForFiles) {
            val mirror = mirror(host, token)
            // The top is asked for when browsing starts, so that is when to look for something newer.
            if (path.isBlank()) mirror.refresh() else mirror.ready()
            return@kept (mirror.list(path) ?: error(if (path.isBlank()) "There is nothing in it yet." else "There is no folder called $path."))
                .map { Entry(it.name, it.path, it.isDir) }
                .sortedWith(compareByDescending<Entry> { it.isDir }.thenBy { it.name.lowercase() })
        }
        val r = transport.execute(GitContentsApi.listDir(host, path, token))
        if (r.code !in 200..299) error(Trouble.answered(host.displayName, r.code, Trouble.reasonIn(r.body)))
        val arr = JSONArray(r.body)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Entry(o.getString("name"), o.getString("path"), o.optString("type") == "dir")
        }.sortedWith(compareByDescending<Entry> { it.isDir }.thenBy { it.name.lowercase() })
    }

    /** Fetch + decode a file's text. */
    suspend fun read(host: GitHost, token: String, path: String): Result<String> = kept {
        if (host.kind.usesGitForFiles) {
            return@kept mirror(host, token).also { it.ready() }.read(path).let { it ?: error("There is no file called $path.") }.let { exactText(it) ?: error("${path.substringAfterLast('/')} can't be opened here. It is too large, or its letters aren't in the usual form, UTF-8, and saving it would damage them.") }
        }
        val r = transport.execute(GitContentsApi.getFile(host, path, token))
        if (r.code !in 200..299) error(Trouble.answered(host.displayName, r.code, Trouble.reasonIn(r.body)))
        decodeContentsBody(r.body) ?: error("${path.substringAfterLast('/')} can't be opened here. It is too large, or its letters aren't in the usual form, UTF-8, and saving it would damage them.")
    }

    private fun mirror(host: GitHost, token: String) = (mirrors ?: error("Git isn't set up here.")).of(host, token)
}
