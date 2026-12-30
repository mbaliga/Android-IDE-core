package dev.fonebrew.domain.project

import dev.fonebrew.domain.editor.buffer.OpenResult
import dev.fonebrew.domain.editor.buffer.TextBuffer
import kotlinx.coroutines.CancellationException

/**
 * What a command changed in a project. A formatter, an install or a test that rewrites its own samples writes
 * files the agent never named, and the person has to be able to see those as well. Git's own status says which
 * files to look at, so what a project ignores is left out here too.
 */
class CommandTraces(private val git: ProjectGit, private val path: String, private val files: ProjectWorkspace) {
    private sealed interface Seen {
        data class Text(val text: String) : Seen
        data object Missing : Seen
        /** A picture, or something too long to show: only that it changed can be told. */
        data class Other(val revision: String?) : Seen
    }

    class Before internal constructor(internal val dirty: Map<String, Any>, internal val head: String?)

    data class Change(val path: String, val old: String?, val new: String?)

    /** [unseen] changed as well, but there is nothing to show or to put back. */
    data class Found(val changes: List<Change>, val unseen: List<String>)

    suspend fun before(): Before? = quietly { git.status(path).let { s -> Before(s.files.associate { it.path to look(it.path) }, s.head) } }

    suspend fun since(b: Before?): Found {
        val s = b?.let { quietly { git.status(path) } } ?: return Found(emptyList(), emptyList())
        val changes = ArrayList<Change>(); val unseen = ArrayList<String>()
        for (p in (b.dirty.keys + s.files.map { it.path }).toSortedSet()) {
            val now = look(p)
            val then = b.dirty[p] ?: atHead(p)
            if (then == now) continue
            if (then is Seen.Other || now is Seen.Other) unseen += p
            else changes += Change(p, (then as? Seen.Text)?.text, (now as? Seen.Text)?.text)
        }
        return Found(changes, unseen)
    }

    private fun look(p: String): Seen {
        val revision = files.revisionOf(p) ?: return Seen.Missing
        return textIn(runCatching { files.read(p, MAX_BYTES).bytes }.getOrNull())?.let(Seen::Text) ?: Seen.Other(revision)
    }

    /** A file nobody had touched before the command is the way the last commit has it. */
    private suspend fun atHead(p: String): Seen {
        val bytes = quietly { git.atHead(path, p) } ?: return Seen.Missing
        return (if (bytes.size > MAX_BYTES) null else textIn(bytes))?.let(Seen::Text) ?: Seen.Other(null)
    }

    private fun textIn(bytes: ByteArray?): String? = bytes?.let { b -> runCatching { (TextBuffer.open(b) as? OpenResult.Opened)?.buffer?.toString() }.getOrNull() }

    private suspend fun <T> quietly(f: suspend () -> T): T? = try { f() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    private companion object { const val MAX_BYTES = 1L shl 20 }
}
