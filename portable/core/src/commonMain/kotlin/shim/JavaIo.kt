// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("unused", "PackageDirectoryMismatch")

package java.io

import dev.fonebrew.portable.Host
import dev.fonebrew.portable.HostFileError
import java.nio.charset.Charset
import kotlin.io.*

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause) { constructor(cause: Throwable) : this(cause.message, cause) }
class EOFException(message: String? = null) : IOException(message)
class FileNotFoundException(message: String? = null) : IOException(message)
class UncheckedIOException(message: String?, cause: IOException) : RuntimeException(message, cause)
interface Closeable : AutoCloseable
interface Serializable

abstract class InputStream : Closeable {
    abstract fun read(): Int
    open fun read(b: ByteArray): Int = read(b, 0, b.size)
    open fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var n = 0
        while (n < len) { val c = read(); if (c < 0) break; b[off + n++] = c.toByte() }
        return if (n == 0) -1 else n
    }
    open fun skip(n: Long): Long { var left = n; val b = ByteArray(minOf(8192L, maxOf(n, 1)).toInt()); while (left > 0) { val r = read(b, 0, minOf(left, b.size.toLong()).toInt()); if (r < 0) break; left -= r }; return n - left }
    open fun available(): Int = 0
    open fun mark(limit: Int) {}
    open fun reset() { throw IOException("mark/reset not supported") }
    open fun markSupported() = false
    open fun readAllBytes(): ByteArray { val o = ByteArrayOutputStream(); copyTo(o); return o.toByteArray() }
    open fun readNBytes(n: Int): ByteArray { val b = ByteArray(n); var d = 0; while (d < n) { val r = read(b, d, n - d); if (r < 0) break; d += r }; return if (d == n) b else b.copyOf(d) }
    override fun close() {}
}

abstract class OutputStream : Closeable {
    abstract fun write(b: Int)
    open fun write(b: ByteArray) = write(b, 0, b.size)
    open fun write(b: ByteArray, off: Int, len: Int) { for (i in off until off + len) write(b[i].toInt()) }
    open fun flush() {}
    override fun close() {}
}

class ByteArrayInputStream(private val b: ByteArray, off: Int = 0, len: Int = b.size - off) : InputStream() {
    private var p = off; private val end = minOf(off + len, b.size); private var mark = off
    override fun read(): Int = if (p < end) b[p++].toInt() and 0xff else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (p >= end) return -1
        val n = minOf(len, end - p); this.b.copyInto(b, off, p, p + n); p += n; return n
    }
    override fun available() = end - p
    override fun mark(limit: Int) { mark = p }
    override fun reset() { p = mark }
    override fun markSupported() = true
}

class ByteArrayOutputStream(size: Int = 32) : OutputStream() {
    private var b = ByteArray(maxOf(size, 16)); private var n = 0
    private fun room(k: Int) { if (n + k > b.size) b = b.copyOf(maxOf(b.size * 2, n + k)) }
    override fun write(b: Int) { room(1); this.b[n++] = b.toByte() }
    override fun write(b: ByteArray, off: Int, len: Int) { room(len); b.copyInto(this.b, n, off, off + len); n += len }
    fun writeBytes(x: ByteArray) = write(x, 0, x.size)
    fun toByteArray() = b.copyOf(n)
    fun size() = n
    fun reset() { n = 0 }
    fun writeTo(o: OutputStream) = o.write(b, 0, n)
    fun toString(cs: Charset): String = cs.decode(b, 0, n)
    fun toString(cs: String): String = Charset.forName(cs).decode(b, 0, n)
    override fun toString() = toString(Charsets.UTF_8)
}

open class FilterInputStream(protected val `in`: InputStream) : InputStream() {
    override fun read() = `in`.read()
    override fun read(b: ByteArray, off: Int, len: Int) = `in`.read(b, off, len)
    override fun available() = `in`.available()
    override fun close() = `in`.close()
}
open class FilterOutputStream(protected val out: OutputStream) : OutputStream() {
    override fun write(b: Int) = out.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
    override fun flush() = out.flush()
    override fun close() { flush(); out.close() }
}

class BufferedInputStream(private val i: InputStream, size: Int = 8192) : InputStream() {
    private var b = ByteArray(size); private var p = 0; private var n = 0; private var mark = -1; private var limit = 0
    private fun fill(): Boolean {
        if (mark >= 0 && n - mark < limit + b.size) {
            if (n == b.size) { if (mark > 0) { b.copyInto(b, 0, mark, n); n -= mark; p -= mark; mark = 0 } else b = b.copyOf(b.size * 2) }
        } else { mark = -1; p = 0; n = 0 }
        val r = i.read(b, n, b.size - n); if (r <= 0) return false
        n += r; return true
    }
    override fun read(): Int { if (p >= n && !fill()) return -1; return b[p++].toInt() and 0xff }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (p >= n && !fill()) return -1
        val k = minOf(len, n - p); this.b.copyInto(b, off, p, p + k); p += k; return k
    }
    override fun available() = n - p + i.available()
    override fun mark(limit: Int) { mark = p; this.limit = limit }
    override fun reset() { if (mark < 0) throw IOException("Resetting to invalid mark"); p = mark }
    override fun markSupported() = true
    override fun close() = i.close()
}
class BufferedOutputStream(private val o: OutputStream, size: Int = 8192) : OutputStream() {
    private val b = ByteArray(size); private var n = 0
    override fun write(b: Int) { if (n == this.b.size) push(); this.b[n++] = b.toByte() }
    override fun write(b: ByteArray, off: Int, len: Int) { if (len >= this.b.size) { push(); o.write(b, off, len) } else { if (n + len > this.b.size) push(); b.copyInto(this.b, n, off, off + len); n += len } }
    private fun push() { if (n > 0) { o.write(b, 0, n); n = 0 } }
    override fun flush() { push(); o.flush() }
    override fun close() { flush(); o.close() }
}

class DataOutputStream(o: OutputStream) : FilterOutputStream(o) {
    fun writeByte(v: Int) = write(v)
    fun writeShort(v: Int) { write(v shr 8); write(v) }
    fun writeInt(v: Int) { write(v ushr 24); write(v ushr 16); write(v ushr 8); write(v) }
    fun writeLong(v: Long) { writeInt((v ushr 32).toInt()); writeInt(v.toInt()) }
    fun writeBoolean(v: Boolean) = write(if (v) 1 else 0)
}
class DataInputStream(i: InputStream) : FilterInputStream(i) {
    fun readUnsignedByte(): Int { val c = read(); if (c < 0) throw EOFException(); return c }
    fun readByte(): Byte = readUnsignedByte().toByte()
    fun readBoolean() = readUnsignedByte() != 0
    fun readUnsignedShort(): Int = (readUnsignedByte() shl 8) or readUnsignedByte()
    fun readInt(): Int = (readUnsignedShort() shl 16) or readUnsignedShort()
    fun readLong(): Long = (readInt().toLong() shl 32) or (readInt().toLong() and 0xffffffffL)
    fun readFully(b: ByteArray) { var d = 0; while (d < b.size) { val r = read(b, d, b.size - d); if (r < 0) throw EOFException(); d += r } }
}

abstract class Reader : Closeable {
    abstract fun read(): Int
    open fun read(c: CharArray, off: Int = 0, len: Int = c.size): Int { var n = 0; while (n < len) { val x = read(); if (x < 0) break; c[off + n++] = x.toChar() }; return if (n == 0 && len > 0) -1 else n }
    fun readText(): String = buildString { while (true) { val c = read(); if (c < 0) break; append(c.toChar()) } }
    override fun close() {}
}
class StringReader(private val s: String) : Reader() { private var p = 0; override fun read(): Int = if (p < s.length) s[p++].code else -1 }
/** Decodes UTF-8 (or one byte per char) as it goes, so a long file is never held whole. */
class InputStreamReader(i: InputStream, private val cs: Charset = Charsets.UTF_8) : Reader() {
    private val src = i.buffered(); private var low = -1
    override fun read(): Int {
        if (low >= 0) return low.also { low = -1 }
        val a = src.read()
        if (a < 0x80 || cs != Charsets.UTF_8) return a
        val more = if (a in 0xC2..0xDF) 1 else if (a in 0xE0..0xEF) 2 else if (a in 0xF0..0xF4) 3 else return 0xFFFD
        var cp = a and (0x3F shr more)
        repeat(more) { src.mark(1); val b = src.read(); if (b < 0 || b and 0xC0 != 0x80) { if (b >= 0) src.reset(); return 0xFFFD }; cp = (cp shl 6) or (b and 0x3F) }
        if (cp < 0x10000) return cp
        low = 0xDC00 + ((cp - 0x10000) and 0x3FF); return 0xD800 + ((cp - 0x10000) shr 10)
    }
    override fun close() = src.close()
}
class BufferedReader(private val r: Reader, size: Int = 0) : Reader() {
    private var peek = -2
    override fun read(): Int = if (peek != -2) peek.also { peek = -2 } else r.read()
    fun readLine(): String? {
        var c = read(); if (c < 0) return null
        val b = StringBuilder()
        while (c >= 0 && c != 10) { if (c == 13) { peek = r.read(); if (peek == 10) peek = -2; return b.toString() }; b.append(c.toChar()); c = read() }
        return b.toString()
    }
    fun lineSequence(): Sequence<String> = generateSequence { readLine() }
    fun <T> useLines(f: (Sequence<String>) -> T): T = try { f(lineSequence()) } finally { close() }
    fun forEachLine(f: (String) -> Unit) = lineSequence().forEach(f)
    override fun close() = r.close()
}
abstract class Writer : Closeable { abstract fun write(s: String); open fun flush() {}; override fun close() {} }

fun <T> io(f: () -> T): T = try { f() } catch (e: HostFileError) { throw if (e.code == "ENOENT") FileNotFoundException("${e.path} (No such file or directory)") else IOException("${e.path} (${e.code})") }

class HostInput(private val path: String) : InputStream() {
    private var at = 0L
    init { io { Host.stat(path, true) ?: throw HostFileError("ENOENT", path); Host.read(path, 0, 0) } }
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val g = io { Host.read(path, at, len) }; if (g.isEmpty()) return -1
        g.copyInto(b, off); at += g.size; return g.size
    }
    override fun available(): Int = ((Host.stat(path, true)?.size ?: 0L) - at).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
}
class HostOutput(private val path: String, append: Boolean) : OutputStream() {
    init { io { Host.write(path, ByteArray(0), append, false) } }
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(b: ByteArray, off: Int, len: Int) { if (len > 0) io { Host.write(path, if (off == 0 && len == b.size) b else b.copyOfRange(off, off + len), true, false) } }
}
class FileInputStream(f: File) : FilterInputStream(HostInput(f.path)) { constructor(p: String) : this(File(p)) }
class FileOutputStream(f: File, append: Boolean = false) : FilterOutputStream(HostOutput(f.path, append)) {
    val fd = FileDescriptor()
}
class FileDescriptor { fun sync() {} }
class RandomAccessFile(private val path: String, mode: String) : Closeable {
    constructor(f: File, mode: String) : this(f.path, mode)
    fun readFully(b: ByteArray) = readFully(b, 0, b.size)
    fun readFully(b: ByteArray, off: Int, len: Int) { var d = 0; while (d < len) { val n = read(b, off + d, len - d); if (n < 0) throw EOFException(); d += n } }
    private var at = 0L
    init { if (mode == "r") io { Host.read(path, 0, 0) } }
    fun length(): Long = Host.stat(path, true)?.size ?: 0
    fun seek(p: Long) { at = p }
    fun read(b: ByteArray, off: Int, len: Int): Int { val g = io { Host.read(path, at, len) }; if (g.isEmpty()) return -1; g.copyInto(b, off); at += g.size; return g.size }
    override fun close() {}
}

class File(p: String) : Comparable<File> {
    constructor(dir: File?, name: String) : this(if (dir == null) name else dir.path.trimEnd('/') + "/" + name.trimStart('/'))
    constructor(dir: String, name: String) : this(File(dir), name)
    val path: String = p.replace(Regex("/{2,}"), "/").let { if (it.length > 1) it.trimEnd('/') else it }
    val name: String get() = path.substringAfterLast('/')
    val parent: String? get() = path.lastIndexOf('/').let { if (it < 0) null else if (it == 0) (if (path.length > 1) "/" else null) else path.substring(0, it) }
    val parentFile: File? get() = parent?.let { File(it) }
    val absolutePath: String get() = if (path.startsWith("/")) path else Host.realpath(".") + "/" + path
    val absoluteFile: File get() = File(absolutePath)
    val canonicalPath: String get() = canonical(absolutePath)
    val canonicalFile: File get() = File(canonicalPath)
    val isAbsolute get() = path.startsWith("/")
    private fun st() = try { Host.stat(path, true) } catch (_: HostFileError) { null }
    val isFile get() = st()?.kind == 'f'
    val isDirectory get() = st()?.kind == 'd'
    val isHidden get() = name.startsWith(".")
    fun exists() = st() != null
    fun length(): Long = st()?.size ?: 0
    fun lastModified(): Long = st()?.let { it.mtimeSec * 1000 + it.mtimeNano / 1_000_000 } ?: 0
    fun setLastModified(ms: Long): Boolean = ok { Host.utime(path, ms / 1000, (ms % 1000 * 1_000_000).toInt()) }
    fun canRead() = exists()
    fun canWrite() = exists()
    fun canExecute() = (st()?.mode ?: 0) and 64 != 0
    fun mkdir(): Boolean = ok { Host.mkdir(path) }
    fun mkdirs(): Boolean { if (exists()) return false; parentFile?.let { if (!it.exists()) it.mkdirs() }; return mkdir() }
    fun delete(): Boolean = ok { if (Host.stat(path, false)?.kind == 'd') Host.rmdir(path) else Host.unlink(path) }
    fun renameTo(o: File): Boolean = ok { Host.rename(path, o.path) }
    fun list(): Array<String>? = if (isDirectory) Host.list(path).toTypedArray() else null
    fun listFiles(): Array<File>? = list()?.map { File(this, it) }?.toTypedArray()
    fun listFiles(f: (File) -> Boolean): Array<File>? = listFiles()?.filter(f)?.toTypedArray()
    fun createNewFile(): Boolean = ok { Host.write(path, ByteArray(0), false, true) }
    fun deleteOnExit() {}
    fun setWritable(b: Boolean, o: Boolean = true): Boolean = perm(128, b)
    fun setReadable(b: Boolean, o: Boolean = true): Boolean = perm(256, b)
    fun setExecutable(b: Boolean, o: Boolean = true): Boolean = perm(64, b)
    private fun perm(bit: Int, on: Boolean) = ok { val m = Host.stat(path, true)?.mode ?: 0; Host.chmod(path, (if (on) m or bit else m and bit.inv()) and 0x1ff) }
    fun toPath() = java.nio.file.Path(path)
    override fun compareTo(other: File) = path.compareTo(other.path)
    override fun equals(other: Any?) = other is File && other.path == path
    override fun hashCode() = path.hashCode()
    override fun toString() = path
    private fun ok(f: () -> Unit) = try { f(); true } catch (_: HostFileError) { false }
    companion object {
        const val separator = "/"
        const val separatorChar = '/'
        fun createTempFile(prefix: String, suffix: String?, dir: File? = null): File = File(dir ?: File(Host.tempDir()), prefix + kotlin.random.Random.nextLong(Long.MAX_VALUE) + (suffix ?: ".tmp")).also { it.createNewFile() }
        private fun canonical(p: String): String {
            val tail = ArrayDeque<String>(); var at = java.nio.file.Path(p).normalize().toString()
            while (true) { try { return (Host.realpath(at).trimEnd('/') + tail.joinToString("") { "/$it" }).ifEmpty { "/" } } catch (_: HostFileError) { if (at == "/" || at.isEmpty()) return p; tail.addFirst(at.substringAfterLast('/')); at = at.substringBeforeLast('/').ifEmpty { "/" } } }
        }
    }
}

class PushbackInputStream(private val i: InputStream, size: Int = 1) : InputStream() {
    private val back = ArrayDeque<Int>()
    fun unread(b: Int) { back.addLast(b and 0xff) }
    override fun read(): Int = back.removeLastOrNull() ?: i.read()
    override fun read(b: ByteArray, off: Int, len: Int): Int { if (len == 0) return 0; val x = back.removeLastOrNull() ?: return i.read(b, off, len); b[off] = x.toByte(); return 1 }
    override fun available() = back.size + i.available()
    override fun close() = i.close()
}

/** Writes characters through to a stream; a [flush] hands on what is held. */
class BufferedWriter(private val o: OutputStream) : Writer() {
    private val held = StringBuilder()
    override fun write(s: String) { held.append(s); if (held.length > 8192) flush() }
    override fun flush() { if (held.isNotEmpty()) { o.write(held.toString().encodeToByteArray()); held.clear() }; o.flush() }
    override fun close() { flush(); o.close() }
}
