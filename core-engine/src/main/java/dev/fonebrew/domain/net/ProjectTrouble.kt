// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.net

import dev.fonebrew.domain.gitcore.GitErrorKind
import dev.fonebrew.domain.gitcore.GitException
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure
import dev.fonebrew.domain.gitcore.merge.SessionErrorKind
import dev.fonebrew.domain.gitcore.merge.SessionException
import dev.fonebrew.domain.project.WorkspaceErrorKind
import dev.fonebrew.domain.project.WorkspaceException

/**
 * What went wrong in a project on this phone, for a person. Git and the file layer say it for a developer
 * ("HEAD is detached", "pathspec did not match"), so here it becomes what happened and what to do. Nothing
 * that Git words for itself comes through: an unknown message gets the sentence for its kind.
 */
object ProjectTrouble {
    fun of(t: Throwable): String = when {
        // Whatever it stopped, and not when it is the server that has no room.
        Trouble.isFull(t) && (t as? GitClientException)?.failure?.remoteReason == null -> Trouble.words("ENOSPC")
        else -> said(t)
    }

    private fun said(t: Throwable): String = when (t) {
        is GitClientException -> failure(t.failure)
        is GitException -> git(t.kind, t.message, t.paths)
        is WorkspaceException -> Trouble.words(t.message, file(t.kind))
        is SessionException -> Trouble.words(t.message, conflict(t.kind))
        // Zip and stream errors say what is wrong with the file. Anything deeper down may name a path.
        is java.util.zip.ZipException -> "That file isn't a zip, or it is damaged."
        is java.io.IOException -> t.message?.takeIf { it.startsWith("That ") } ?: NO_FILE
        is IllegalArgumentException -> Trouble.words(t.message, "That can't be used.")
        else -> Trouble.of(t, "That didn't work. Try again.")
    }

    private fun failure(f: GitFailure): String = when (f) {
        is GitFailure.LocalChanges -> dirty(f.paths)
        is GitFailure.InvalidRequest -> git(GitErrorKind.INVALID_ARGUMENT, f.detail, emptyList())
        is GitFailure.LocalRepository -> git(f.kind, f.detail, emptyList())
        is GitFailure.NonFastForward -> "${branch(f.ref)} has newer commits on the server, so nothing was pushed. Get those first, then push again."
        is GitFailure.LeaseStale -> "${branch(f.ref)} changed on the server since you last looked, so nothing was pushed. Get the changes and look at them, then try again."
        is GitFailure.Rejected -> "The server didn't take ${branch(f.ref)}. It said: \"${f.remoteReason}\"."
        is GitFailure.ProtocolError -> "The server gave an answer that Git can't use. Check that the address is the one of a Git project."
        is GitFailure.Integrity -> "What the server sent was incomplete or damaged. Nothing in your project was changed. Try again."
        is GitFailure.Network -> Trouble.words(f.detail, "The connection failed. Check it and the address, then try again.")
        is GitFailure.RedirectRefused -> "The server sent Fonebrew on to an address that isn't safe, so it stopped there. Your sign-in wasn't sent."
        is GitFailure.HostKeyRejected -> "${f.host} is new to this phone, or it isn't the server it was before. Check its fingerprint first, under Git access, on the list of projects."
        is GitFailure.Unsupported -> UNSUPPORTED
        is GitFailure.Cancelled -> "Stopped."
        else -> f.explanation
    }

    private fun git(kind: GitErrorKind, message: String?, paths: List<String>): String {
        val m = message.orEmpty()
        fun has(vararg parts: String) = parts.any { m.contains(it, ignoreCase = true) }
        val name = Regex("'([^']+)'").find(m)?.groupValues?.get(1)
        return when {
            has("HEAD is detached", "detached HEAD") -> "This project shows an older commit and not a branch. Switch to a branch first."
            has("unborn", "does not point at a commit", "has no commit") -> "There is no commit here yet. Make one first."
            has("author identity") -> "A commit needs your name and email. Add them first."
            has("empty commit message") -> "Say in a few words what you changed first."
            has("nothing to commit", "nothing to amend") -> "There is nothing to commit. Nothing has changed since the last one."
            has("nothing to push") -> "There is nothing to push. The server has it all."
            has("no address to push to") -> "This project has no address to push to yet. Add one first."
            has("fast-forward") -> "There are new commits on both sides, so they have to be merged."
            has("unrelated histories") -> "These two have no commit in common, so they can't be merged."
            has("unresolved conflicts", "conflict markers", "unmerged paths") -> "Both sides changed the same places${inFiles(paths)}. Settle those first."
            has("interrupted while writing", "refusing to guess") -> "That was cut off half way. Go back to how it was, then start again."
            has("no merge or cherry-pick", "no rebase in progress", "not stopped on a commit") -> "There is nothing unfinished here any more."
            has("in progress") -> "A merge is unfinished in this project. Finish it or go back first."
            has("branch you are on") -> "You are on that branch. Switch to another one before you delete it."
            has("not fully merged") -> "That branch has commits that are nowhere else, and they would be lost. Merge it first."
            has("repository already exists") -> "There is already a Git project in that folder."
            has("destination already exists and is not") -> "That folder isn't empty. Choose another one."
            has("cannot delete") -> "That can't be deleted."
            has("already exists", "exists as a ref", "refs exist beneath") -> "There is already something called ${name ?: "that"}. Choose another name."
            has("is a directory", "where a directory is needed") && kind == GitErrorKind.DIRTY_TREE -> "There is something else called ${name ?: "that"} in the way. Move or rename it first."
            has("remote url", "remote address", "submodule url") -> "That address can't be used. Check it for typing mistakes."
            has("branch '", "no remote named") && kind == GitErrorKind.NOT_FOUND -> "${name ?: "That branch"} isn't there. It may have been renamed or deleted."
            has("pathspec", "path matches", "no paths given", "is not tracked", "does not exist in the work tree") -> "${paths.firstOrNull() ?: "That file"} isn't there any more, or Git doesn't follow it. Look at the list again."
            else -> Trouble.words(message, byKind(kind, paths))
        }
    }

    private fun byKind(kind: GitErrorKind, paths: List<String>): String = when (kind) {
        GitErrorKind.MALFORMED, GitErrorKind.CHECKSUM -> "Something in this project's Git history is damaged, so nothing was changed. If a server has a copy, get it from there again."
        GitErrorKind.LIMIT_EXCEEDED -> "That is more than Fonebrew can open on a phone."
        GitErrorKind.NOT_FOUND -> "Git couldn't find that. It may have been renamed or deleted."
        GitErrorKind.UNSAFE_PATH -> "${paths.firstOrNull() ?: "A file in there"} points outside the project, so it was left alone."
        GitErrorKind.LOCKED -> "Something else is still working in this project. Try again in a moment."
        GitErrorKind.REF_CONFLICT -> "The branch changed in the meantime, so it was left as it is. Look at it and try again."
        GitErrorKind.INVALID_REF_NAME -> "That name can't be used. Letters, numbers and hyphens work, spaces don't."
        GitErrorKind.DIRTY_TREE -> dirty(paths)
        GitErrorKind.UNSUPPORTED -> UNSUPPORTED
        GitErrorKind.IO -> NO_FILE
        GitErrorKind.INVALID_ARGUMENT -> "Git can't do that here."
    }

    private fun file(kind: WorkspaceErrorKind): String = when (kind) {
        WorkspaceErrorKind.INVALID_PATH -> "That name or place can't be used. Choose another one."
        WorkspaceErrorKind.OUTSIDE_ROOT -> "That is outside the project, so it was left alone."
        WorkspaceErrorKind.PROTECTED -> "That belongs to the project itself, so it can't be changed by hand."
        WorkspaceErrorKind.NOT_FOUND -> "That file isn't there any more."
        WorkspaceErrorKind.NOT_A_FILE -> "That isn't a file that can be opened."
        WorkspaceErrorKind.NOT_A_DIRECTORY -> "That is a file and not a folder."
        WorkspaceErrorKind.EXISTS -> "There is already something there. Choose another name."
        WorkspaceErrorKind.TOO_LARGE -> "That file is too big to open here."
        WorkspaceErrorKind.IO -> NO_FILE
    }

    private fun conflict(kind: SessionErrorKind): String = when (kind) {
        SessionErrorKind.UNKNOWN_PATH, SessionErrorKind.REGION_OUT_OF_RANGE -> "That place is settled already, or the file has changed. Open it again."
        SessionErrorKind.NOT_A_TEXT_CONFLICT, SessionErrorKind.MARKERS_MALFORMED -> "This file can't be settled piece by piece. Choose one side for all of it."
        SessionErrorKind.UNRESOLVED_REGIONS, SessionErrorKind.MARKERS_REMAIN -> "Some places in this file aren't settled yet. Choose a side for each of them first."
        SessionErrorKind.BASE_UNAVAILABLE -> "What it was before isn't known for this place. Choose one of the two sides."
        SessionErrorKind.VERSION_MISSING -> "That version of the file isn't there. Choose the other one."
    }

    private fun dirty(paths: List<String>) = "Changes that aren't committed would be lost${inFiles(paths)}. Commit or discard them first."

    private fun inFiles(paths: List<String>): String = when {
        paths.isEmpty() -> ""
        paths.size <= 3 -> " in ${if (paths.size == 1) paths[0] else paths.dropLast(1).joinToString(", ") + " and " + paths.last()}"
        else -> " in ${paths[0]}, ${paths[1]} and ${paths.size - 2} more"
    }

    private fun branch(ref: String) = ref.removePrefix("refs/heads/").removePrefix("refs/tags/")

    private const val NO_FILE = "The file couldn't be read or written. There may be no room left."
    private const val UNSUPPORTED = "This project uses something of Git that Fonebrew can't do yet. Nothing was changed."
}
