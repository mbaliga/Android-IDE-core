// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.util.zip

import dev.fonebrew.portable.Host
import java.io.*

class DataFormatException(m: String? = null) : Exception(m)
open class ZipException(m: String? = null) : IOException(m)

class CRC32 {
    private var c = -1
    val value: Long get() = c.inv().toLong() and 0xffffffffL
    fun update(b: Int) { c = T[(c xor b) and 0xff] xor (c ushr 8) }
    fun update(b: ByteArray) = update(b, 0, b.size)
    fun update(b: ByteArray, off: Int, len: Int) { for (i in off until off + len) update(b[i].toInt()) }
    fun reset() { c = -1 }
    private companion object { val T = IntArray(256) { n -> var c = n; repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }; c } }
}

/**
 * Input may arrive in pieces. Each piece is kept until the stream can be read to its end, which costs
 * memory equal to the compressed size: fine for Git objects and document parts, which are capped upstream.
 */
class Inflater(private val raw: Boolean = false) {
    private val held = ByteArrayOutputStream(); private var fresh = 0
    private var out: ByteArray = ByteArray(0); private var given = 0; private var done = false; private var consumed = 0; private var stale = true
    val bytesRead: Long get() = if (done) consumed.toLong() else held.size().toLong()
    val totalIn get() = bytesRead.toInt()
    val totalOut: Int get() = given
    val bytesWritten get() = given.toLong()
    /** Input after the end of the stream, as zlib counts it. */
    val remaining: Int get() = if (done) held.size() - consumed else 0
    fun setInput(b: ByteArray) = setInput(b, 0, b.size)
    fun setInput(b: ByteArray, off: Int, len: Int) { held.write(b, off, len); fresh = len; stale = true }
    fun finished() = done && given == out.size
    fun needsInput() = !done && !stale && given == out.size
    fun needsDictionary() = false
    fun inflate(b: ByteArray): Int = inflate(b, 0, b.size)
    fun inflate(b: ByteArray, off: Int, len: Int): Int {
        // Ask for a little more than wanted each time, so a hostile stream is never expanded past what is read.
        while (given == out.size && !done && stale || !done && stale && out.size - given < len) {
            val src = held.toByteArray()
            val want = maxOf(given + len, out.size * 2, 1 shl 16)
            val r = Host.inflate(src, 0, src.size, raw, want)
            val grew = r.data.size > out.size
            out = r.data
            if (r.finished) { done = true; consumed = r.consumed; stale = false } else if (r.data.size < want) stale = false else if (!grew) stale = false
            if (out.size - given >= len) break
        }
        val n = minOf(len, out.size - given)
        out.copyInto(b, off, given, given + n); given += n
        return n
    }
    fun reset() { held.reset(); out = ByteArray(0); given = 0; done = false; consumed = 0; stale = true }
    fun end() { reset() }
}
class Deflater(private val level: Int = -1, private val raw: Boolean = false) {
    private val held = ByteArrayOutputStream(); private var fin = false; private var out: ByteArray? = null; private var given = 0
    fun setInput(b: ByteArray) = setInput(b, 0, b.size)
    fun setInput(b: ByteArray, off: Int, len: Int) = held.write(b, off, len)
    fun finish() { fin = true }
    fun finished() = out?.let { given == it.size } ?: false
    fun needsInput() = !fin
    fun deflate(b: ByteArray): Int = deflate(b, 0, b.size)
    fun deflate(b: ByteArray, off: Int, len: Int): Int {
        if (!fin) return 0
        val o = out ?: Host.deflate(held.toByteArray(), level, raw).also { out = it }
        val n = minOf(len, o.size - given); o.copyInto(b, off, given, given + n); given += n; return n
    }
    fun reset() { held.reset(); fin = false; out = null; given = 0 }
    fun end() { reset() }
    companion object { const val DEFAULT_COMPRESSION = -1; const val BEST_COMPRESSION = 9; const val BEST_SPEED = 1; const val NO_COMPRESSION = 0 }
}
class InflaterInputStream(private val i: InputStream, private val inf: Inflater = Inflater(), size: Int = 8192) : InputStream() {
    private val buf = ByteArray(size)
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (true) {
            if (inf.finished()) return -1
            val n = try { inf.inflate(b, off, len) } catch (e: DataFormatException) { throw ZipException(e.message) }
            if (n > 0) return n
            if (inf.finished()) return -1
            val r = i.read(buf); if (r < 0) throw EOFException("Unexpected end of ZLIB input stream")
            inf.setInput(buf, 0, r)
        }
    }
    override fun close() { inf.end(); i.close() }
}
class DeflaterOutputStream(private val o: OutputStream, private val d: Deflater = Deflater(), size: Int = 8192) : OutputStream() {
    private var open = true
    override fun write(b: Int) = d.setInput(byteArrayOf(b.toByte()))
    override fun write(b: ByteArray, off: Int, len: Int) = d.setInput(b, off, len)
    fun finish() { if (!open) return; open = false; d.finish(); val buf = ByteArray(8192); while (!d.finished()) o.write(buf, 0, d.deflate(buf)) }
    override fun close() { finish(); o.close() }
}
class GZIPInputStream(i: InputStream) : InputStream() {
    private val body: ByteArrayInputStream
    init {
        val b = i.readAllBytes()
        if (b.size < 18 || b[0] != 0x1f.toByte() || b[1] != 0x8b.toByte()) throw ZipException("Not in GZIP format")
        val f = b[3].toInt(); var p = 10
        if (f and 4 != 0) p += 2 + (b[p].toInt() and 0xff) + ((b[p + 1].toInt() and 0xff) shl 8)
        if (f and 8 != 0) { while (b[p] != 0.toByte()) p++; p++ }
        if (f and 16 != 0) { while (b[p] != 0.toByte()) p++; p++ }
        if (f and 2 != 0) p += 2
        val r = Host.inflate(b, p, b.size - p, true, 512 shl 20); if (!r.finished) throw EOFException("Unexpected end of ZLIB input stream")
        body = ByteArrayInputStream(r.data)
    }
    override fun read() = body.read()
    override fun read(b: ByteArray, off: Int, len: Int) = body.read(b, off, len)
}

class ZipEntry(val name: String) {
    var size: Long = -1; var compressedSize: Long = -1; var crc: Long = -1; var method = 8; var time: Long = 0
    internal var at = 0L; internal var stored = false; internal var flags = 0
    val isDirectory get() = name.endsWith("/")
    override fun toString() = name
}
private fun le(b: ByteArray, i: Int, n: Int): Long { var v = 0L; for (k in 0 until n) v = v or ((b[i + k].toLong() and 0xff) shl (8 * k)); return v }
private fun OutputStream.le(v: Long, n: Int) { for (k in 0 until n) write((v shr (8 * k)).toInt()) }

/** Reads the central directory, then parts as they are asked for. No Zip64: such files are refused. */
class ZipFile(f: File) : Closeable {
    private val path = f.path
    private val all = LinkedHashMap<String, ZipEntry>()
    init {
        val len = f.length(); val tail = minOf(len, 65_557L).toInt()
        if (!f.exists()) throw FileNotFoundException(path)
        val b = io { Host.read(path, len - tail, tail) }
        var e = b.size - 22; while (e >= 0 && le(b, e, 4) != 0x06054b50L) e--
        if (e < 0) throw ZipException("zip END header not found")
        val n = le(b, e + 10, 2).toInt(); val size = le(b, e + 12, 4); val off = le(b, e + 16, 4)
        if (off == 0xffffffffL || off + size > len) throw ZipException("invalid END header")
        val d = io { Host.read(path, off, size.toInt()) }; var p = 0
        repeat(n) {
            if (p + 46 > d.size || le(d, p, 4) != 0x02014b50L) throw ZipException("invalid CEN header")
            val nl = le(d, p + 28, 2).toInt(); val name = d.decodeToString(p + 46, p + 46 + nl)
            all[name] = ZipEntry(name).also { z -> z.flags = le(d, p + 8, 2).toInt(); z.method = le(d, p + 10, 2).toInt(); z.crc = le(d, p + 16, 4); z.compressedSize = le(d, p + 20, 4); z.size = le(d, p + 24, 4); z.at = le(d, p + 42, 4) }
            p += 46 + nl + le(d, p + 30, 2).toInt() + le(d, p + 32, 2).toInt()
        }
    }
    fun entries(): Iterator<ZipEntry> = all.values.iterator()
    fun getEntry(n: String): ZipEntry? = all[n]
    fun size() = all.size
    fun getInputStream(z: ZipEntry): InputStream {
        if (z.flags and 1 != 0) throw ZipException("encrypted ZIP entry not supported")
        val h = io { Host.read(path, z.at, 30) }; if (h.size < 30 || le(h, 0, 4) != 0x04034b50L) throw ZipException("invalid LOC header")
        val raw = io { Host.read(path, z.at + 30 + le(h, 26, 2) + le(h, 28, 2), z.compressedSize.toInt()) }
        return when (z.method) { 0 -> ByteArrayInputStream(raw); 8 -> PartInputStream(raw); else -> throw ZipException("unsupported compression method") }
    }
    override fun close() {}
}
/** Inflates in steps as it is read, so the reader's size caps bite before a bomb unpacks. */
internal class PartInputStream(b: ByteArray) : InputStream() {
    private val inf = Inflater(true).also { it.setInput(b) }
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (inf.finished()) return -1
        val n = try { inf.inflate(b, off, len) } catch (e: DataFormatException) { throw ZipException(e.message) }
        return if (n > 0) n else if (inf.finished()) -1 else throw EOFException("Unexpected end of ZLIB input stream")
    }
}

class ZipOutputStream(private val o: OutputStream) : OutputStream() {
    private var cur: ZipEntry? = null; private val body = ByteArrayOutputStream(); private val done = ArrayList<ZipEntry>(); private var at = 0L; private var fin = false
    fun putNextEntry(z: ZipEntry) { closeEntry(); if (done.any { it.name == z.name }) throw ZipException("duplicate entry: ${z.name}"); cur = z; body.reset() }
    override fun write(b: Int) = body.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = body.write(b, off, len)
    fun closeEntry() {
        val z = cur ?: return; cur = null
        val b = body.toByteArray(); val d = Host.deflate(b, -1, true); val c = CRC32().also { it.update(b) }.value; val n = z.name.encodeToByteArray()
        z.crc = c; z.size = b.size.toLong(); z.compressedSize = d.size.toLong(); z.at = at
        o.le(0x04034b50, 4); head(z); o.le(n.size.toLong(), 2); o.le(0, 2); o.write(n); o.write(d); at += 30 + n.size + d.size; done += z
    }
    private fun head(z: ZipEntry) { o.le(20, 2); o.le(0x800, 2); o.le(8, 2); o.le(0x5a210000, 4); o.le(z.crc, 4); o.le(z.compressedSize, 4); o.le(z.size, 4) }
    fun finish() {
        if (fin) return; fin = true; closeEntry(); val from = at; var size = 0L
        for (z in done) { val n = z.name.encodeToByteArray(); o.le(0x02014b50, 4); o.le(20, 2); head(z); o.le(n.size.toLong(), 2); o.le(0, 2); o.le(0, 2); o.le(0, 2); o.le(0, 2); o.le(0, 4); o.le(z.at, 4); o.write(n); size += 46 + n.size }
        o.le(0x06054b50, 4); o.le(0, 4); o.le(done.size.toLong(), 2); o.le(done.size.toLong(), 2); o.le(size, 4); o.le(from, 4); o.le(0, 2)
    }
    override fun flush() = o.flush()
    override fun close() { finish(); o.close() }
}
class ZipInputStream(i: InputStream) : InputStream() {
    private val b = i.readAllBytes(); private var p = 0; private var body: ByteArrayInputStream? = null
    fun getNextEntry(): ZipEntry? {
        body = null
        if (p + 30 > b.size || le(b, p, 4) != 0x04034b50L) return null
        val f = le(b, p + 6, 2).toInt(); val m = le(b, p + 8, 2).toInt(); var cs = le(b, p + 18, 4).toInt(); val us = le(b, p + 22, 4); val nl = le(b, p + 26, 2).toInt(); val start = p + 30 + nl + le(b, p + 28, 2).toInt()
        val z = ZipEntry(b.decodeToString(p + 30, p + 30 + nl)); z.method = m
        val data = when (m) {
            0 -> { if (f and 8 != 0) throw ZipException("only DEFLATED entries can have EXT descriptor"); b.copyOfRange(start, start + cs) }
            8 -> { val r = Host.inflate(b, start, b.size - start, true, if (f and 8 == 0) us.toInt().coerceAtLeast(1) + 1 else 512 shl 20); if (!r.finished) throw ZipException("invalid entry size"); cs = r.consumed; r.data }
            else -> throw ZipException("unsupported compression method")
        }
        z.size = data.size.toLong(); z.crc = CRC32().also { it.update(data) }.value
        if (f and 8 == 0 && z.crc != le(b, p + 14, 4)) throw ZipException("invalid entry CRC")
        p = start + cs; if (f and 8 != 0) p += if (p + 4 <= b.size && le(b, p, 4) == 0x08074b50L) 16 else 12
        body = ByteArrayInputStream(data); return z
    }
    val nextEntry: ZipEntry? get() = getNextEntry()
    fun closeEntry() { body = null }
    override fun read() = body?.read() ?: -1
    override fun read(b: ByteArray, off: Int, len: Int) = body?.read(b, off, len) ?: -1
}

class GZIPOutputStream(private val o: OutputStream) : OutputStream() {
    private val crc = CRC32(); private var n = 0L; private var open = true
    private val d = DeflaterOutputStream(object : OutputStream() { override fun write(b: Int) = o.write(b); override fun write(b: ByteArray, off: Int, len: Int) = o.write(b, off, len) }, Deflater(-1, true))
    init { o.write(byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 0, 0, 0, 0, 0, 0)) }
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(b: ByteArray, off: Int, len: Int) { crc.update(b, off, len); n += len; d.write(b, off, len) }
    fun finish() { if (!open) return; open = false; d.finish(); for (v in listOf(crc.value, n)) for (s in 0..3) o.write((v ushr (8 * s)).toInt() and 0xff) }
    override fun close() { finish(); o.close() }
}
