// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.inference.video

import dev.fonebrew.domain.gitcore.transport.HttpReq
import dev.fonebrew.domain.gitcore.transport.HttpResp
import dev.fonebrew.domain.gitcore.transport.MiniHttpServer
import dev.fonebrew.domain.video.VideoHttp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Against a server on this machine: what goes out, and what is and isn't kept. */
class OkHttpVideoNetTest {
    private val dir: File = Files.createTempDirectory("video-net").toFile()
    private val into = File(dir, "deep/one.mp4")
    private val film = byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray() + ByteArray(90_000) { it.toByte() }
    private val asked = mutableListOf<HttpReq>()
    private var server: MiniHttpServer? = null
    @After fun away() { server?.close(); dir.deleteRecursively() }

    private fun answering(code: Int, body: ByteArray, headers: List<Pair<String, String>> = emptyList()): String {
        val s = MiniHttpServer("127.0.0.1") { r -> synchronized(asked) { asked += r }; HttpResp(code, headers, body) }
        server = s
        return "http://127.0.0.1:${s.port}"
    }

    @Test fun `a question carries the key and gets the answer whole, also a refusal`() = runBlocking {
        val base = answering(402, """{"error":"no credits"}""".toByteArray())
        val a = OkHttpVideoNet(into).call(VideoHttp("POST", "$base/v1/x", mapOf("Authorization" to "Bearer k"), """{"a":1}"""))
        assertEquals(402, a.code)
        assertEquals("""{"error":"no credits"}""", a.body)
        assertEquals("""{"a":1}""", String(asked.single().body))
        assertEquals("Bearer k", asked.single().header("Authorization"))
    }

    @Test fun `a video is kept whole and a page is not kept at all`() = runBlocking {
        val base = answering(200, film)
        OkHttpVideoNet(into).fetch("$base/a.mp4", emptyMap())
        assertArrayEquals(film, into.readBytes())
        assertNull(asked.single().header("Authorization"))
        server?.close()
        into.delete()
        val page = answering(200, "<html>Sign in</html>".toByteArray())
        assertTrue(runCatching { OkHttpVideoNet(into).fetch("$page/a.mp4", emptyMap()) }.isFailure)
        assertFalse(into.exists())
        assertEquals("nothing half done stays", 0, into.parentFile.listFiles()!!.size)
    }

    @Test fun `a key is not led somewhere else`() = runBlocking {
        val base = answering(302, ByteArray(0), listOf("Location" to "http://127.0.0.1:9/elsewhere"))
        assertTrue(runCatching { OkHttpVideoNet(into).fetch("$base/a", mapOf("x-goog-api-key" to "k")) }.isFailure)
        assertEquals(1, asked.size)
        assertFalse(into.exists())
    }
}
