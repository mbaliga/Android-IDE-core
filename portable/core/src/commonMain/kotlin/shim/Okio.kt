// SPDX-License-Identifier: GPL-3.0-or-later
package okio

import java.io.InputStream
import java.io.OutputStream

class BufferedSink(private val o: OutputStream) {
    fun write(b: ByteArray): BufferedSink { o.write(b); return this }
    fun writeUtf8(s: String): BufferedSink { o.write(s.encodeToByteArray()); return this }
    fun outputStream(): OutputStream = object : OutputStream() { override fun write(b: Int) = o.write(b); override fun write(b: ByteArray, off: Int, len: Int) = o.write(b, off, len) }
    fun flush() = o.flush()
}

class Buffer { internal val o = java.io.ByteArrayOutputStream(); val size: Long get() = o.size().toLong(); fun readByteArray(): ByteArray = o.toByteArray().also { o.reset() }; fun readByteArray(n: Long): ByteArray { val a = o.toByteArray(); o.reset(); o.write(a, n.toInt(), a.size - n.toInt()); return a.copyOf(n.toInt()) } }

class BufferedSource(private val i: InputStream) : java.io.Closeable {
    private val held = java.io.ByteArrayOutputStream(); private var end = false; private val chunk = ByteArray(8192)
    private fun more(): Boolean { if (end) return false; val n = i.read(chunk, 0, chunk.size); if (n < 0) { end = true; return false }; held.write(chunk, 0, n); return true }
    fun request(n: Long): Boolean { while (held.size() < n) if (!more()) return false; return true }
    fun exhausted() = !request(1)
    private fun take(n: Int): ByteArray { val all = held.toByteArray(); held.reset(); if (n < all.size) held.write(all, n, all.size - n); return if (n == all.size) all else all.copyOf(n) }
    fun readByteArray(): ByteArray { while (more()) {}; return take(held.size()) }
    fun readByteArray(n: Long): ByteArray { if (!request(n)) throw java.io.EOFException(); return take(n.toInt()) }
    fun readUtf8(): String = readByteArray().decodeToString()
    fun read(sink: Buffer, n: Long): Long { if (held.size() == 0 && !more()) return -1; val g = take(minOf(n, held.size().toLong()).toInt()); sink.o.write(g); return g.size.toLong() }
    /** What is held first, then the rest straight from the wire. */
    fun inputStream(): InputStream = object : InputStream() {
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int { if (held.size() > 0) { val g = take(minOf(len, held.size())); g.copyInto(b, off); return g.size }; return if (end) -1 else i.read(b, off, len) }
        override fun available() = held.size() + if (end) 0 else i.available()
        override fun close() = i.close()
    }
    override fun close() = i.close()
}
