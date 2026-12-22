package dev.fonebrew.data.record

import dev.fonebrew.domain.record.Chain
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.RunFormat
import dev.fonebrew.domain.record.RunRecord
import dev.fonebrew.domain.record.RunRecordFile
import dev.fonebrew.domain.record.RunRecordWriter
import dev.fonebrew.domain.record.RunRecorder
import dev.fonebrew.domain.record.RunStart
import dev.fonebrew.domain.record.RunSummary
import dev.fonebrew.domain.record.SecretRemover
import dev.fonebrew.domain.record.sessions.NotASession
import dev.fonebrew.domain.record.sessions.SessionImport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.Executors

/**
 * Every run, one file each, in the app's own folder. They are written as the run goes, so one that was cut
 * short still says how far it got. Nothing here sends anything anywhere: a record leaves the phone only
 * when its owner saves it somewhere.
 */
class RunRecords(
    private val dir: File,
    /** Values that must never be written down, such as the keys this phone holds. */
    private val secrets: () -> Collection<String>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** One line at a time, in order, and off the thread that draws. */
    private val writing = Executors.newSingleThreadExecutor { r -> Thread(r, "run-records").apply { isDaemon = true } }
    private val writer = writing.asCoroutineDispatcher()

    private val _runs = MutableStateFlow<List<RunSummary>?>(null)
    /** Newest first; null until they have been looked up once. */
    val runs: StateFlow<List<RunSummary>?> = _runs.asStateFlow()

    fun begin(start: RunStart): RunRecorder {
        val file = file(start.id) ?: return RunRecorder.NONE
        return Live(start.id) { sink, clean -> RunRecordWriter.begin(start, sink, clock, clean) }.also { it.open(file) }
    }

    /** Adds to a run that is over: the person's yes to a change, the commit it became. */
    fun addTo(id: String?, events: List<RunEvent>) {
        val file = id?.let(::file) ?: return
        if (events.isEmpty()) return
        writing.execute {
            runCatching {
                val last = lastLines(file, 1).lastOrNull() ?: return@runCatching
                file.appendingWriter { sink ->
                    val w = RunRecordWriter.goOn(id, last, sink, clock, SecretRemover(secrets)) ?: return@appendingWriter
                    events.forEach(w::record)
                    w.seal()
                }
            }
        }
    }

    private inner class Live(override val id: String, private val make: ((String) -> Unit, (String) -> String) -> RunRecordWriter) : RunRecorder {
        private var out: java.io.Writer? = null
        private var to: RunRecordWriter? = null

        fun open(file: File) = writing.execute {
            runCatching {
                dir.mkdirs()
                val w = file.bufferedWriter()
                out = w
                to = make({ line -> w.write(line); w.write("\n"); w.flush() }, SecretRemover(secrets().toList().let { known -> { known } }))
            }
            refreshNow()
        }

        override fun record(event: RunEvent) {
            val at = clock()
            writing.execute {
                to?.record(stamped(event, at))
                if (event is RunEvent.Ended) {
                    runCatching { out?.close() }
                    out = null; to = null
                    refreshNow()
                }
            }
        }
    }

    suspend fun refresh() = withContext(writer) { refreshNow() }

    private fun refreshNow() {
        _runs.value = files().mapNotNull { f ->
            runCatching {
                val first = f.bufferedReader().use { it.readLine() } ?: return@runCatching null
                RunSummary.of(first, lastLines(f, 6).lastOrNull { "\"type\":\"${RunFormat.END}\"" in it })
            }.getOrNull()
        }.sortedByDescending { it.startedAt }
    }

    suspend fun open(id: String): RunRecord? = withContext(io) {
        val f = file(id)?.takeIf { it.exists() } ?: return@withContext null
        runCatching { f.bufferedReader().useLines { RunRecordFile.read(it) } }.getOrNull()
    }

    /** Writes one run to [out]: byte for byte as it is kept, or without the words anyone wrote. */
    suspend fun save(id: String, withContents: Boolean, out: OutputStream) = withContext(io) {
        val f = file(id)?.takeIf { it.exists() } ?: error("That run isn't on this phone any more.")
        out.use { o ->
            if (withContents) f.inputStream().use { it.copyTo(o) } else {
                val record = f.bufferedReader().useLines { RunRecordFile.read(it) }
                val w = o.bufferedWriter()
                for (l in RunRecordFile.withoutContents(record, lastLines(f, 1).lastOrNull())) { w.write(l); w.write("\n") }
                w.flush()
            }
        }
    }

    suspend fun delete(id: String) = withContext(writer) { file(id)?.delete(); refreshNow() }

    data class Imported(val id: String, val from: String, val unreadable: Int)

    /** Reads a Claude Code or Codex session, or a run record saved from any phone, and keeps it as a run. */
    suspend fun import(input: InputStream): Imported = withContext(writer) {
        val start = BufferedInputStream(input, 64 * 1024)
        start.mark(8 * 1024)
        val head = ByteArray(4 * 1024).let { b -> String(b, 0, start.read(b).coerceAtLeast(0), Charsets.UTF_8) }
        start.reset()
        val imported = if ("\"format\":\"${RunFormat.NAME}\"" in head) copyOf(start) else {
            val s = SessionImport.read(start)
            val file = file(s.start.id) ?: throw NotASession()
            dir.mkdirs()
            file.appendingWriter { sink ->
                val w = RunRecordWriter.begin(s.start, sink, clock, SecretRemover(secrets))
                s.events.forEach(w::record)
                if (w.failed) error("That session couldn't be kept. Is the phone full?")
            }
            Imported(s.start.id, s.tool, s.unreadable)
        }
        refreshNow()
        imported
    }

    private fun copyOf(input: InputStream): Imported {
        dir.mkdirs()
        val temp = File.createTempFile("incoming", ".new", dir)
        try {
            temp.outputStream().use { input.copyTo(it) }
            val r = temp.bufferedReader().useLines { RunRecordFile.read(it) }
            val id = r.start?.text("id")?.takeIf { file(it) != null } ?: throw NotASession()
            val to = file(id)!!
            // The one here may have been added to since; the one coming in never replaces it.
            if (!to.exists()) temp.renameTo(to)
            return Imported(id, r.start?.text("title").orEmpty(), r.skipped + if (r.chain is Chain.Broken) 1 else 0)
        } finally {
            temp.delete()
        }
    }

    /** Waits for everything said so far to be on the phone. */
    suspend fun settle() = withContext(writer) { }

    private fun files(): List<File> = dir.listFiles { f -> f.isFile && f.name.endsWith(RunFormat.EXTENSION) }.orEmpty().toList()

    /** Null for a name that could lead somewhere else: an id can come from a file someone sent. */
    private fun file(id: String): File? = if (ID.matches(id)) File(dir, id + RunFormat.EXTENSION) else null

    private companion object {
        val ID = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,79}")

        fun stamped(e: RunEvent, at: Long): RunEvent = if (e.at != null) e else when (e) {
            is RunEvent.ModelTurn -> e.copy(at = at)
            is RunEvent.ContextPart -> e.copy(at = at)
            is RunEvent.ToolUse -> e.copy(at = at)
            is RunEvent.Approval -> e.copy(at = at)
            is RunEvent.FileTouch -> e.copy(at = at)
            is RunEvent.CommitMade -> e.copy(at = at)
            is RunEvent.Choice -> e.copy(at = at)
            is RunEvent.Check -> e.copy(at = at)
            is RunEvent.Note -> e.copy(at = at)
            is RunEvent.Ended -> e.copy(at = at)
        }

        inline fun File.appendingWriter(use: ((String) -> Unit) -> Unit) = java.io.FileOutputStream(this, true).bufferedWriter().use { w -> use { l -> w.write(l); w.write("\n") } }

        /** The last [n] lines, read from the end: a record can be long and a list has many. */
        fun lastLines(f: File, n: Int): List<String> = RandomAccessFile(f, "r").use { r ->
            var from = r.length()
            var bytes = ByteArray(0)
            while (from > 0) {
                val take = minOf(from, 64L * 1024).toInt()
                from -= take
                r.seek(from)
                val block = ByteArray(take).also(r::readFully)
                bytes = block + bytes
                if (bytes.count { it == '\n'.code.toByte() } > n) break
            }
            val lines = String(bytes, Charsets.UTF_8).split('\n').filter { it.isNotBlank() }
            lines.takeLast(n)
        }
    }
}
