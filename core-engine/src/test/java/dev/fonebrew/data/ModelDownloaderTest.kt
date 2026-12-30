// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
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
import java.net.InetSocketAddress
import java.nio.file.Files

/** Downloads from a real server on this machine: only a whole file may end up under the model's name. */
class ModelDownloaderTest {
    private val dir: File = Files.createTempDirectory("models").toFile()
    private val file = ByteArray(5_000) { (it % 251).toByte() }
    private val ranges = mutableListOf<String?>()
    private var answer: (HttpExchange, String?) -> Unit = ::likeAServer
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/m") { x -> val r = x.requestHeaders.getFirst("Range"); ranges += r; answer(x, r); x.close() }
        start()
    }
    private var saved = 0
    private val downloader = ModelDownloader(dir) { saved++ }

    @After fun done() { server.stop(0); dir.deleteRecursively() }

    private fun send(x: HttpExchange, code: Int, body: ByteArray, vararg headers: Pair<String, String>) {
        headers.forEach { (k, v) -> x.responseHeaders.add(k, v) }
        x.sendResponseHeaders(code, body.size.toLong()); x.responseBody.write(body)
    }

    private fun likeAServer(x: HttpExchange, range: String?) {
        val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: return send(x, 200, file)
        if (from >= file.size) send(x, 416, "<h1>Range Not Satisfiable</h1>".toByteArray(), "Content-Range" to "bytes */${file.size}")
        else send(x, 206, file.copyOfRange(from, file.size), "Content-Range" to "bytes $from-${file.size - 1}/${file.size}")
    }

    private fun get() = runBlocking { downloader.download("http://127.0.0.1:${server.address.port}/m", "m.gguf").toList() }.last()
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
}
