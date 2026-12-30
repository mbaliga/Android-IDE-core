package dev.fonebrew.data.project

import dev.fonebrew.domain.project.ProjectWorkspace
import dev.fonebrew.domain.project.WorkspaceErrorKind
import dev.fonebrew.domain.project.WorkspaceException
import dev.fonebrew.domain.project.WorkspacePaths
import dev.fonebrew.domain.project.WsEntry
import dev.fonebrew.domain.project.WsFile
import dev.fonebrew.domain.project.WsWrite
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * [ProjectWorkspace] over an app-private POSIX directory (a Git working tree lives here: the
 * Storage Access Framework has no symlinks or modes and is far too slow for a worktree).
 *
 * Containment: every operation resolves the target's REAL parent directory and requires it to stay
 * inside the real root, so a symlink inside the project can never be used to read or write outside
 * it. A leaf that is itself a symlink is reported as such and never followed for read/write.
 * Compare-and-set saves are serialised per workspace instance by a lock; across processes the
 * atomic rename keeps every observer on a whole file.
 */
class PrivateProjectWorkspace(override val projectId: String, root: File) : ProjectWorkspace {
    private val rootPath: Path = root.toPath().also { Files.createDirectories(it) }.toRealPath()
    private val lock = ReentrantLock()

    val rootDir: File get() = rootPath.toFile()

    // ------------------------------------------------------------------ resolution

    private fun resolve(path: String): Pair<String, Path> {
        val rel = WorkspacePaths.normalize(path)
        val target = if (rel.isEmpty()) rootPath else rootPath.resolve(rel)
        // The REAL parent must stay inside the REAL root (follows symlinked directories).
        val parent = target.parent
        if (rel.isNotEmpty() && parent != null && Files.exists(parent)) {
            val realParent = try { parent.toRealPath() } catch (e: IOException) { throw io(rel, e) }
            if (!realParent.startsWith(rootPath)) throw WorkspaceException(WorkspaceErrorKind.OUTSIDE_ROOT, "'$rel' resolves outside the project", rel)
        }
        return rel to target
    }

    /**
     * Looks at where [rel] really lands before anything is made there. The folders above it may not exist
     * yet, so it is the nearest one that does which has to be inside the project, and not in `.git`: a
     * project that was cloned can hold links that lead to either.
     */
    private fun requireWritable(rel: String) {
        if (WorkspacePaths.isInGit(rel)) throw WorkspaceException(WorkspaceErrorKind.PROTECTED, "'.git' is managed by the Git engine", rel)
        if (rel.isEmpty()) return
        var above = rootPath.resolve(rel).parent
        while (above != rootPath && !Files.exists(above, LinkOption.NOFOLLOW_LINKS)) above = above.parent
        val real = try { above.toRealPath() } catch (e: IOException) { throw io(rel, e) }
        if (!real.startsWith(rootPath)) throw WorkspaceException(WorkspaceErrorKind.OUTSIDE_ROOT, "'$rel' resolves outside the project", rel)
        if (rootPath.relativize(real).any { it.toString().equals(".git", ignoreCase = true) }) {
            throw WorkspaceException(WorkspaceErrorKind.PROTECTED, "'$rel' leads into '.git', which is managed by the Git engine", rel)
        }
    }

    private fun io(rel: String, e: IOException) = WorkspaceException(WorkspaceErrorKind.IO, "I/O error on '$rel': ${e.javaClass.simpleName}", rel, e)

    private fun entryOf(rel: String, p: Path): WsEntry? {
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) return null
        val isLink = Files.isSymbolicLink(p)
        // A symlink leaf is described, not followed: a link pointing out of the root must not leak size/type.
        val dir = !isLink && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
        val size = if (dir || isLink) 0L else try { Files.size(p) } catch (_: IOException) { 0L }
        val mtime = try { Files.getLastModifiedTime(p, LinkOption.NOFOLLOW_LINKS).toMillis() } catch (_: IOException) { 0L }
        return WsEntry(rel, dir, size, mtime, isLink, executable = !dir && !isLink && Files.isExecutable(p))
    }

    // ------------------------------------------------------------------ reads

    override fun stat(path: String): WsEntry? { val (rel, p) = resolve(path); return entryOf(rel, p) }

    override fun list(dir: String, includeGit: Boolean): List<WsEntry> {
        val (rel, p) = resolve(dir)
        val e = entryOf(rel, p) ?: throw WorkspaceException(WorkspaceErrorKind.NOT_FOUND, "no such directory '$rel'", rel)
        if (!e.isDirectory) throw WorkspaceException(WorkspaceErrorKind.NOT_A_DIRECTORY, "'$rel' is not a directory", rel)
        val names = try { p.toFile().list() ?: emptyArray() } catch (e: SecurityException) { emptyArray() }
        return names.asSequence()
            .filter { includeGit || !(rel.isEmpty() && it == ".git") }
            .mapNotNull { n -> entryOf(if (rel.isEmpty()) n else "$rel/$n", p.resolve(n)) }
            .sortedWith(compareBy<WsEntry>({ !it.isDirectory }, { it.name.lowercase() }, { it.name }))
            .toList()
    }

    override fun read(path: String, maxBytes: Long): WsFile {
        val (rel, p) = resolve(path)
        val e = entryOf(rel, p) ?: throw WorkspaceException(WorkspaceErrorKind.NOT_FOUND, "no such file '$rel'", rel)
        if (e.isDirectory || e.isSymlink) throw WorkspaceException(WorkspaceErrorKind.NOT_A_FILE, "'$rel' is not a regular file", rel)
        if (e.size > maxBytes) throw WorkspaceException(WorkspaceErrorKind.TOO_LARGE, "'$rel' is ${e.size} bytes (limit $maxBytes)", rel)
        val bytes = try { Files.readAllBytes(p) } catch (ex: IOException) { throw io(rel, ex) }
        if (bytes.size > maxBytes) throw WorkspaceException(WorkspaceErrorKind.TOO_LARGE, "'$rel' grew past the limit while reading", rel)
        return WsFile(rel, bytes, digest(bytes))
    }

    override fun revisionOf(path: String): String? {
        val (rel, p) = resolve(path)
        val e = entryOf(rel, p) ?: return null
        if (e.isDirectory || e.isSymlink) return null
        return try { digestStream(p) } catch (_: IOException) { null }
    }

    // ------------------------------------------------------------------ writes

    override fun write(path: String, bytes: ByteArray, expectedRevision: String?, createOnly: Boolean): WsWrite = lock.withLock {
        val (rel, p) = resolve(path)
        if (rel.isEmpty()) throw WorkspaceException(WorkspaceErrorKind.NOT_A_FILE, "cannot write the project root", rel)
        requireWritable(rel)
        val existing = entryOf(rel, p)
        if (existing != null && (existing.isDirectory || existing.isSymlink)) throw WorkspaceException(WorkspaceErrorKind.NOT_A_FILE, "'$rel' is not a regular file", rel)
        val actual = if (existing != null) try { digestStream(p) } catch (e: IOException) { throw io(rel, e) } else null
        if (expectedRevision != null && actual != expectedRevision) return WsWrite.Conflict(rel, expectedRevision, actual)
        if (expectedRevision == null && createOnly && existing != null) return WsWrite.Conflict(rel, null, actual)
        try {
            val parent = p.parent
            Files.createDirectories(parent)
            // The parent may have just been created: re-verify containment before writing.
            if (!parent.toRealPath().startsWith(rootPath)) throw WorkspaceException(WorkspaceErrorKind.OUTSIDE_ROOT, "'$rel' resolves outside the project", rel)
            val tmp = Files.createTempFile(parent, ".fb-save-", ".tmp")
            try {
                Files.write(tmp, bytes, StandardOpenOption.TRUNCATE_EXISTING)
                // Keep the executable bit of an overwritten file (scripts must stay runnable).
                if (existing != null && Files.isExecutable(p)) p.toFile().let { tmp.toFile().setExecutable(true, false) }
                try { Files.move(tmp, p, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
                catch (_: AtomicMoveNotSupportedException) { Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING) }
            } finally { Files.deleteIfExists(tmp) }
        } catch (e: IOException) { throw io(rel, e) }
        WsWrite.Saved(rel, digest(bytes))
    }

    override fun mkdirs(path: String) {
        val (rel, p) = resolve(path)
        if (rel.isEmpty()) return
        requireWritable(rel)
        try { Files.createDirectories(p) } catch (e: IOException) { throw io(rel, e) }
        if (!p.toRealPath().startsWith(rootPath)) {
            throw WorkspaceException(WorkspaceErrorKind.OUTSIDE_ROOT, "'$rel' resolves outside the project", rel)
        }
    }

    override fun setExecutable(path: String, executable: Boolean): Unit = lock.withLock {
        val (rel, p) = resolve(path)
        requireWritable(rel)
        val e = entryOf(rel, p) ?: throw WorkspaceException(WorkspaceErrorKind.NOT_FOUND, "no such file '$rel'", rel)
        if (e.isDirectory || e.isSymlink) throw WorkspaceException(WorkspaceErrorKind.NOT_A_FILE, "'$rel' is not a regular file", rel)
        // Everyone's bit goes off too, or the file would still count as one that runs.
        if (e.executable != executable) p.toFile().setExecutable(executable, false)
    }

    override fun rename(from: String, to: String, overwrite: Boolean): Unit = lock.withLock {
        val (relFrom, pFrom) = resolve(from)
        val (relTo, pTo) = resolve(to)
        if (relFrom.isEmpty() || relTo.isEmpty()) throw WorkspaceException(WorkspaceErrorKind.PROTECTED, "the project root cannot be renamed", relFrom)
        requireWritable(relFrom); requireWritable(relTo)
        if (entryOf(relFrom, pFrom) == null) throw WorkspaceException(WorkspaceErrorKind.NOT_FOUND, "no such path '$relFrom'", relFrom)
        if (relTo == relFrom || relTo.startsWith("$relFrom/")) throw WorkspaceException(WorkspaceErrorKind.INVALID_PATH, "cannot move '$relFrom' into itself", relTo)
        if (!overwrite && entryOf(relTo, pTo) != null) throw WorkspaceException(WorkspaceErrorKind.EXISTS, "'$relTo' already exists", relTo)
        try {
            Files.createDirectories(pTo.parent)
            if (!pTo.parent.toRealPath().startsWith(rootPath)) throw WorkspaceException(WorkspaceErrorKind.OUTSIDE_ROOT, "'$relTo' resolves outside the project", relTo)
            if (overwrite) Files.move(pFrom, pTo, StandardCopyOption.REPLACE_EXISTING) else Files.move(pFrom, pTo)
        } catch (e: IOException) { throw io(relFrom, e) }
    }

    override fun delete(path: String, recursive: Boolean): Unit = lock.withLock {
        val (rel, p) = resolve(path)
        if (rel.isEmpty()) throw WorkspaceException(WorkspaceErrorKind.PROTECTED, "the project root cannot be deleted", rel)
        requireWritable(rel)
        val e = entryOf(rel, p) ?: throw WorkspaceException(WorkspaceErrorKind.NOT_FOUND, "no such path '$rel'", rel)
        try {
            if (e.isDirectory) {
                if (!recursive && (p.toFile().list()?.isNotEmpty() == true)) throw WorkspaceException(WorkspaceErrorKind.EXISTS, "'$rel' is not empty", rel)
                deleteTree(p)
            } else Files.delete(p) // a symlink leaf is removed, never followed
        } catch (ex: IOException) { throw io(rel, ex) }
    }

    /** Deletes a directory tree WITHOUT following symlinks (a link is unlinked, its target untouched). */
    private fun deleteTree(p: Path) {
        if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
            p.toFile().list()?.forEach { deleteTree(p.resolve(it)) }
        }
        Files.delete(p)
    }

    companion object {
        fun digest(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

        private fun digestStream(p: Path): String {
            val md = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(p).use { s -> val b = ByteArray(64 * 1024); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return hex(md.digest())
        }

        private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }
}
