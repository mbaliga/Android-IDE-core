package dev.fonebrew.domain.record.sessions

import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.RunJson
import dev.fonebrew.domain.record.RunStart
import java.io.InputStream
import java.io.InputStreamReader

/** A session of another tool, read into this app's own terms. */
data class ImportedSession(
    val tool: String,
    val start: RunStart,
    val events: List<RunEvent>,
    /** Lines that couldn't be read, and so aren't here. */
    val unreadable: Int,
)

class NotASession : Exception("That file isn't a Claude Code or Codex session, or a run record.")

/** Reads a session file without knowing beforehand whose it is. */
object SessionImport {
    /** Text kept from any one message or tool. Its size and hash are still of the whole. */
    const val MAX_TEXT = 16 * 1024

    fun read(input: InputStream): ImportedSession {
        val lines = SessionLines(input)
        val first = ArrayList<Map<String, Any?>>()
        val rest = lines.iterator()
        // The kind shows in the first few lines: some begin with bookkeeping.
        while (rest.hasNext() && first.size < 40) {
            first += rest.next()
            if (kindOf(first.last()) != null) break
        }
        val kind = first.firstNotNullOfOrNull(::kindOf) ?: throw NotASession()
        val all = first.asSequence() + rest.asSequence()
        return when (kind) {
            Kind.CLAUDE_CODE -> ClaudeCodeSession.read(all) { lines.unreadable }
            Kind.CODEX -> CodexSession.read(all) { lines.unreadable }
        }
    }

    private enum class Kind { CLAUDE_CODE, CODEX }

    private fun kindOf(line: Map<String, Any?>): Kind? = when {
        line["type"] == "session_meta" || line["type"] == "response_item" || line["type"] == "turn_context" -> Kind.CODEX
        // The first versions wrote the header and the items bare.
        "type" !in line && line["id"] is String && line["timestamp"] is String && ("instructions" in line || "git" in line) -> Kind.CODEX
        line["sessionId"] is String && line["type"] in setOf("user", "assistant", "system", "attachment") && line["uuid"] is String -> Kind.CLAUDE_CODE
        else -> null
    }
}

/** The JSON objects of a JSON Lines file, one at a time. A line too long to be worth holding is counted and passed over. */
internal class SessionLines(private val input: InputStream, private val maxChars: Int = 24 * 1024 * 1024) : Iterable<Map<String, Any?>> {
    var unreadable = 0
        private set

    override fun iterator(): Iterator<Map<String, Any?>> = iterator {
        val reader = InputStreamReader(input, Charsets.UTF_8).buffered(64 * 1024)
        val line = StringBuilder()
        var tooLong = false
        val chunk = CharArray(16 * 1024)
        suspend fun SequenceScope<Map<String, Any?>>.done() {
            val text = line.toString()
            line.setLength(0)
            if (line.capacity() > 1024 * 1024) line.trimToSize()
            if (tooLong) unreadable++ else if (text.isNotBlank()) RunJson.read(text)?.let { yield(it) } ?: run { unreadable++ }
            tooLong = false
        }
        while (true) {
            val n = reader.read(chunk)
            if (n < 0) break
            var from = 0
            for (i in 0 until n) if (chunk[i] == '\n') {
                if (!tooLong) line.append(chunk, from, i - from)
                done()
                from = i + 1
            }
            if (!tooLong) line.append(chunk, from, n - from)
            if (line.length > maxChars) { tooLong = true; line.setLength(0) }
        }
        done()
    }
}
