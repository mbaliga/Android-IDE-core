package dev.fonebrew.domain.net

import dev.fonebrew.domain.gitcore.GitErrorKind
import dev.fonebrew.domain.gitcore.GitException
import dev.fonebrew.domain.gitcore.client.GitClientException
import dev.fonebrew.domain.gitcore.client.GitFailure
import dev.fonebrew.domain.gitcore.merge.SessionErrorKind
import dev.fonebrew.domain.gitcore.merge.SessionException
import dev.fonebrew.domain.project.WorkspaceErrorKind
import dev.fonebrew.domain.project.WorkspaceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectTroubleTest {
    private fun git(kind: GitErrorKind, message: String, vararg paths: String) = ProjectTrouble.of(GitException(kind, message, paths.toList()))

    @Test fun `what Git says for itself becomes what to do`() {
        val detached = "This project shows an older commit and not a branch. Switch to a branch first."
        assertEquals(detached, git(GitErrorKind.INVALID_ARGUMENT, "HEAD is detached; check out a branch to push"))
        assertEquals("the same through the client", detached, ProjectTrouble.of(GitClientException(GitFailure.InvalidRequest("HEAD is detached; check out a branch to pull into"))))
        assertEquals("a.txt isn't there any more, or Git doesn't follow it. Look at the list again.", git(GitErrorKind.NOT_FOUND, "pathspec 'a.txt' did not match any files", "a.txt"))
        assertEquals("There is already something called main. Choose another name.", git(GitErrorKind.REF_CONFLICT, "branch 'main' already exists"))
        assertEquals("old isn't there. It may have been renamed or deleted.", git(GitErrorKind.NOT_FOUND, "branch 'old' not found"))
        assertEquals("Changes that aren't committed would be lost in a, b and 2 more. Commit or discard them first.", git(GitErrorKind.DIRTY_TREE, "local changes would be overwritten: a, b, c, d", "a", "b", "c", "d"))
        assertEquals("main has newer commits on the server, so nothing was pushed. Get those first, then push again.", ProjectTrouble.of(GitClientException(GitFailure.NonFastForward("refs/heads/main"))))
        assertEquals("It couldn't be reached. Check the connection and the address.", ProjectTrouble.of(GitClientException(GitFailure.Network("Unable to resolve host x"))))
    }

    @Test fun `every kind has a sentence and none of the developer's words get through`() {
        val raw = "ref tree-ish blob 1a2b3c bogus: refs/heads"
        val all = GitErrorKind.entries.map { git(it, raw) } +
            WorkspaceErrorKind.entries.map { ProjectTrouble.of(WorkspaceException(it, raw)) } +
            SessionErrorKind.entries.map { ProjectTrouble.of(SessionException(it, raw)) } +
            listOf(
                GitFailure.ProtocolError(raw), GitFailure.Integrity(raw), GitFailure.Unsupported(raw), GitFailure.Network(raw), GitFailure.RedirectRefused(raw),
                GitFailure.InvalidRequest(raw), GitFailure.LocalRepository(GitErrorKind.IO, raw), GitFailure.LocalChanges(emptyList()), GitFailure.Cancelled,
            ).map { ProjectTrouble.of(GitClientException(it)) } +
            listOf(IllegalStateException(raw), IllegalArgumentException(raw), java.io.IOException(raw), NullPointerException()).map(ProjectTrouble::of)
        for (s in all) {
            assertFalse(s, "bogus" in s)
            assertTrue(s, s.endsWith(".") && s[0].isUpperCase())
        }
    }

    @Test fun `a sentence somebody wrote for people is kept`() {
        assertEquals("Another merge is unfinished here. Finish it first.", ProjectTrouble.of(IllegalStateException("Another merge is unfinished here. Finish it first.")))
        assertEquals("That zip has too many files in it.", ProjectTrouble.of(java.io.IOException("That zip has too many files in it.")))
    }

    @Test fun `a full phone is said to be full and not the connection to be broken`() {
        val full = java.io.IOException("write failed: ENOSPC (No space left on device)")
        for (t in listOf(full, GitException(GitErrorKind.IO, "open for write failed: IOException", emptyList(), full), GitClientException(GitFailure.Network("IOException"), full)))
            assertTrue(ProjectTrouble.of(t), "full" in ProjectTrouble.of(t))
        assertTrue("the server's own trouble", "server" in ProjectTrouble.of(GitClientException(GitFailure.RemoteError("No space left on device"), java.io.IOException("No space left on device"))))
    }

    @Test fun `signing in by SSH key never asks for a token`() {
        val T = dev.fonebrew.domain.gitcore.transport.SshKeyTrouble::class.java.enumConstants
        for (why in T) ProjectTrouble.of(GitClientException(GitFailure.SshKey("h.test", why))).let { assertFalse(it, "token" in it); assertTrue(it, "SSH key" in it && "h.test" in it) }
    }
}
