// SPDX-License-Identifier: GPL-3.0-or-later
// java.nio.file for one kind of disk: absolute '/' paths on a POSIX file system.
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.nio.file

import dev.fonebrew.portable.Host
import dev.fonebrew.portable.HostFileError
import dev.fonebrew.portable.HostStat
import java.io.*
import java.nio.charset.Charset
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermission

open class FileSystemException(val file: String?, val otherFile: String? = null, val reason: String? = null) : IOException(listOfNotNull(file, otherFile, reason).joinToString(": "))
class NoSuchFileException(f: String?, o: String? = null, r: String? = null) : FileSystemException(f, o, r)
class FileAlreadyExistsException(f: String?, o: String? = null, r: String? = null) : FileSystemException(f, o, r)
class DirectoryNotEmptyException(f: String?) : FileSystemException(f)
class NotDirectoryException(f: String?) : FileSystemException(f)
class AccessDeniedException(f: String?, o: String? = null, r: String? = null) : FileSystemException(f, o, r)
class AtomicMoveNotSupportedException(f: String?, o: String?, r: String?) : FileSystemException(f, o, r)
class FileSystemLoopException(f: String?) : FileSystemException(f)
class InvalidPathException(val input: String, reason: String) : IllegalArgumentException("$reason: $input")
class DirectoryIteratorException(e: IOException) : RuntimeException(e.message, e)

interface CopyOption
interface OpenOption
enum class LinkOption : CopyOption, OpenOption { NOFOLLOW_LINKS }
enum class StandardCopyOption : CopyOption { REPLACE_EXISTING, COPY_ATTRIBUTES, ATOMIC_MOVE }
enum class StandardOpenOption : OpenOption { READ, WRITE, APPEND, TRUNCATE_EXISTING, CREATE, CREATE_NEW, SYNC, DSYNC }
enum class FileVisitResult { CONTINUE, TERMINATE, SKIP_SUBTREE, SKIP_SIBLINGS }

class Path(p: String) : Comparable<Path>, Iterable<Path> {
    private val s: String = run {
        if ('\u0000' in p) throw InvalidPathException(p, "Nul character not allowed")
        p.replace(Regex("/{2,}"), "/").let { if (it.length > 1) it.trimEnd('/') else it }
    }
    private val parts: List<String> get() = s.split('/').filter { it.isNotEmpty() }
    val isAbsolute: Boolean get() = s.startsWith("/")
    val fileName: Path? get() = if (s == "/") null else Path(s.substringAfterLast('/'))
    val parent: Path? get() = s.lastIndexOf('/').let { if (it < 0) null else if (it == 0) (if (s.length > 1) Path("/") else null) else Path(s.substring(0, it)) }
    val root: Path? get() = if (isAbsolute) Path("/") else null
    val nameCount: Int get() = if (s.isEmpty()) 1 else parts.size
    fun getName(i: Int) = Path(parts[i])
    fun subpath(a: Int, b: Int) = Path(parts.subList(a, b).joinToString("/"))
    fun resolve(o: String): Path = if (o.startsWith("/")) Path(o) else if (o.isEmpty()) this else if (s.isEmpty()) Path(o) else Path("$s/$o")
    fun resolve(o: Path): Path = resolve(o.s)
    fun resolveSibling(o: String): Path = parent?.resolve(o) ?: Path(o)
    fun relativize(o: Path): Path {
        val a = parts; val b = o.parts; var i = 0
        while (i < a.size && i < b.size && a[i] == b[i]) i++
        return Path((List(a.size - i) { ".." } + b.drop(i)).joinToString("/"))
    }
    fun startsWith(o: Path): Boolean = isAbsolute == o.isAbsolute && parts.size >= o.parts.size && parts.subList(0, o.parts.size) == o.parts
    fun startsWith(o: String): Boolean = startsWith(Path(o))
    fun endsWith(o: String): Boolean = parts.takeLast(Path(o).parts.size) == Path(o).parts
    fun normalize(): Path {
        val out = ArrayList<String>()
        for (x in parts) when { x == "." -> Unit; x == ".." && out.isNotEmpty() && out.last() != ".." -> out.removeAt(out.size - 1); x == ".." && isAbsolute -> Unit; else -> out += x }
        return Path((if (isAbsolute) "/" else "") + out.joinToString("/"))
    }
    fun toAbsolutePath(): Path = if (isAbsolute) this else Path(Host.realpath(".")).resolve(this)
    fun toRealPath(vararg o: LinkOption): Path = nio { if (o.isEmpty()) Path(Host.realpath(s)) else { stat(toAbsolutePath(), false); toAbsolutePath().normalize() } }
    fun toFile() = File(s)
    override fun iterator() = parts.map { Path(it) }.iterator()
    override fun compareTo(other: Path) = s.compareTo(other.s)
    override fun equals(other: Any?) = other is Path && other.s == s
    override fun hashCode() = s.hashCode()
    override fun toString() = s
    companion object { fun of(a: String, vararg more: String) = Paths.get(a, *more) }
}
object Paths { fun get(a: String, vararg more: String): Path = Path((listOf(a) + more).filter { it.isNotEmpty() }.joinToString("/")) }

internal fun <T> nio(f: () -> T): T = try { f() } catch (e: HostFileError) {
    throw when (e.code) {
        "ENOENT" -> NoSuchFileException(e.path); "EEXIST" -> FileAlreadyExistsException(e.path); "ENOTEMPTY" -> DirectoryNotEmptyException(e.path)
        "EACCES", "EPERM" -> AccessDeniedException(e.path); "ENOTDIR" -> FileSystemException(e.path, null, "Not a directory"); "ELOOP" -> FileSystemLoopException(e.path)
        else -> FileSystemException(e.path, null, e.code)
    }
}
internal fun stat(p: Path, follow: Boolean): HostStat = Host.stat(p.toString(), follow) ?: throw HostFileError("ENOENT", p.toString())

interface DirectoryStream<T> : Closeable, Iterable<T>
private class Listed(private val l: List<Path>) : DirectoryStream<Path> { override fun iterator() = l.iterator(); override fun close() {} }

interface FileVisitor<T> {
    fun preVisitDirectory(dir: T, attrs: BasicFileAttributes): FileVisitResult
    fun visitFile(file: T, attrs: BasicFileAttributes): FileVisitResult
    fun visitFileFailed(file: T, exc: IOException): FileVisitResult
    fun postVisitDirectory(dir: T, exc: IOException?): FileVisitResult
}
open class SimpleFileVisitor<T> : FileVisitor<T> {
    override fun preVisitDirectory(dir: T, attrs: BasicFileAttributes) = FileVisitResult.CONTINUE
    override fun visitFile(file: T, attrs: BasicFileAttributes) = FileVisitResult.CONTINUE
    override fun visitFileFailed(file: T, exc: IOException): FileVisitResult = throw exc
    override fun postVisitDirectory(dir: T, exc: IOException?): FileVisitResult { if (exc != null) throw exc; return FileVisitResult.CONTINUE }
}

object Files {
    private fun follow(o: Array<out Any>) = LinkOption.NOFOLLOW_LINKS !in o
    private fun st(p: Path, f: Boolean) = try { Host.stat(p.toString(), f) } catch (_: HostFileError) { null }
    fun exists(p: Path, vararg o: LinkOption) = st(p, follow(o)) != null
    fun notExists(p: Path, vararg o: LinkOption) = !exists(p, *o)
    fun isDirectory(p: Path, vararg o: LinkOption) = st(p, follow(o))?.kind == 'd'
    fun isRegularFile(p: Path, vararg o: LinkOption) = st(p, follow(o))?.kind == 'f'
    fun isSymbolicLink(p: Path) = st(p, false)?.kind == 'l'
    fun isReadable(p: Path) = exists(p)
    fun isWritable(p: Path) = exists(p)
    fun isExecutable(p: Path) = st(p, true)?.let { it.mode and 64 != 0 } ?: false
    fun isHidden(p: Path) = p.fileName.toString().startsWith(".")
    fun isSameFile(a: Path, b: Path): Boolean = a == b || nio { val x = stat(a, true); val y = stat(b, true); x.ino == y.ino && x.dev == y.dev }
    fun size(p: Path): Long = nio { stat(p, true).size }
    fun getLastModifiedTime(p: Path, vararg o: LinkOption): FileTime = nio { stat(p, follow(o)).let { FileTime(it.mtimeSec, it.mtimeNano) } }
    fun setLastModifiedTime(p: Path, t: FileTime): Path { nio { Host.utime(p.toString(), t.sec, t.nano) }; return p }
    fun <A : Any> readAttributes(p: Path, type: JavaType<A>, vararg o: LinkOption): A = nio { @Suppress("UNCHECKED_CAST") (BasicFileAttributes(stat(p, follow(o))) as A) }
    fun readAttributes(p: Path, which: String, vararg o: LinkOption): Map<String, Any?> = nio { stat(p, follow(o)).let {
        mapOf("size" to it.size, "lastModifiedTime" to FileTime(it.mtimeSec, it.mtimeNano), "ctime" to FileTime(it.ctimeSec, it.ctimeNano), "dev" to it.dev, "ino" to it.ino, "uid" to it.uid.toInt(), "gid" to it.gid.toInt(), "mode" to it.mode) } }
    fun getPosixFilePermissions(p: Path, vararg o: LinkOption): Set<PosixFilePermission> = nio { val m = stat(p, follow(o)).mode; PosixFilePermission.entries.filter { m and it.bit != 0 }.toMutableSet() }
    fun setPosixFilePermissions(p: Path, s: Set<PosixFilePermission>): Path { nio { Host.chmod(p.toString(), s.fold(0) { a, x -> a or x.bit }) }; return p }
    fun createDirectory(p: Path): Path { nio { Host.mkdir(p.toString()) }; return p }
    fun createDirectories(p: Path, vararg a: FileAttribute<*>): Path {
        val s = st(p, true); if (s != null) { if (s.kind != 'd') throw FileAlreadyExistsException(p.toString()); return p }
        p.parent?.let { createDirectories(it) }
        try { createDirectory(p) } catch (e: FileAlreadyExistsException) { if (!isDirectory(p)) throw e }
        return p
    }
    fun createFile(p: Path): Path { nio { Host.write(p.toString(), ByteArray(0), false, true) }; return p }
    private fun temp(pre: String?, suf: String) = (pre ?: "") + kotlin.random.Random.nextLong(Long.MAX_VALUE) + suf
    fun createTempFile(dir: Path?, pre: String?, suf: String?, vararg a: FileAttribute<*>): Path = createFile((dir ?: Path(Host.tempDir())).resolve(temp(pre, suf ?: ".tmp")))
    fun createTempFile(pre: String?, suf: String?): Path = createTempFile(null, pre, suf)
    fun createTempDirectory(pre: String?): Path = createDirectory(Path(Host.realpath(Host.tempDir())).resolve(temp(pre, "")))
    fun createTempDirectory(dir: Path, pre: String?): Path = createDirectory(dir.resolve(temp(pre, "")))
    fun createSymbolicLink(p: Path, t: Path, vararg a: FileAttribute<*>): Path { nio { Host.symlink(p.toString(), t.toString()) }; return p }
    fun readSymbolicLink(p: Path): Path = nio { Path(Host.readlink(p.toString())) }
    fun delete(p: Path) = nio { if (stat(p, false).kind == 'd') Host.rmdir(p.toString()) else Host.unlink(p.toString()) }
    fun deleteIfExists(p: Path): Boolean = if (st(p, false) == null) false else { delete(p); true }
    fun move(a: Path, b: Path, vararg o: CopyOption): Path {
        if (StandardCopyOption.REPLACE_EXISTING !in o && StandardCopyOption.ATOMIC_MOVE !in o && exists(b, LinkOption.NOFOLLOW_LINKS) && a != b) throw FileAlreadyExistsException(b.toString())
        nio { Host.rename(a.toString(), b.toString()) }; return b
    }
    fun copy(a: Path, b: Path, vararg o: CopyOption): Path {
        val there = st(b, false)
        if (there != null) { if (StandardCopyOption.REPLACE_EXISTING !in o) throw FileAlreadyExistsException(b.toString()); delete(b) }
        val s = nio { stat(a, LinkOption.NOFOLLOW_LINKS !in o) }
        when (s.kind) { 'd' -> createDirectory(b); 'l' -> createSymbolicLink(b, readSymbolicLink(a)); else -> {
            newInputStream(a).use { i -> newOutputStream(b).use { i.copyTo(it, 256 * 1024) } }
            if (StandardCopyOption.COPY_ATTRIBUTES in o) nio { Host.utime(b.toString(), s.mtimeSec, s.mtimeNano) }
            if (s.mode and 0x49 != 0) nio { Host.chmod(b.toString(), s.mode and 0x1ff) }
        } }
        return b
    }
    fun copy(i: InputStream, b: Path, vararg o: CopyOption): Long { if (exists(b) && StandardCopyOption.REPLACE_EXISTING !in o) throw FileAlreadyExistsException(b.toString()); return newOutputStream(b).use { i.copyTo(it) } }
    fun newInputStream(p: Path, vararg o: OpenOption): InputStream { nio { if (stat(p, true).kind == 'd') throw HostFileError("EISDIR", p.toString()) }; return HostInput(p.toString()) }
    fun newOutputStream(p: Path, vararg o: OpenOption): OutputStream {
        if (StandardOpenOption.CREATE_NEW in o) nio { Host.write(p.toString(), ByteArray(0), false, true) }
        return try { HostOutput(p.toString(), StandardOpenOption.APPEND in o) } catch (_: FileNotFoundException) { throw NoSuchFileException(p.toString()) }
    }
    fun newBufferedReader(p: Path, cs: Charset = Charsets.UTF_8) = newInputStream(p).bufferedReader(cs)
    fun readAllBytes(p: Path): ByteArray = newInputStream(p).use { it.readAllBytes() }
    fun readString(p: Path): String = Charsets.UTF_8.decode(readAllBytes(p), 0, size(p).toInt())
    fun write(p: Path, b: ByteArray, vararg o: OpenOption): Path { nio { Host.write(p.toString(), b, StandardOpenOption.APPEND in o, StandardOpenOption.CREATE_NEW in o) }; return p }
    fun writeString(p: Path, s: String, vararg o: OpenOption): Path = write(p, s.encodeToByteArray(), *o)
    fun newDirectoryStream(p: Path): DirectoryStream<Path> = nio { if (stat(p, true).kind != 'd') throw NotDirectoryException(p.toString()); Listed(Host.list(p.toString()).map { p.resolve(it) }) }
    fun walkFileTree(start: Path, v: FileVisitor<in Path>): Path { walk(start, v); return start }
    private fun walk(p: Path, v: FileVisitor<in Path>): FileVisitResult {
        val a = try { nio { BasicFileAttributes(stat(p, false)) } } catch (e: IOException) { return v.visitFileFailed(p, e) }
        if (!a.isDirectory) return v.visitFile(p, a)
        val kids = try { newDirectoryStream(p).toList() } catch (e: IOException) { return v.visitFileFailed(p, e) }
        when (v.preVisitDirectory(p, a)) { FileVisitResult.TERMINATE -> return FileVisitResult.TERMINATE; FileVisitResult.SKIP_SUBTREE -> return FileVisitResult.CONTINUE; FileVisitResult.SKIP_SIBLINGS -> return FileVisitResult.SKIP_SIBLINGS; else -> Unit }
        for (k in kids) when (walk(k, v)) { FileVisitResult.TERMINATE -> return FileVisitResult.TERMINATE; FileVisitResult.SKIP_SIBLINGS -> break; else -> Unit }
        return v.postVisitDirectory(p, null)
    }
}
