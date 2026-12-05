package dev.fonebrew.domain.language

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.CharacterCodingException
import org.json.JSONException
import org.json.JSONObject

/** A language-server connection: bytes in, bytes out. [read] returns -1 at end of stream; [close] must unblock a pending [read]. */
interface LspTransport {
    suspend fun write(bytes: ByteArray)
    suspend fun read(buffer: ByteArray): Int
    fun close()
}

class LspProtocolException(message: String) : IOException(message)

/** `Content-Length` framing for JSON-RPC over a byte stream (the LSP base protocol). */
object LspFraming {
    const val MAX_BODY = 8 * 1024 * 1024
    private const val MAX_HEADER = 1024

    fun encode(message: JSONObject): ByteArray {
        val body = message.toString().encodeToByteArray()
        require(body.size <= MAX_BODY) { "message too large" }
        return "Content-Length: ${body.size}\r\n\r\n".encodeToByteArray() + body
    }

    /** Reads whole messages from a transport that may split or coalesce them arbitrarily. */
    class Reader(private val transport: LspTransport) {
        private val chunk = ByteArray(8192)
        private var buffered = ByteArray(0)
        private var offset = 0

        private suspend fun fill(): Boolean {
            val n = transport.read(chunk)
            if (n < 0) return false
            if (n == 0) return true
            buffered = buffered.copyOfRange(offset, buffered.size) + chunk.copyOf(n)
            offset = 0
            return true
        }

        private suspend fun nextByte(): Int {
            while (offset >= buffered.size) if (!fill()) return -1
            return buffered[offset++].toInt() and 0xff
        }

        /** Null on a clean end of stream between messages; [LspProtocolException] for anything malformed or truncated. */
        suspend fun next(): JSONObject? {
            val header = ByteArrayOutputStream()
            var first = true
            while (true) {
                val b = nextByte()
                if (b < 0) {
                    if (first) return null
                    throw LspProtocolException("Stream ended inside a header")
                }
                first = false
                header.write(b)
                if (header.size() > MAX_HEADER) throw LspProtocolException("Header too long")
                val bytes = header.toByteArray()
                val n = bytes.size
                if (n >= 4 && bytes[n - 4] == '\r'.code.toByte() && bytes[n - 3] == '\n'.code.toByte() &&
                    bytes[n - 2] == '\r'.code.toByte() && bytes[n - 1] == '\n'.code.toByte()
                ) break
            }
            val length = header.toString(Charsets.US_ASCII).split("\r\n")
                .mapNotNull { line -> line.split(":", limit = 2).takeIf { it.size == 2 && it[0].trim().equals("Content-Length", ignoreCase = true) }?.get(1)?.trim() }
                .singleOrNull()?.toIntOrNull() ?: throw LspProtocolException("Missing or invalid Content-Length")
            if (length < 0 || length > MAX_BODY) throw LspProtocolException("Content-Length out of range")
            val body = ByteArray(length)
            var filled = 0
            while (filled < length) {
                if (offset >= buffered.size && !fill()) throw LspProtocolException("Stream ended inside a message body")
                val take = minOf(length - filled, buffered.size - offset)
                buffered.copyInto(body, filled, offset, offset + take)
                offset += take
                filled += take
            }
            return try {
                JSONObject(body.decodeToString(throwOnInvalidSequence = true))
            } catch (e: JSONException) {
                throw LspProtocolException("Body is not JSON")
            } catch (e: CharacterCodingException) {
                throw LspProtocolException("Body is not UTF-8")
            }
        }
    }
}
