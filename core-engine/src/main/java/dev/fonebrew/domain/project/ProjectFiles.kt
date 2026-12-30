// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.project

import dev.fonebrew.domain.workspace.files.FileOpRefusal
import dev.fonebrew.domain.workspace.files.FileOpResult
import dev.fonebrew.domain.workspace.files.FileOperations
import dev.fonebrew.domain.workspace.files.Trash
import dev.fonebrew.domain.workspace.files.UndoToken
import dev.fonebrew.domain.workspace.roots.Guarded
import dev.fonebrew.domain.workspace.roots.PathParse
import dev.fonebrew.domain.workspace.roots.Workspace
import dev.fonebrew.domain.workspace.roots.WorkspacePath
import dev.fonebrew.domain.workspace.roots.WorkspaceRoot
import dev.fonebrew.domain.workspace.roots.WorkspaceSnapshot
import java.io.File

/** One thing in a project's trash. */
data class Trashed(val token: UndoToken, val path: String, val isFolder: Boolean, val bytes: Long, val atMs: Long) {
    val name: String get() = path.substringAfterLast('/')
}

sealed interface FileAnswer {
    /** [token] is what [ProjectFiles.putBack] takes, after something went to the trash. */
    data class Done(val path: String, val token: UndoToken? = null) : FileAnswer
    /** Nothing changed, and [words] say why. [tooBig]: it doesn't fit in the trash, so only deleting it for good is left. */
    data class No(val words: String, val tooBig: Boolean = false) : FileAnswer
}

/**
 * What a person can do to the files of one project by hand: make, rename, delete to the trash and put back.
 * It is theirs alone. The agent writes through [ProjectWorkspace] and its own rules, and is never handed this.
 *
 * Git's own folder can't be touched here either, by name or through a link that leads into it. Words not yet
 * saved ([drafts]) go along when a file is renamed, wait while it is in the trash, and go only when the trash
 * that holds it is emptied.
 */
class ProjectFiles(private val id: String, name: String, root: File, private val trash: Trash, private val drafts: DraftJournal) {
    private val workspace = Workspace(WorkspaceSnapshot(listOf(WorkspaceRoot(id, name, root.path))))
    private val ops = FileOperations(workspace, trash)

    fun newFile(folder: String, name: String): FileAnswer = odd(name) ?: at(join(folder, name), { ops.createFile(it) })

    fun newFolder(folder: String, name: String): FileAnswer = odd(name) ?: at(join(folder, name), ops::createDirectory)

    fun rename(path: String, newName: String): FileAnswer {
        val name = newName.trim()
        if (name == path.substringAfterLast('/')) return FileAnswer.Done(path)
        if (isGit(name)) return GIT
        odd(name)?.let { return it }
        return at(path) { p ->
            ops.rename(p, name).also { r -> if (r is FileOpResult.Done) moveDrafts(path, r.path!!.rel) }
        }
    }

    /** To the trash. */
    fun delete(path: String): FileAnswer = at(path) { ops.delete(it) }

    /** For something too big for the trash, after asking. There is no way back from this. */
    fun deleteForGood(path: String): FileAnswer = at(path) { p -> ops.delete(p, permanent = true).also { if (it is FileOpResult.Done) draftsUnder(path).forEach(drafts::clear) } }

    /** Newest first. What has been there too long goes now, not at the next delete. */
    fun trashed(): List<Trashed> {
        trash.purge()
        return trash.list().filter { it.rootId == id }.map { Trashed(it.token, it.rel, it.isDir, it.bytes, it.deletedAtMs) }.reversed()
    }

    fun putBack(token: UndoToken): FileAnswer = answer(ops.undoDelete(token), "")

    fun emptyTrash() {
        val gone = trashed().map { it.path }
        trash.empty()
        // Something new may stand where the old one was; its unsaved words are its own.
        gone.flatMap(::draftsUnder).filter { !exists(it) }.forEach(drafts::clear)
    }

    fun hasUnsaved(path: String): Boolean = draftsUnder(path).isNotEmpty()

    private fun draftsUnder(path: String): List<String> =
        (drafts.paths().filter { it == path || it.startsWith("$path/") } + listOfNotNull(path.takeIf { drafts.get(it) != null })).distinct()

    private fun moveDrafts(from: String, to: String) = draftsUnder(from).forEach { old ->
        if (drafts.get(old)?.let { drafts.put(it.copy(path = to + old.removePrefix(from))) } != false) drafts.clear(old)
    }

    private fun exists(rel: String): Boolean = (WorkspacePath.parse(id, rel) as? PathParse.Ok)
        ?.let { workspace.resolve(it.path, followFinalSymlink = false) as? Guarded.Ok }
        ?.let { java.nio.file.Files.exists(it.path, java.nio.file.LinkOption.NOFOLLOW_LINKS) } == true

    private fun join(folder: String, name: String) = (if (folder.isEmpty()) "" else "$folder/") + name.trim()

    private fun at(rel: String, act: (WorkspacePath) -> FileOpResult): FileAnswer {
        val p = when (val r = WorkspacePath.parse(id, rel)) {
            is PathParse.Ok -> r.path
            is PathParse.Refused -> return FileAnswer.No("That can't be a name in this project.")
        }
        if (p.isRoot || rel.endsWith("/")) return FileAnswer.No("Give it a name.")
        if (p.rel.split('/').any(::isGit) || leadsToGit(p)) return GIT
        return answer(act(p), p.name)
    }

    private fun leadsToGit(p: WorkspacePath): Boolean {
        val top = (workspace.resolve(WorkspacePath.root(id)) as? Guarded.Ok)?.path ?: return false
        val above = (workspace.resolve(p.parent!!) as? Guarded.Ok)?.path ?: return false
        return top.relativize(above).any { isGit(it.toString()) }
    }

    /** Signs that the editor and Git can't have in a name. */
    private fun odd(name: String): FileAnswer.No? = if (name.any { it == '\\' || it.isISOControl() }) FileAnswer.No("A name can't have \\ in it. For a folder in between, use /.") else null

    private fun isGit(name: String) = name.equals(".git", ignoreCase = true)

    private fun answer(r: FileOpResult, name: String): FileAnswer = when (r) {
        is FileOpResult.Done -> FileAnswer.Done(r.path!!.rel, r.undo)
        is FileOpResult.Failed -> FileAnswer.No("That didn't work. ${r.message}")
        is FileOpResult.Refused -> when (r.reason) {
            FileOpRefusal.ALREADY_EXISTS, FileOpRefusal.WRONG_TYPE -> FileAnswer.No("There is already something with that name here.")
            FileOpRefusal.NOT_FOUND -> FileAnswer.No(if (name.isEmpty()) "It is no longer in the trash." else "$name is no longer there.")
            FileOpRefusal.INVALID_NAME -> FileAnswer.No("A name can't be empty or have a slash in it.")
            FileOpRefusal.TOO_LARGE_FOR_TRASH -> FileAnswer.No("$name is too big for the trash.", tooBig = true)
            FileOpRefusal.PATH_ESCAPE -> FileAnswer.No("That leads outside this project.")
            else -> FileAnswer.No("That can't be done here.")
        }
    }

    private companion object { val GIT = FileAnswer.No("Git keeps its own files there, so they stay as they are.") }
}
