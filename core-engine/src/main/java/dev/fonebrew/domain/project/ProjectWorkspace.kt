package dev.fonebrew.domain.project

/**
 * The small port every project-level reader/writer goes through: the editor, the Git working tree
 * views, agent edit tools and (later) run mirroring all open files of ONE project root through
 * this, never through `java.io.File` directly (execution brief §3A).
 *
 * It is a *project workspace*, not a file manager: paths are relative POSIX paths inside one root,
 * there is no trash, no copy-anywhere and no all-files access. Import/export to shared storage is
 * a separate, user-driven system-picker flow. A Fylz-backed adapter for the same port is backlog.
 *
 * Revisions are content digests (SHA-256 hex), not mtimes: two saves inside one timestamp tick
 * cannot defeat the conflict check. [write] is a compare-and-set: pass the revision you read and
 * the save is refused (typed, nothing written) if the file changed underneath you.
 */
interface ProjectWorkspace {
    /** Stable id of the project this workspace belongs to. */
    val projectId: String

    /** Metadata for [path] ("" is the root), or null if it does not exist. Never follows a symlink out of the root. */
    fun stat(path: String): WsEntry?

    /** Direct children of the directory [dir] ("" = root), directories first then by name. `.git` is hidden unless [includeGit]. */
    fun list(dir: String = "", includeGit: Boolean = false): List<WsEntry>

    /** Reads a regular file. Throws [WorkspaceException] (TOO_LARGE) rather than truncating. */
    fun read(path: String, maxBytes: Long = DEFAULT_MAX_READ): WsFile

    /** Revision of [path] now, or null if it is not a regular file. Cheap enough to call before every save. */
    fun revisionOf(path: String): String?

    /**
     * Writes [bytes] atomically (temp file + rename in the same directory). [expectedRevision]:
     * - non-null: the file must exist and have exactly that revision, else [WsWrite.Conflict];
     * - null with [createOnly]: the file must not exist, else [WsWrite.Conflict];
     * - null otherwise: unconditional overwrite/create (parents are created).
     */
    fun write(path: String, bytes: ByteArray, expectedRevision: String? = null, createOnly: Boolean = false): WsWrite

    fun mkdirs(path: String)

    /** Whether the file may be run as a program, which Git keeps too. Does nothing where there is no such mark. */
    fun setExecutable(path: String, executable: Boolean) {}

    /** Moves a file or directory within the root. Refuses to overwrite unless [overwrite]. */
    fun rename(from: String, to: String, overwrite: Boolean = false)

    /** Deletes a file, or a directory when [recursive]. The root and `.git` can never be deleted. */
    fun delete(path: String, recursive: Boolean = false)

    companion object {
        const val DEFAULT_MAX_READ: Long = 16L * 1024 * 1024
    }
}

data class WsEntry(
    /** Relative POSIX path, "" for the root. */
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modifiedMs: Long,
    val isSymlink: Boolean = false,
    /** Whether the file may be run as a program. Never set for a directory or a link. */
    val executable: Boolean = false,
) {
    val name: String get() = path.substringAfterLast('/')
}

class WsFile(val path: String, val bytes: ByteArray, val revision: String)

sealed interface WsWrite {
    data class Saved(val path: String, val revision: String) : WsWrite
    /** Nothing was written. [actualRevision] is null when the file is absent. */
    data class Conflict(val path: String, val expectedRevision: String?, val actualRevision: String?) : WsWrite
}

enum class WorkspaceErrorKind { INVALID_PATH, OUTSIDE_ROOT, PROTECTED, NOT_FOUND, NOT_A_FILE, NOT_A_DIRECTORY, EXISTS, TOO_LARGE, IO }

class WorkspaceException(val kind: WorkspaceErrorKind, message: String, val path: String? = null, cause: Throwable? = null) :
    RuntimeException(message, cause)

/**
 * Pure path rules shared by every adapter. A valid path is relative, '/'-separated, has no empty,
 * "." or ".." component, no NUL/control characters, and is NFC-agnostic (compared byte-wise).
 * Writes and deletes inside `.git` are PROTECTED: the Git engine owns that directory.
 */
object WorkspacePaths {
    fun normalize(path: String): String {
        if (path.isEmpty()) return ""
        if (path.startsWith("/") || path.contains('\\') || path.any { it.code < 0x20 || it.code == 0x7f }) {
            throw WorkspaceException(WorkspaceErrorKind.INVALID_PATH, "not a project-relative path: '${path.take(80)}'", path)
        }
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." }) throw WorkspaceException(WorkspaceErrorKind.INVALID_PATH, "path escapes the project: '${path.take(80)}'", path)
        return parts.joinToString("/")
    }

    fun isInGit(normalized: String): Boolean = normalized == ".git" || normalized.startsWith(".git/")

    fun parent(normalized: String): String = normalized.substringBeforeLast('/', "")
}
