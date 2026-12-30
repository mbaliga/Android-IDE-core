package dev.fonebrew.data.docs

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.fonebrew.domain.docs.DocKind
import dev.fonebrew.domain.docs.DocSearch
import dev.fonebrew.domain.docs.DocSection
import dev.fonebrew.domain.docs.DocumentReader
import dev.fonebrew.domain.docs.ReadDocument
import dev.fonebrew.domain.docs.ReadResult
import dev.fonebrew.domain.docs.sizeText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** A document kept on the phone, as a list shows it. */
data class DocRecord(
    val id: String,
    val title: String,
    val kind: DocKind,
    val units: Int,
    val words: Int,
    val addedAt: Long,
    /** The kept copy's file name, or null for text that never was a file. */
    val original: String?,
) {
    val size: String get() = sizeText(kind, units, words)
}

sealed interface AddResult {
    data class Added(val record: DocRecord) : AddResult
    data class Failed(val reason: String) : AddResult
}

/** The one thing a chat needs from the library. */
fun interface DocumentLookup {
    /** The document ready to search, or null when it is no longer on this phone. */
    suspend fun search(id: String): DocSearch?
}

/**
 * The documents you have added, in the app's private files: a copy of the original (so a page can be
 * shown again after the source moves), the text that was read out of it, and nothing anywhere else.
 * A document's id comes from its bytes, so adding the same file twice keeps one.
 */
class DocumentStore(
    private val root: File,
    private val cache: File,
    private val reader: DocumentReader,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : DocumentLookup {

    private val _documents = MutableStateFlow(load())
    /** Newest first. */
    val documents: StateFlow<List<DocRecord>> = _documents.asStateFlow()
    private val lock = Mutex()

    // Reading a book back and counting its words takes a moment; the last few stay ready.
    private val ready = object : LinkedHashMap<String, DocSearch>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, DocSearch>) = size > KEPT_READY
    }

    suspend fun add(context: Context, uri: Uri): AddResult = withContext(io) {
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment ?: "Document"
        val stream = runCatching { resolver.openInputStream(uri) }.getOrNull() ?: return@withContext AddResult.Failed("That file couldn't be opened.")
        add(stream, name)
    }

    /** Copies [input] in, reads it, and keeps both. Nothing is kept when it can't be read. */
    suspend fun add(input: java.io.InputStream, name: String): AddResult = withContext(io) {
        cache.mkdirs()
        val temp = try { File.createTempFile("adding", null, cache) } catch (e: java.io.IOException) { input.close(); return@withContext AddResult.Failed(noRoom(e) ?: "It couldn't be kept on this phone. Try again.") }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            input.use { from ->
                temp.outputStream().use { to ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = from.read(buf)
                        if (n < 0) break
                        size += n
                        if (size > DocumentReader.MAX_BYTES) return@withContext AddResult.Failed("That file is larger than ${DocumentReader.MAX_BYTES / (1024 * 1024)} MB, more than this phone can read at once.")
                        digest.update(buf, 0, n)
                        to.write(buf, 0, n)
                    }
                }
            }
            val id = hex(digest)
            _documents.value.firstOrNull { it.id == id }?.let { return@withContext AddResult.Added(touch(it)) }
            when (val r = reader.read(temp, name)) {
                is ReadResult.Failed -> AddResult.Failed(r.reason)
                is ReadResult.Ok -> AddResult.Added(keep(id, r.document, temp, name))
            }
        } catch (e: java.io.IOException) {
            AddResult.Failed(noRoom(e) ?: "That file couldn't be read all the way through.")
        } finally {
            temp.delete()
        }
    }

    /** Pasted text, a fetched page, or a chat turned into something a loop can work from. */
    suspend fun addText(text: String, name: String): AddResult = withContext(io) {
        when (val r = reader.text(text, name)) {
            is ReadResult.Failed -> AddResult.Failed(r.reason)
            is ReadResult.Ok -> add(r.document)
        }
    }

    suspend fun add(document: ReadDocument): AddResult = withContext(io) {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(document.title.toByteArray())
        document.sections.forEach { digest.update(it.label.toByteArray()); digest.update(it.text.toByteArray()) }
        val id = hex(digest)
        val had = _documents.value.firstOrNull { it.id == id }
        try { AddResult.Added(if (had != null) touch(had) else keep(id, document, null, null)) } catch (e: java.io.IOException) { AddResult.Failed(noRoom(e) ?: "It couldn't be kept on this phone. Try again.") }
    }

    private fun noRoom(e: java.io.IOException): String? = dev.fonebrew.domain.net.Trouble.words(e.message, "").takeIf { e.message.orEmpty().contains("ENOSPC") || e.message.orEmpty().contains("No space left") }

    override suspend fun search(id: String): DocSearch? = withContext(io) {
        lock.withLock { ready[id] } ?: read(id)?.let { DocSearch(id, it) }?.also { lock.withLock { ready[id] = it } }
    }

    suspend fun remove(id: String) = withContext(io) {
        lock.withLock {
            ready.remove(id)
            File(root, id).deleteRecursively()
            save(_documents.value.filterNot { it.id == id })
        }
    }

    /** What is kept for a document: the text read out of it, and the original where there was one. */
    fun filesOf(id: String): List<File> = File(root, id).listFiles { f -> f.isFile }.orEmpty().toList()

    /** Lists documents whose files were just put back in place. One without its text is left out. */
    suspend fun bringIn(records: List<DocRecord>): Int = withContext(io) {
        lock.withLock {
            val here = _documents.value.map { it.id }.toSet()
            val new = records.filter { r ->
                r.id !in here && ID.matches(r.id) && (r.original == null || ORIGINAL.matches(r.original)) && File(File(root, r.id), TEXT).isFile
            }.distinctBy { it.id }
            if (new.isNotEmpty()) save((new + _documents.value).sortedByDescending { it.addedAt })
            new.size
        }
    }

    /** The kept copy, for showing a page as it was printed. */
    fun original(id: String): File? {
        val name = _documents.value.firstOrNull { it.id == id }?.original ?: return null
        return File(File(root, id), name).takeIf { it.isFile }
    }

    private suspend fun keep(id: String, document: ReadDocument, source: File?, name: String?): DocRecord = lock.withLock {
        val dir = File(root, id).apply { mkdirs() }
        // Its own name could hold anything; only the ending is worth keeping.
        val kept = source?.let {
            val ext = name.orEmpty().substringAfterLast('.', "").lowercase().filter(Char::isLetterOrDigit).take(8)
            val f = File(dir, if (ext.isEmpty()) "original" else "original.$ext")
            it.copyTo(f, overwrite = true)
            f.name
        }
        File(dir, TEXT).writeText(encode(document))
        val record = DocRecord(id, document.title, document.kind, document.units, document.words, now(), kept)
        ready[id] = DocSearch(id, document)
        save(listOf(record) + _documents.value.filterNot { it.id == id })
        record
    }

    private suspend fun touch(record: DocRecord): DocRecord = lock.withLock {
        record.copy(addedAt = now()).also { r -> save(listOf(r) + _documents.value.filterNot { it.id == r.id }) }
    }

    private fun read(id: String): ReadDocument? = runCatching {
        val r = _documents.value.firstOrNull { it.id == id } ?: return null
        val o = JSONObject(File(File(root, id), TEXT).readText())
        val a = o.getJSONArray("sections")
        ReadDocument(r.title, r.kind, (0 until a.length()).map { i -> a.getJSONObject(i).let { DocSection(it.optString("label"), it.optString("text")) } }, r.units)
    }.getOrNull()

    private fun encode(d: ReadDocument): String =
        JSONObject().put("sections", JSONArray().apply { d.sections.forEach { put(JSONObject().put("label", it.label).put("text", it.text)) } }).toString()

    private fun save(list: List<DocRecord>) {
        root.mkdirs()
        val json = JSONArray().apply {
            list.forEach {
                put(
                    JSONObject().put("id", it.id).put("title", it.title).put("kind", it.kind.name).put("units", it.units)
                        .put("words", it.words).put("addedAt", it.addedAt).put("original", it.original ?: ""),
                )
            }
        }.toString()
        // Written beside and swapped in, so a crash halfway never loses the list.
        val next = File(root, "$INDEX.new")
        next.writeText(json)
        if (!next.renameTo(File(root, INDEX))) File(root, INDEX).writeText(json)
        _documents.value = list
    }

    private fun load(): List<DocRecord> = runCatching {
        val a = JSONArray(File(root, INDEX).readText())
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val kind = runCatching { DocKind.valueOf(o.optString("kind")) }.getOrNull() ?: return@mapNotNull null
            DocRecord(o.getString("id"), o.optString("title"), kind, o.optInt("units"), o.optInt("words"), o.optLong("addedAt"), o.optString("original").ifEmpty { null })
        }
    }.getOrDefault(emptyList())

    private fun hex(d: MessageDigest) = d.digest().take(12).joinToString("") { "%02x".format(it) }

    private companion object {
        const val INDEX = "documents.json"
        val ID = Regex("[0-9a-f]{8,64}")
        val ORIGINAL = Regex("original(\\.[a-z0-9]{1,8})?")
        const val TEXT = "text.json"
        const val KEPT_READY = 4
    }
}
