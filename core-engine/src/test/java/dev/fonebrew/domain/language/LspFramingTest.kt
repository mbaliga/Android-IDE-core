package dev.fonebrew.domain.language

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LspFramingTest {
    private class Bytes(private val data: ByteArray, private val step: Int) : LspTransport {
        var at = 0
        override suspend fun write(bytes: ByteArray) {}
        override suspend fun read(buffer: ByteArray): Int {
            if (at >= data.size) return -1
            val n = minOf(step, buffer.size, data.size - at)
            data.copyInto(buffer, 0, at, at + n); at += n; return n
        }
        override fun close() {}
    }

    private fun frames(vararg m: JSONObject) = m.map(LspFraming::encode).reduce { a, b -> a + b }
    private val a = JSONObject().put("id", 1).put("text", "héllo ✓")
    private val b = JSONObject().put("id", 2)

    @Test
    fun coalescedAndByteAtATimeStreamsYieldTheSameMessages() = runTest {
        for (step in listOf(1, 3, 7, 100_000)) {
            val reader = LspFraming.Reader(Bytes(frames(a, b), step))
            assertEquals("step $step", a.toString(), reader.next().toString())
            assertEquals(b.toString(), reader.next().toString())
            assertNull(reader.next())
        }
    }

    @Test
    fun malformedStreamsAreProtocolErrorsNotHangsOrCrashes() = runTest {
        val bad = listOf(
            "Content-Type: x\r\n\r\n{}",
            "Content-Length: abc\r\n\r\n{}",
            "Content-Length: -1\r\n\r\n",
            "Content-Length: 99999999\r\n\r\n",
            "Content-Length: 5\r\n\r\n{}",
            "Content-Length: 2\r\n\r\n{]",
            "Content-Length: 2\r\n",
            "x".repeat(2000),
        )
        for (text in bad) {
            val reader = LspFraming.Reader(Bytes(text.encodeToByteArray(), 4))
            assertTrue(text.take(30), runCatching { reader.next() }.exceptionOrNull() is LspProtocolException)
        }
    }

    @Test
    fun theHeaderNameIsCaseInsensitiveAndExtraHeadersAreIgnored() = runTest {
        val body = "{\"id\":9}"
        val text = "content-type: application/vscode-jsonrpc; charset=utf-8\r\ncontent-LENGTH: ${body.length}\r\n\r\n$body"
        assertEquals(9, LspFraming.Reader(Bytes(text.encodeToByteArray(), 5)).next()!!.getInt("id"))
    }
}
