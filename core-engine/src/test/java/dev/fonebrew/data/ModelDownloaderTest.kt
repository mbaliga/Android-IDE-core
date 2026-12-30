// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.file.Files

/** Downloads from a real server on this machine: only a whole file may end up under the model's name. */
class ModelDownloaderTest {
    private val dir: File = Files.createTempDirectory("models").toFile()
    private val file = ByteArray(5_000) { (it % 251).toByte() }
    private val ranges = mutableListOf<String?>()
    private val ifRanges = mutableListOf<String?>()
    private var answer: (HttpExchange, String?) -> Unit = ::likeAServer
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).also { s ->
        kotlin.concurrent.thread(isDaemon = true) {
            while (true) {
                val sock = try { s.accept() } catch (_: SocketException) { break }
                sock.use { runCatching { val x = HttpExchange(it); val r = x.asked["range"]; ranges += r; ifRanges += x.asked["if-range"]; answer(x, r) } }
            }
        }
    }

    /** One question and its answer, on a plain socket: Android's own classes have no small server in them. */
    private class HttpExchange(sock: Socket) {
        val asked: Map<String, String>
        val headers = mutableListOf<Pair<String, String>>()
        val responseBody: java.io.OutputStream = sock.getOutputStream()
        init {
            val lines = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1).let { r -> generateSequence { r.readLine()?.takeIf { it.isNotEmpty() } }.toList() }
            asked = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        }
        fun sendResponseHeaders(code: Int, size: Long) {
            val head = headers + listOf("Content-Length" to "$size", "Connection" to "close")
            responseBody.write(("HTTP/1.1 $code Status\r\n" + head.joinToString("") { (k, v) -> "$k: $v\r\n" } + "\r\n").toByteArray(Charsets.ISO_8859_1)); responseBody.flush()
        }
    }
    private var saved = 0
    private val downloader = ModelDownloader(dir) { saved++ }

    @After fun done() { server.close(); dir.deleteRecursively() }

    private fun send(x: HttpExchange, code: Int, body: ByteArray, vararg headers: Pair<String, String>) {
        headers.forEach { (k, v) -> x.headers += k to v }
        x.sendResponseHeaders(code, body.size.toLong()); x.responseBody.write(body); x.responseBody.flush()
    }

    private fun likeAServer(x: HttpExchange, range: String?) {
        val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: return send(x, 200, file)
        if (from >= file.size) send(x, 416, "<h1>Range Not Satisfiable</h1>".toByteArray(), "Content-Range" to "bytes */${file.size}")
        else send(x, 206, file.copyOfRange(from, file.size), "Content-Range" to "bytes $from-${file.size - 1}/${file.size}")
    }

    private fun get() = runBlocking { downloader.download("http://127.0.0.1:${server.localPort}/m", "m.gguf").toList() }.last()
    private fun part(bytes: ByteArray) = File(dir, "m.gguf.part").writeBytes(bytes)
    private val model get() = File(dir, "m.gguf")

    @Test fun theRestOfAnInterruptedFileIsAdded() {
        part(file.copyOf(2_000))
        assertTrue(get().done)
        assertArrayEquals(file, model.readBytes()); assertEquals(1, saved)
    }

    @Test fun anErrorPageIsNeverKeptAsTheModel() {
        // What is here is longer than the file there now: a new version of it, or not the same file at all.
        part(ByteArray(9_000) { 7 })
        assertTrue(get().done)
        assertArrayEquals(file, model.readBytes())
        assertEquals("asked once more, for the whole of it", listOf("bytes=9000-", null), ranges)
    }

    @Test fun aServerThatRefusesTheWholeFileTooIsAProblemAndNotALoop() {
        answer = { x, _ -> send(x, 416, "no".toByteArray()) }
        part(ByteArray(10))
        val end = get()
        assertFalse(end.done); assertTrue(end.error!!, "416" in end.error!!)
        assertFalse(model.exists()); assertEquals(2, ranges.size); assertEquals(0, saved)
    }

    @Test fun aFileThatIsAllHereIsNotFetchedAgain() {
        part(file)
        assertTrue(get().done)
        assertArrayEquals(file, model.readBytes()); assertEquals(1, ranges.size)
    }

    @Test fun aFileThatIsNotWhatTheHostSaysItIsIsThrownAway() {
        val right = java.security.MessageDigest.getInstance("SHA-256").digest(file).joinToString("") { "%02x".format(it) }
        answer = { x, _ -> send(x, 200, file.copyOf().also { it[4_000] = 99 }, "X-Linked-ETag" to "\"$right\"") }
        val end = get()
        assertFalse(end.done); assertTrue(end.error!!, "thrown away" in end.error!!)
        assertFalse(model.exists()); assertFalse(File(dir, "m.gguf.part").exists()); assertEquals(0, saved)
        answer = { x, _ -> send(x, 200, file, "X-Linked-ETag" to "\"$right\"") }
        assertTrue(get().done); assertArrayEquals(file, model.readBytes())
    }

    @Test fun aWebPageIsNotAModel() {
        answer = { x, _ -> send(x, 200, "<html>Sign in</html>".toByteArray(), "Content-Type" to "text/html; charset=utf-8") }
        val end = get()
        assertFalse(end.done); assertTrue(end.error!!, "web page" in end.error!!)
        assertFalse(model.exists())
    }

    @Test fun anAddressThatIsNotOneSaysSo() {
        val end = runBlocking { downloader.download("not an address", "m.gguf").toList() }.last()
        assertTrue(end.error!!, "address" in end.error!!); assertNull(dir.list()!!.firstOrNull())
    }

    /** Sends [now] marked [mark], and stops halfway the first time. */
    private fun versions(now: () -> Pair<ByteArray, String>, looksAtIfRange: Boolean = true) {
        var first = true
        answer = { x, range ->
            val (bytes, mark) = now()
            x.headers += "ETag" to mark
            val same = !looksAtIfRange || x.asked["if-range"]?.let { it == mark } ?: true
            if (first) { first = false; x.sendResponseHeaders(200, bytes.size.toLong()); runCatching { x.responseBody.write(bytes, 0, 2_000); x.responseBody.flush() } }
            else if (range != null && same) {
                val from = range.removePrefix("bytes=").removeSuffix("-").toInt()
                send(x, 206, bytes.copyOfRange(from, bytes.size), "Content-Range" to "bytes $from-${bytes.size - 1}/${bytes.size}")
            } else send(x, 200, bytes)
        }
    }

    @Test fun aBrokenDownloadGoesOnWhenTheFileIsStillTheSame() {
        versions({ file to "\"v1\"" })
        assertFalse(get().done)
        val here = File(dir, "m.gguf.part").length()
        assertTrue("some of it is kept", here in 1..2_000)
        assertTrue(get().done)
        assertArrayEquals(file, model.readBytes())
        assertEquals(listOf(null, "bytes=$here-"), ranges); assertEquals(listOf(null, "\"v1\""), ifRanges)
        assertEquals("nothing is left beside it", listOf("m.gguf"), dir.list()!!.toList())
    }

    @Test fun aFileThatChangedInTheMeantimeIsFetchedFromTheStart() {
        for (looks in listOf(true, false)) {
            val new = ByteArray(6_000) { 9 }
            var now = file to "\"v1\""
            versions({ now }, looks)
            assertFalse(get().done)
            now = new to "\"v2\""
            assertTrue(get().done)
            assertArrayEquals("If-Range looked at: $looks", new, model.readBytes())
        }
    }

    @Test fun halfAFileFromAnotherAddressIsNotGoneOnWith() {
        part(ByteArray(100) { 7 })
        File(dir, "m.gguf.part.from").writeText(DownloadResume.Origin("https://elsewhere.org/m.gguf", null).encode())
        assertTrue(get().done)
        assertArrayEquals(file, model.readBytes()); assertEquals(listOf<String?>(null), ranges)
    }

    // ---- a file that is on this phone already -------------------------------------------------

    private val gguf = "GGUF".toByteArray() + byteArrayOf(3, 0, 0, 0, 5, 0, 0, 0, 0, 0, 0, 0) + ByteArray(20_000_000) { it.toByte() }
    private fun copy(size: Long = gguf.size.toLong(), open: () -> java.io.InputStream?) = runBlocking { downloader.copyIn(ModelDownloader.Picked(size, open), "own.gguf").toList() }
    private val left get() = dir.list()!!.toList()

    @Test fun aPickedFileIsCopiedInWhole() {
        val seen = copy { gguf.inputStream() }
        assertTrue(seen.last().done); assertTrue("it shows how far it is", seen.size > 2)
        assertArrayEquals(gguf, File(dir, "own.gguf").readBytes()); assertEquals(listOf("own.gguf"), left); assertEquals(1, saved)
        assertTrue("not saying how big it is is fine", copy(-1) { gguf.inputStream() }.last().done)
    }

    @Test fun nothingStaysOfACopyThatBreaksOff() {
        val breaks = object : java.io.InputStream() {
            private val from = gguf.inputStream(); private var n = 0
            override fun read(): Int = from.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int { n += len; if (n > 9_000_000) throw java.io.IOException("gone"); return from.read(b, off, len) }
        }
        assertTrue("couldn't be read" in copy { breaks }.last().error!!); assertTrue(left.isEmpty())
        assertTrue("couldn't be read" in copy { gguf.copyOf(5_000).inputStream() }.last().error!!); assertTrue(left.isEmpty())
        assertTrue("couldn't be read" in copy { null }.last().error!!)
        assertTrue("isn't a model file" in copy { ByteArray(500).inputStream() }.last().error!!)
        assertTrue("free" in copy(Long.MAX_VALUE / 4) { gguf.inputStream() }.last().error!!)
        assertTrue(left.isEmpty()); assertEquals(0, saved)
    }

    @Test fun nothingStaysOfACopyThatIsStopped() = runBlocking {
        downloader.copyIn(ModelDownloader.Picked(gguf.size.toLong()) { gguf.inputStream() }, "own.gguf").first()
        assertTrue(left.toString(), left.isEmpty()); assertEquals(0, saved)
    }

    @Test fun whatAClosedAppLeftOfACopyIsCleared() {
        File(dir, "x.gguf.copying").writeText("half"); File(dir, "y.gguf").writeText("whole"); part(ByteArray(3))
        ModelDownloader.clearHalfCopies(dir)
        assertEquals(setOf("y.gguf", "m.gguf.part"), left.toSet())
    }
}
