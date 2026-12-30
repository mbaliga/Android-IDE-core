package dev.fonebrew.data

import dev.fonebrew.domain.model.OwnModel
import dev.fonebrew.domain.net.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Downloads a GGUF over HTTPS into [LocalModelStore]'s directory (handoff §0: a
 * user-initiated model download is sanctioned egress). Streams progress; writes to
 * a .part file and renames on success so a partial download is never mistaken for
 * a usable model.
 *
 * Interrupted downloads resume: the .part is kept on any failure and a retry asks
 * the server for the remainder via a Range request ([DownloadResume] decides how
 * to treat the answer), and only if the file there is still the same one. The .part is deleted on explicit
 * user cancel, or when it turns out to be the beginning of something else.
 */
class ModelDownloader(
    private val targetDir: File,
    private val onSaved: () -> Unit,
) {

    data class Progress(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val done: Boolean = false,
        val error: String? = null,
        /** Non-zero when this run continued an interrupted .part. */
        val resumedFrom: Long = 0,
    ) {
        val fraction: Float get() = if (totalBytes <= 0) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val calls = java.util.concurrent.ConcurrentHashMap<String, okhttp3.Call>()

    /** Ends the connection for [fileName], so a transfer that waits for its next bytes stops at once. */
    fun hangUp(fileName: String) { calls[fileName]?.cancel() }

    fun partFile(fileName: String): File = File(targetDir, "$fileName.part")

    /** Explicit user cancel is the one moment the partial file is discarded. */
    fun discardPart(fileName: String) {
        for (f in listOf(partFile(fileName), originFile(fileName), copyFile(fileName))) runCatching { f.delete() }
    }

    /** Where the `.part` came from ([DownloadResume.Origin]). */
    private fun originFile(fileName: String): File = File(targetDir, "$fileName.part.from")
    private fun origin(fileName: String): DownloadResume.Origin? = runCatching { DownloadResume.Origin.decode(originFile(fileName).readText()) }.getOrNull()

    private fun copyFile(fileName: String): File = File(targetDir, fileName + COPYING)

    /**
     * Download [url] into a file named [fileName]. Emits progress; the terminal
     * emission has [Progress.done] true (success) or [Progress.error] set. Cancel
     * by cancelling collection — the .part file is left for a future resume.
     */
    fun download(url: String, fileName: String): Flow<Progress> = flow {
        if (!fetch(url, fileName)) {
            // What was here isn't the beginning of the file that is there now. Once more, from the start.
            discardPart(fileName)
            fetch(url, fileName)
        }
    }.flowOn(Dispatchers.IO)

    /** False when nothing was fetched and it has to be asked for again from the start. */
    private suspend fun FlowCollector<Progress>.fetch(url: String, fileName: String): Boolean {
        val target = File(targetDir, fileName)
        val part = partFile(fileName)
        val partBytes = if (part.exists()) part.length() else 0L
        val from = if (partBytes > 0) origin(fileName) else null
        val plan = DownloadResume.plan(partBytes, from, url)
        if (plan.startOver) return false

        val request = try {
            Request.Builder().url(url)
                .apply { plan.rangeHeader?.let { header("Range", it) }; plan.ifRange?.let { header("If-Range", it) } }
                .build()
        } catch (e: Exception) {
            emit(Progress(0, 0, error = "That address can't be used. Check that it is written right."))
            return true
        }

        try {
            client.newCall(request).also { calls[fileName] = it }.execute().use { response ->
                val etag = response.header("ETag")
                val dated = response.header("Last-Modified")
                if (DownloadResume.changed(response.code, from, etag, dated)) return false
                val outcome = DownloadResume.interpret(
                    response.code,
                    response.header("Content-Range"),
                    partBytes,
                )
                if (outcome.error != null) {
                    emit(Progress(partBytes, 0, error = outcome.error)) // .part kept
                    return@use
                }
                if (outcome.askAgain) return false
                if (outcome.alreadyComplete) {
                    if (part.renameTo(target)) {
                        originFile(fileName).delete()
                        onSaved()
                        emit(Progress(partBytes, partBytes, done = true, resumedFrom = partBytes))
                    } else {
                        emit(Progress(partBytes, partBytes, error = NOT_KEPT))
                    }
                    return@use
                }

                val body = response.body ?: run {
                    emit(Progress(partBytes, 0, error = "The file came back empty. Try again later."))
                    return@use
                }
                val resumedFrom = outcome.startAt
                val append = resumedFrom > 0
                var downloaded = resumedFrom
                val total = body.contentLength().let { if (it >= 0) it + resumedFrom else it }
                val type = response.header("Content-Type")
                DownloadResume.problem(1, 1, type)?.let { emit(Progress(partBytes, 0, error = it)); return@use }
                if (total > 0) noRoom(total - resumedFrom)?.let { emit(Progress(partBytes, total, error = it)); return@use }
                val whole = DownloadResume.fingerprint(generateSequence(response) { it.priorResponse }.map { it.header("X-Linked-ETag") }.toList())
                // Before the first byte, or a file broken off here would be gone on with later as if it were still the same.
                if (!append) originFile(fileName).writeText(DownloadResume.Origin(url, DownloadResume.Origin.mark(etag, dated)).encode())
                body.byteStream().use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buf = ByteArray(1 shl 16)
                        var lastEmit = downloaded
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            // Throttle emissions to ~every 2 MB to avoid flooding.
                            if (downloaded - lastEmit >= 2_000_000L) {
                                lastEmit = downloaded
                                emit(Progress(downloaded, total, resumedFrom = resumedFrom))
                            }
                        }
                    }
                }
                val problem = DownloadResume.problem(downloaded, total, type)
                if (problem != null) {
                    emit(Progress(downloaded, total, error = problem))
                } else if (part.length() != downloaded || (whole != null && sha256(part) != whole)) {
                    discardPart(fileName)
                    emit(Progress(0, total, error = "The file didn't arrive the way it was sent, so it was thrown away. Try again."))
                } else if (part.renameTo(target)) {
                    originFile(fileName).delete()
                    onSaved()
                    emit(Progress(downloaded, total, done = true, resumedFrom = resumedFrom))
                } else {
                    emit(Progress(downloaded, total, error = NOT_KEPT))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            // Never let a network/IO failure crash the app — surface it. The .part
            // stays on disk so a retry resumes instead of starting over.
            emit(Progress(if (part.exists()) part.length() else 0L, 0, error = Trouble.of(e, "The download stopped. Try again and it goes on from there.")))
        }
        return true
    }

    private suspend fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) { currentCoroutineContext().ensureActive(); val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Why [size] more bytes don't fit here, or null. */
    fun noRoom(size: Long): String? = OwnModel.room(size, targetDir.usableSpace)

    /** A model file the person picked on this phone. [size] is below zero when whoever holds it didn't say. */
    class Picked(val size: Long, val open: () -> InputStream?)

    /**
     * Copies [from] in under [fileName]. It has another name until it is whole, and nothing of it stays when it is
     * stopped or breaks off: a copy is quick to begin again, and half a file is only in the way.
     */
    fun copyIn(from: Picked, fileName: String): Flow<Progress> = flow {
        val half = copyFile(fileName)
        try {
            noRoom(from.size)?.let { emit(Progress(0, from.size, error = it)); return@flow }
            val input = from.open() ?: run { emit(Progress(0, from.size, error = NOT_READ)); return@flow }
            var copied = 0L
            input.use { source ->
                val first = ByteArray(OwnModel.HEADER_BYTES)
                var n = 0
                while (n < first.size) { val r = source.read(first, n, first.size - n); if (r < 0) break; n += r }
                OwnModel.header(first.copyOf(n))?.let { emit(Progress(0, from.size, error = it)); return@flow }
                FileOutputStream(half).use { out ->
                    out.write(first)
                    copied = n.toLong()
                    val buf = ByteArray(1 shl 17)
                    var shown = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val r = source.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        copied += r
                        if (copied - shown >= 8_000_000L) { shown = copied; emit(Progress(copied, from.size)) }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (from.size > 0 && copied < from.size) emit(Progress(copied, from.size, error = NOT_READ))
            else if (half.renameTo(File(targetDir, fileName))) { onSaved(); emit(Progress(copied, copied, done = true)) }
            else emit(Progress(copied, from.size, error = NOT_COPIED))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(Progress(0, from.size, error = if (targetDir.usableSpace < 5_000_000L) NOT_COPIED else NOT_READ))
        } finally {
            half.delete()
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        private const val NOT_KEPT = "The file came, but couldn't be kept. Make some room on this phone and try again."
        private const val NOT_COPIED = "It couldn't be copied. Make some room on this phone and try again."
        private const val NOT_READ = "That file couldn't be read to its end. Try again, or put it on this phone first."
        private const val COPYING = ".copying"

        /** What a copy left when the app was closed in the middle of it. Only for when nothing can be copying yet. */
        fun clearHalfCopies(dir: File) { dir.listFiles { f -> f.name.endsWith(COPYING) }?.forEach { it.delete() } }
    }
}
