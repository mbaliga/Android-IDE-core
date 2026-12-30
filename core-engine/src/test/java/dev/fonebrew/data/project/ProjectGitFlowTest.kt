package dev.fonebrew.domain.project

import dev.fonebrew.data.project.PrivateProjectWorkspace
import dev.fonebrew.domain.gitcore.Change
import dev.fonebrew.domain.gitcore.GitTestSupport
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.client.ClientEnv
import dev.fonebrew.domain.gitcore.client.ClientEnv.rev
import dev.fonebrew.domain.gitcore.client.ClientEnv.seed
import dev.fonebrew.domain.gitcore.client.ClientEnv.serverCommit
import dev.fonebrew.domain.gitcore.client.GitClient
import dev.fonebrew.domain.gitcore.GitErrorKind
import dev.fonebrew.domain.gitcore.GitException
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.data.gitcore.GitTransports
import dev.fonebrew.domain.gitcore.transport.CredentialProvider
import dev.fonebrew.domain.gitcore.transport.GitHttpFixture
import dev.fonebrew.domain.gitcore.merge.OperationKind
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import dev.fonebrew.domain.project.InnerProject
import dev.fonebrew.domain.project.OnlyHere
import dev.fonebrew.domain.project.FileState
import dev.fonebrew.domain.project.ResolveChoice
import dev.fonebrew.domain.project.PullResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The Wave 1 acceptance flow, against a REAL `git http-backend` server and with the git CLI as the
 * oracle: clone → edit → stage → commit → push → someone else pushes → pull diverges → conflict →
 * resolve → continue → push, then `git fsck` and a server-side log check. No Android, no mocks of
 * the engine; the editor-side write goes through the same [ProjectWorkspace] the app uses.
 */
class ProjectGitFlowTest {
    private lateinit var fx: GitHttpFixture
    private lateinit var work: File
    private val me = Identity("Phone User", "phone@example.test")
    private val git = ProjectGit(GitClient(JvmFileSystem(), GitTransports(CredentialProvider.NONE)))

    @Before fun setUp() {
        assumeTrue("git http-backend is not available in this environment", ClientEnv.available)
        fx = GitHttpFixture()
        work = GitTestSupport.tempDir("projects")
    }
    @After fun tearDown() { if (::fx.isInitialized) fx.close() }

    private fun cloneTo(name: String, dir: String = "p"): File {
        val dest = File(work, dir)
        runBlocking { git.clone(fx.url(name), dest.absolutePath).toList() }
        return dest
    }

    private fun ws(dir: File) = PrivateProjectWorkspace("p", dir)

    @Test fun cloneEditCommitPushPullDivergeResolvePushAgain() = runBlocking<Unit> {
        seed(fx, "app.git")
        val dir = cloneTo("app.git")
        val w = ws(dir)
        assertTrue(git.status(dir.path).isClean)
        assertEquals("main", git.status(dir.path).branch)
        assertTrue("the clone brings its history", git.log(dir.path).isNotEmpty())

        // --- edit through the workspace, commit, push
        val before = w.read("f1.txt")
        assertTrue(w.write("f1.txt", "mine line 1\ncontent 1\n".toByteArray(), expectedRevision = before.revision) is WsWrite.Saved)
        w.write("NEW.md", "# notes\n".toByteArray(), createOnly = true)
        var st = git.status(dir.path)
        assertEquals(Change.MODIFIED, st.files.single { it.path == "f1.txt" }.unstaged)
        assertEquals(Change.UNTRACKED, st.files.single { it.path == "NEW.md" }.unstaged)
        git.stage(dir.path, listOf("f1.txt", "NEW.md"))
        st = git.status(dir.path)
        assertEquals(Change.MODIFIED, st.files.single { it.path == "f1.txt" }.staged)
        assertEquals(Change.ADDED, st.files.single { it.path == "NEW.md" }.staged)
        val c1 = git.commit(dir.path, "phone: first edit", me)
        assertEquals(1, git.status(dir.path).ahead)
        git.push(dir.path)
        assertEquals(c1, rev(fx.bare("app.git"), "refs/heads/main"))
        assertEquals(0, git.status(dir.path).ahead)
        assertEquals("main", git.status(dir.path).upstream?.substringAfter('/'))

        // --- someone else changes the SAME line; we also commit locally -> diverged
        serverCommit(fx, "app.git", "f2.txt", "theirs line 1\n" + "content 2\n".repeat(20))
        w.write("f2.txt", "mine line 1\n${"content 2\n".repeat(20)}".toByteArray())
        git.stage(dir.path, listOf("f2.txt"))
        git.commit(dir.path, "phone: second edit", me)
        val res = git.pull(dir.path, identity = me)
        assertTrue("expected conflicts, got $res", res is PullResult.Conflicts)
        assertEquals(listOf("f2.txt"), (res as PullResult.Conflicts).paths)

        // --- the conflict is on disk: a brand-new facade (process death) finds it again
        val reborn = ProjectGit(GitClient(JvmFileSystem(), GitTransports(CredentialProvider.NONE)))
        val op = reborn.operation(dir.path)!!
        assertEquals(OperationKind.MERGE, op.kind)
        assertEquals(listOf("f2.txt"), op.unresolved)
        assertTrue(reborn.status(dir.path).operation != null)
        val snap = reborn.conflicts(dir.path)!!
        val view = snap.files.single()
        assertEquals("f2.txt", view.file.path)
        assertEquals(1, view.regions.size)
        assertTrue(view.regions[0].oursText.startsWith("mine line 1"))
        assertTrue(view.regions[0].theirsText.startsWith("theirs line 1"))
        assertNotNull(view.regions[0].baseText)
        // continuing before resolving is refused, writing nothing
        try { reborn.continueOperation(dir.path, identity = me); fail("must refuse") } catch (e: GitException) { assertEquals(GitErrorKind.INVALID_ARGUMENT, e.kind) }

        // --- resolve (take both, ours first) via the facade, continue, push
        reborn.resolveRegions(dir.path, "f2.txt", mapOf(0 to ResolveChoice.BOTH))
        val merged = reborn.continueOperation(dir.path, identity = me)
        assertNull(reborn.operation(dir.path))
        reborn.push(dir.path)
        assertEquals(merged, rev(fx.bare("app.git"), "refs/heads/main"))

        // --- git CLI oracle
        GitTestSupport.git(dir, "fsck", "--full", "--strict")
        assertEquals("", GitTestSupport.git(dir, "status", "--porcelain").trim())
        val f2 = File(dir, "f2.txt").readText()
        assertTrue(f2.startsWith("mine line 1\ntheirs line 1\n")) // BOTH, ours first
        assertFalse(f2.contains("<<<<<<<"))
        val parents = GitTestSupport.git(fx.bare("app.git"), "rev-list", "--parents", "-n1", "main").trim().split(' ')
        assertEquals("merge commit has two parents", 3, parents.size)
        assertEquals("phone: first edit", GitTestSupport.git(fx.bare("app.git"), "log", "--format=%s", "-n1", c1).trim())
        // and the server's content equals what the phone resolved
        assertEquals(f2, GitTestSupport.git(fx.bare("app.git"), "show", "main:f2.txt"))
    }

    @Test fun abortRestoresTheWorkTreeAndSurvivesRestart() = runBlocking<Unit> {
        seed(fx, "a.git")
        val dir = cloneTo("a.git")
        val w = ws(dir)
        serverCommit(fx, "a.git", "f1.txt", "THEIRS\n")
        w.write("f1.txt", "MINE\n".toByteArray())
        git.stage(dir.path, listOf("f1.txt")); git.commit(dir.path, "mine", me)
        assertTrue(git.pull(dir.path, identity = me) is PullResult.Conflicts)
        // abort with a fresh facade
        val reborn = ProjectGit(GitClient(JvmFileSystem(), GitTransports(CredentialProvider.NONE)))
        reborn.abortOperation(dir.path)
        assertNull(reborn.operation(dir.path))
        assertEquals("MINE\n", File(dir, "f1.txt").readText())
        assertEquals("", GitTestSupport.git(dir, "status", "--porcelain").trim())
    }

    @Test fun cleanDivergenceMergesWithoutConflict() = runBlocking<Unit> {
        seed(fx, "c.git")
        val dir = cloneTo("c.git")
        serverCommit(fx, "c.git", "server.txt", "server\n")
        ws(dir).write("local.txt", "local\n".toByteArray())
        git.stage(dir.path, listOf("local.txt")); git.commit(dir.path, "local", me)
        val r = git.pull(dir.path, identity = me)
        assertTrue("got $r", r is PullResult.Merged)
        assertEquals(0, git.status(dir.path).behind)
        git.push(dir.path)
        assertEquals(rev(dir, "HEAD"), rev(fx.bare("c.git"), "refs/heads/main"))
        GitTestSupport.git(dir, "fsck", "--full", "--strict")
    }

    @Test fun fastForwardPullAndLocalChangesAreProtected() = runBlocking<Unit> {
        seed(fx, "ff.git")
        val dir = cloneTo("ff.git")
        serverCommit(fx, "ff.git", "f1.txt", "server edit\n")
        ws(dir).write("f1.txt", "uncommitted local edit\n".toByteArray())
        try { git.pull(dir.path, identity = me); fail("must refuse to overwrite local work") } catch (e: dev.fonebrew.domain.gitcore.client.GitClientException) {
            assertTrue(e.failure is dev.fonebrew.domain.gitcore.client.GitFailure.LocalChanges)
        }
        assertEquals("uncommitted local edit\n", File(dir, "f1.txt").readText())
        // What would be dropped can be read first, and what is put up for a commit is told apart from what came after it.
        val lost = (git.changeOf(dir.path, "f1.txt", staged = false) as SeenChange.Lines).change
        assertEquals("uncommitted local edit\n", lost.newText); assertTrue(lost.oldText.isNotEmpty())
        git.stage(dir.path, listOf("f1.txt"))
        ws(dir).write("f1.txt", "and another\n".toByteArray())
        assertEquals("uncommitted local edit\n", (git.changeOf(dir.path, "f1.txt", staged = true) as SeenChange.Lines).change.newText)
        assertEquals("uncommitted local edit\n", (git.changeOf(dir.path, "f1.txt", staged = false) as SeenChange.Lines).change.oldText)
        ws(dir).write("new.txt", "mine\n".toByteArray())
        assertEquals("", (git.changeOf(dir.path, "new.txt", staged = false) as SeenChange.Lines).change.oldText)
        File(dir, "new.txt").delete(); git.unstage(dir.path, listOf("f1.txt"))
        git.discard(dir.path, listOf("f1.txt"))
        assertTrue(git.pull(dir.path, identity = me) is PullResult.FastForwarded)
        assertEquals("server edit\n", File(dir, "f1.txt").readText())
    }

    @Test fun whatTheHostHasAlreadyIsNoLongerCountedAsToPush() = runBlocking<Unit> {
        val seeded = seed(fx, "same.git")
        val dir = cloneTo("same.git")
        for (n in 1..2) { ws(dir).write("n$n.txt", "$n\n".toByteArray()); git.stage(dir.path, listOf("n$n.txt")); git.commit(dir.path, "work $n", me) }
        // The commits get there another way, so nothing here has heard of it.
        GitTestSupport.git(dir, "push", "-q", fx.bare("same.git").absolutePath, "main")
        assertEquals(2, git.status(dir.path).ahead)
        git.push(dir.path)
        assertEquals(0, git.status(dir.path).ahead)
        assertEquals(rev(fx.bare("same.git"), "refs/heads/main"), rev(dir, "refs/remotes/origin/main"))
        assertTrue("a second push has nothing to move", git.push(dir.path).allOk && seeded.isDirectory)
    }

    @Test fun aClashSettledByHandIsKeptAsItIs() = runBlocking<Unit> {
        seed(fx, "hand.git")
        val dir = cloneTo("hand.git")
        serverCommit(fx, "hand.git", "f1.txt", "THEIRS\n")
        ws(dir).write("f1.txt", "MINE\n".toByteArray())
        git.stage(dir.path, listOf("f1.txt")); git.commit(dir.path, "mine", me)
        assertTrue(git.pull(dir.path, identity = me) is PullResult.Conflicts)
        try { git.keepAsItIs(dir.path, "f1.txt"); fail("it still clashes") } catch (_: dev.fonebrew.domain.gitcore.merge.SessionException) {}
        File(dir, "f1.txt").writeText("both of us\n")
        val seen = git.conflicts(dir.path)!!.files.single()
        assertTrue(seen.regions.isEmpty() && seen.file.resolution == dev.fonebrew.domain.gitcore.merge.FileResolution.READY)
        git.keepAsItIs(dir.path, "f1.txt")
        git.continueOperation(dir.path, identity = me)
        assertEquals("both of us\n", GitTestSupport.git(dir, "show", "HEAD:f1.txt"))
    }

    @Test fun branchesCreateCheckoutAndPushNewBranchSetsUpstream() = runBlocking<Unit> {
        seed(fx, "b.git")
        val dir = cloneTo("b.git")
        git.createBranch(dir.path, "topic")
        ws(dir).write("t.txt", "t\n".toByteArray())
        git.stage(dir.path, listOf("t.txt")); git.commit(dir.path, "topic work", me)
        git.push(dir.path)
        assertEquals(rev(dir, "HEAD"), rev(fx.bare("b.git"), "refs/heads/topic"))
        val b = git.branches(dir.path)
        assertEquals("topic", b.current)
        assertTrue(b.local.containsAll(listOf("main", "topic")) && "origin/feature" in b.remote)
        assertEquals("origin", GitTestSupport.git(dir, "config", "branch.topic.remote").trim())
        git.checkout(dir.path, "main")
        assertFalse(File(dir, "t.txt").exists())
    }

    @Test fun aProjectStartedHereCanBeGivenAPlaceAndPushedThere() = runBlocking<Unit> {
        fx.createBare("new.git")
        val dir = File(work, "local").apply { mkdirs() }
        File(dir, "README.md").writeText("# New\n")
        git.initWithCommit(dir.path, "Start", me)
        try { git.firstPush(dir.path, fx.url("not-there.git")); fail("nothing is there") } catch (_: Exception) { }
        assertEquals("a wrong address isn't kept", "", GitTestSupport.git(dir, "remote").trim())
        git.firstPush(dir.path, fx.url("new.git"))
        assertEquals(rev(dir, "HEAD"), rev(File(fx.root, "new.git"), "main"))
        assertEquals("origin/main", git.status(dir.path).upstream)
        assertEquals(fx.url("new.git"), GitTestSupport.git(dir, "remote", "get-url", "origin").trim())
    }

    @Test fun recursivePinnedSubmoduleIsCheckedOutAtThePinNotTheTip() = runBlocking<Unit> {
        // sub repo with two commits; the parent pins the FIRST one
        val subSeed = seed(fx, "sub.git", commits = 2, tags = false)
        val pinned = rev(subSeed, "HEAD~1")
        val parentBare = fx.createBare("parent.git")
        val p = GitTestSupport.tempDir("parentseed")
        GitTestSupport.git(p, "init", "-q", "-b", "main")
        GitTestSupport.write(File(p, "README"), "parent\n")
        GitTestSupport.write(File(p, ".gitmodules"), "[submodule \"libs/sub\"]\n\tpath = libs/sub\n\turl = ${fx.url("sub.git")}\n")
        GitTestSupport.git(p, "add", "-A")
        GitTestSupport.git(p, "update-index", "--add", "--cacheinfo", "160000,$pinned,libs/sub")
        GitTestSupport.git(p, "commit", "-q", "-m", "parent with submodule")
        GitTestSupport.git(p, "push", "-q", parentBare.absolutePath, "main")
        // move the sub tip past the pin
        serverCommit(fx, "sub.git", "later.txt", "after the pin\n")

        val dir = cloneTo("parent.git")
        val sub = File(dir, "libs/sub")
        assertTrue(File(sub, ".git").isDirectory)
        assertEquals(pinned, rev(sub, "HEAD"))
        assertFalse("tip-only file must not appear at the pin", File(sub, "later.txt").exists())
        assertEquals("content 1\n".repeat(20), File(sub, "f1.txt").readText())
        GitTestSupport.git(sub, "fsck", "--full", "--strict")
        // the parent is clean (submodule at its pin) as seen by our engine
        assertTrue(git.status(dir.path).isClean)
        // re-running update is idempotent
        git.updateSubmodules(dir.path, fx.url("parent.git")).toList()
        assertEquals(pinned, rev(sub, "HEAD"))
        assertEquals(listOf(InnerProject("libs/sub", atItsVersion = true, edited = false)), git.status(dir.path).inner)

        // the parent asks for a newer one: a pull alone leaves the old files, and following brings them
        val tip = rev(subSeed, "HEAD")
        GitTestSupport.git(p, "update-index", "--cacheinfo", "160000,$tip,libs/sub"); GitTestSupport.git(p, "commit", "-q", "-m", "newer"); GitTestSupport.git(p, "push", "-q", parentBare.absolutePath, "main")
        git.pull(dir.path, identity = me)
        assertFalse(git.status(dir.path).inner.single().atItsVersion)
        assertEquals(emptyMap<String, String>(), git.innerFollow(dir.path))
        assertEquals(tip, rev(sub, "HEAD")); assertTrue(git.status(dir.path).inner.single().atItsVersion)

        // what somebody changed in there is said, and never moved over
        File(sub, "f1.txt").writeText("mine\n")
        assertTrue(git.status(dir.path).inner.single().edited)
        assertTrue(OnlyHere.short(git.status(dir.path))!!.contains("changes in libs/sub"))
        GitTestSupport.git(p, "update-index", "--cacheinfo", "160000,$pinned,libs/sub"); GitTestSupport.git(p, "commit", "-q", "-m", "older again"); GitTestSupport.git(p, "push", "-q", parentBare.absolutePath, "main")
        git.pull(dir.path, identity = me)
        assertEquals(setOf("libs/sub"), git.innerFollow(dir.path).keys)
        assertEquals("mine\n", File(sub, "f1.txt").readText()); assertEquals(tip, rev(sub, "HEAD"))
        // the same for commits that are nowhere else
        GitTestSupport.git(sub, "commit", "-q", "-am", "own")
        val own = rev(sub, "HEAD")
        assertEquals(setOf("libs/sub"), git.innerFollow(dir.path).keys)
        assertEquals(own, rev(sub, "HEAD")); assertTrue(git.status(dir.path).inner.single().edited)
    }

    @Test fun aBranchWithAProjectInsideCanBeLeftAndOpenedAgain() = runBlocking<Unit> {
        val subSeed = seed(fx, "sub.git", commits = 2, tags = false)
        val bare = fx.createBare("parent.git"); val p = GitTestSupport.tempDir("parentseed")
        fun pin(at: String, says: String) { GitTestSupport.git(p, "update-index", "--add", "--cacheinfo", "160000,$at,lib"); GitTestSupport.git(p, "commit", "-q", "-m", says) }
        GitTestSupport.git(p, "init", "-q", "-b", "main")
        GitTestSupport.write(File(p, "README"), "parent\n"); GitTestSupport.git(p, "add", "-A"); GitTestSupport.git(p, "commit", "-q", "-m", "one")
        GitTestSupport.git(p, "checkout", "-q", "-b", "feature")
        GitTestSupport.write(File(p, ".gitmodules"), "[submodule \"lib\"]\n\tpath = lib\n\turl = ${fx.url("sub.git")}\n"); GitTestSupport.git(p, "add", "-A")
        pin(rev(subSeed, "HEAD~1"), "with a library")
        GitTestSupport.git(p, "push", "-q", bare.absolutePath, "main", "feature")
        val dir = cloneTo("parent.git")
        git.openRemote(dir.path, "origin/feature"); assertEquals(emptyMap<String, String>(), git.innerFollow(dir.path))
        assertTrue(File(dir, "lib/f1.txt").exists())

        git.checkout(dir.path, "main")
        val left = git.status(dir.path)
        assertEquals("nothing here waits to be committed", emptyList<FileState>(), left.files); assertEquals(listOf(InnerProject("lib", atItsVersion = true, edited = false)), left.inner)
        git.stage(dir.path, listOf("lib")); assertEquals("its files never become this project's", "", GitTestSupport.git(dir, "ls-files", "lib").trim())
        git.checkout(dir.path, "feature"); assertTrue(git.status(dir.path).inner.single().atItsVersion)
        git.checkout(dir.path, "main")
        assertTrue(git.bringIn(dir.path, "feature", null, me) !is PullResult.Conflicts)
        assertTrue(git.status(dir.path).let { it.isClean && it.inner.single().atItsVersion })

        // both sides move it: which one holds is a choice like any other
        val tip = rev(subSeed, "HEAD"); val older = rev(subSeed, "HEAD~1")
        GitTestSupport.git(subSeed, "checkout", "-q", "-b", "side", older); GitTestSupport.write(File(subSeed, "side.txt"), "s\n"); GitTestSupport.git(subSeed, "add", "-A"); GitTestSupport.git(subSeed, "commit", "-q", "-m", "side")
        GitTestSupport.git(subSeed, "push", "-q", fx.bare("sub.git").absolutePath, "side")
        val side = rev(subSeed, "side")
        fun move(to: String) { GitTestSupport.git(dir, "update-index", "--cacheinfo", "160000,$to,lib"); GitTestSupport.git(dir, "commit", "-q", "-m", "moved") }
        git.createBranch(dir.path, "other"); move(side); git.checkout(dir.path, "main"); move(tip)
        assertTrue(git.bringIn(dir.path, "other", null, me) is PullResult.Conflicts)
        git.resolveFile(dir.path, "lib", ResolveChoice.THEIRS)
        git.continueOperation(dir.path, identity = me)
        assertTrue(GitTestSupport.git(dir, "ls-tree", "HEAD", "lib").contains(side))
        assertEquals(emptyMap<String, String>(), git.innerFollow(dir.path)); assertTrue(File(dir, "lib/side.txt").exists())
    }

    @Test fun aProjectInsideThatCannotBeReachedDoesNotTakeTheRestAway() = runBlocking<Unit> {
        val bare = fx.createBare("parent.git"); val p = GitTestSupport.tempDir("parentseed")
        GitTestSupport.git(p, "init", "-q", "-b", "main")
        GitTestSupport.write(File(p, "own.txt"), "mine\n")
        GitTestSupport.write(File(p, ".gitmodules"), "[submodule \"libs/gone\"]\n\tpath = libs/gone\n\turl = ${fx.url("nowhere.git")}\n")
        GitTestSupport.git(p, "add", "-A")
        GitTestSupport.git(p, "update-index", "--add", "--cacheinfo", "160000,${"1".repeat(40)},libs/gone")
        GitTestSupport.git(p, "commit", "-q", "-m", "with a part nobody can reach")
        GitTestSupport.git(p, "push", "-q", bare.absolutePath, "main")
        val dir = File(work, "p")
        val said = git.clone(fx.url("parent.git"), dir.path).toList()
        assertTrue(said.toString(), said.any { it is ProjectEvent.PartMissing } && said.last() == ProjectEvent.Done)
        assertEquals("mine\n", File(dir, "own.txt").readText())
        assertEquals("nothing looks deleted", "", GitTestSupport.git(dir, "status", "--porcelain").trim())
        assertTrue(git.status(dir.path).isClean)
        assertEquals(listOf(InnerProject("libs/gone", atItsVersion = false, edited = false)), git.status(dir.path).inner)
        assertEquals(setOf("libs/gone"), git.innerFollow(dir.path).keys); assertTrue("its empty folder stays", File(dir, "libs/gone").isDirectory)
    }

    @Test fun relativeSubmoduleUrlsResolveAgainstTheParent() {
        assertEquals("https://h.test/o/sub", ProjectGit.resolveSubmoduleUrl("../sub.git".removeSuffix(".git"), "https://h.test/o/parent.git"))
        assertEquals("https://h.test/o/x/y", ProjectGit.resolveSubmoduleUrl("./x/y", "https://h.test/o"))
        assertEquals("https://h.test/z", ProjectGit.resolveSubmoduleUrl("../../z", "https://h.test/o/parent"))
        assertEquals("https://other.test/s.git", ProjectGit.resolveSubmoduleUrl("https://other.test/s.git", null))
        assertEquals("git@h.test:o/sub", ProjectGit.resolveSubmoduleUrl("../sub", "git@h.test:o/parent.git"))
        assertEquals("git@h.test:other/sub", ProjectGit.resolveSubmoduleUrl("../../other/sub", "git@h.test:o/parent.git"))
    }

    @Test fun aClashInAFileThatIsAlsoIgnoredCanBeSettled() = runBlocking<Unit> {
        seed(fx, "ign.git")
        val dir = cloneTo("ign.git")
        serverCommit(fx, "ign.git", ".gitignore", "*.txt\n")
        assertTrue(git.pull(dir.path, identity = me) is PullResult.FastForwarded)
        // Followed since before the rule, on both sides. Their side has it forced past the rule here.
        val other = cloneTo("ign.git", "other")
        for ((d, text) in listOf(other to "THEIRS\n", dir to "MINE\n")) { File(d, "f1.txt").writeText(text); git.stage(d.path, listOf("f1.txt")); git.commit(d.path, text.trim(), me) }
        git.push(other.path)
        assertTrue(git.pull(dir.path, identity = me) is PullResult.Conflicts)
        git.resolveFile(dir.path, "f1.txt", ResolveChoice.BOTH)
        git.continueOperation(dir.path, identity = me)
        assertEquals("MINE\nTHEIRS\n", GitTestSupport.git(dir, "show", "HEAD:f1.txt"))

        // The same when one side is taken whole
        File(other, "f2.txt").writeText("theirs\n"); git.stage(other.path, listOf("f2.txt")); git.commit(other.path, "t2", me); git.push(other.path)
        File(dir, "f2.txt").writeText("mine\n"); git.stage(dir.path, listOf("f2.txt")); git.commit(dir.path, "m2", me)
        assertTrue(git.pull(dir.path, identity = me) is PullResult.Conflicts)
        File(dir, "f2.txt").writeText("by hand\n"); git.keepAsItIs(dir.path, "f2.txt")
        git.continueOperation(dir.path, identity = me)
        assertEquals("by hand\n", GitTestSupport.git(dir, "show", "HEAD:f2.txt"))
        File(dir, "new.txt").writeText("not followed\n")
        assertEquals("a new one is still left out", listOf("new.txt"), git.stage(dir.path, listOf("new.txt")))
    }

    @Test fun aBranchThatBecameAFolderOnTheHostAndBackIsStillFetched() = runBlocking<Unit> {
        seed(fx, "df.git")
        val dir = cloneTo("df.git"); val bare = fx.bare("df.git")
        fun remote() = GitTestSupport.git(dir, "for-each-ref", "--format=%(refname)", "refs/remotes").lines().filter { it.isNotBlank() && !it.endsWith("/HEAD") }
        assertEquals(listOf("refs/remotes/origin/feature", "refs/remotes/origin/main"), remote())
        // What is only here: a branch, a tag and another remote's branch, all of names the server doesn't have.
        val head = rev(dir, "HEAD")
        for (r in listOf("refs/heads/feature", "refs/heads/mine", "refs/tags/mine", "refs/remotes/second/gone", "refs/remotes/origin/two/gone")) GitTestSupport.git(dir, "update-ref", r, head)
        // Git itself no longer lets one remote's name lie inside another's, but a project may have it from before.
        GitTestSupport.git(dir, "config", "remote.origin/two.url", "https://two.test/x.git")
        GitTestSupport.git(dir, "config", "remote.origin/two.fetch", "+refs/heads/*:refs/remotes/origin/two/*")
        val kept = { GitTestSupport.git(dir, "for-each-ref", "--format=%(refname) %(objectname)", "refs/heads", "refs/tags", "refs/remotes/second", "refs/remotes/origin/two") }
        val before = kept()

        val tip = rev(bare, "feature")
        GitTestSupport.git(bare, "update-ref", "-d", "refs/heads/feature"); GitTestSupport.git(bare, "update-ref", "refs/heads/feature/x", tip)
        git.fetch(dir.path)
        assertEquals(listOf("refs/remotes/origin/feature/x", "refs/remotes/origin/main"), remote() - listOf("refs/remotes/second/gone", "refs/remotes/origin/two/gone"))
        assertTrue(git.pull(dir.path, identity = me) is PullResult.UpToDate)

        // and back, with everything in packed-refs
        GitTestSupport.git(dir, "pack-refs", "--all")
        GitTestSupport.git(bare, "update-ref", "-d", "refs/heads/feature/x"); GitTestSupport.git(bare, "update-ref", "refs/heads/feature", tip)
        git.fetch(dir.path)
        assertEquals(listOf("refs/remotes/origin/feature", "refs/remotes/origin/main"), remote() - listOf("refs/remotes/second/gone", "refs/remotes/origin/two/gone"))
        assertEquals("nothing else is touched", before, kept())
        GitTestSupport.git(dir, "fsck", "--full")
    }

    @Test fun aPushToWhereABranchBecameAFolderIsTakenAsPushed() = runBlocking<Unit> {
        seed(fx, "pd.git")
        val dir = cloneTo("pd.git"); val bare = fx.bare("pd.git")
        GitTestSupport.git(bare, "update-ref", "-d", "refs/heads/feature")
        git.createBranch(dir.path, "feature/mine")
        assertTrue(git.push(dir.path).allOk)
        assertEquals(rev(dir, "HEAD"), rev(bare, "feature/mine"))
        assertEquals("origin/feature/mine", git.status(dir.path).upstream)
    }

    @Test fun aFetchThatFailsOrSeesNoBranchesForgetsNothing() = runBlocking<Unit> {
        seed(fx, "keep.git")
        val dir = cloneTo("keep.git"); val bare = fx.bare("keep.git")
        val before = GitTestSupport.git(dir, "for-each-ref")
        val away = File(bare.parentFile, "away.git")
        assertTrue(bare.renameTo(away))
        assertTrue(runCatching { git.fetch(dir.path) }.isFailure)
        assertTrue(away.renameTo(bare))
        for (b in listOf("main", "feature")) GitTestSupport.git(bare, "update-ref", "-d", "refs/heads/$b")
        runCatching { git.fetch(dir.path) }
        assertEquals(before, GitTestSupport.git(dir, "for-each-ref"))
    }

    /** A project with another inside it, at `libs/lib`, whose two sides clash in `own.txt` after theirs moved the inner one on. */
    private suspend fun withInner(name: String): Triple<File, String, String> {
        val subSeed = seed(fx, "$name-sub.git", commits = 2, tags = false)
        val bare = fx.createBare("$name.git"); val p = GitTestSupport.tempDir("parentseed")
        val old = rev(subSeed, "HEAD~1"); val new = rev(subSeed, "HEAD")
        GitTestSupport.git(p, "init", "-q", "-b", "main")
        GitTestSupport.write(File(p, "own.txt"), "one\n")
        GitTestSupport.write(File(p, ".gitmodules"), "[submodule \"libs/lib\"]\n\tpath = libs/lib\n\turl = ${fx.url("$name-sub.git")}\n")
        GitTestSupport.git(p, "add", "-A"); GitTestSupport.git(p, "update-index", "--add", "--cacheinfo", "160000,$old,libs/lib")
        GitTestSupport.git(p, "commit", "-q", "-m", "start"); GitTestSupport.git(p, "push", "-q", bare.absolutePath, "main")
        val dir = cloneTo("$name.git", name)
        GitTestSupport.write(File(p, "own.txt"), "theirs\n"); GitTestSupport.git(p, "add", "own.txt")
        GitTestSupport.git(p, "update-index", "--cacheinfo", "160000,$new,libs/lib"); GitTestSupport.git(p, "commit", "-q", "-m", "moved"); GitTestSupport.git(p, "push", "-q", bare.absolutePath, "main")
        File(dir, "own.txt").writeText("mine\n"); git.stage(dir.path, listOf("own.txt")); git.commit(dir.path, "mine", me)
        return Triple(dir, old, new)
    }

    @Test fun goingBackWorksWhenTheirsMovedAProjectInside() = runBlocking<Unit> {
        val (dir, old, new) = withInner("back")
        fun pin() = GitTestSupport.git(dir, "ls-files", "-s", "libs/lib").split(' ')[1]
        assertEquals(PullResult.Conflicts(listOf("own.txt")), git.pull(dir.path, identity = me)); assertEquals(new, pin())
        git.abortOperation(dir.path)
        assertEquals(old, pin()); assertEquals("mine\n", File(dir, "own.txt").readText())
        assertEquals("the inner project is as it was", old, rev(File(dir, "libs/lib"), "HEAD")); assertTrue(File(dir, "libs/lib/f1.txt").exists())
        assertTrue(git.status(dir.path).let { it.isClean && it.operation == null })

        // Something else in the place of its folder is somebody's, and still stops it.
        git.pull(dir.path, identity = me)
        File(dir, "libs/lib").deleteRecursively(); File(dir, "libs/lib").writeText("a file\n")
        try { git.abortOperation(dir.path); fail("it would be lost") } catch (e: GitException) { assertEquals(listOf("libs/lib"), e.paths) }
    }

    @Test fun halfAProjectInsideIsClearedAndNothingElse() = runBlocking<Unit> {
        val (dir, _, _) = withInner("half")
        assertFalse("nothing is left over", git.clearHalfMade(dir.path))
        fun folder(at: String) = File(dir, at).also { File(it, ".git").mkdirs(); File(it, "f").writeText("x") }
        val gone = listOf(folder("libs/lib.fonebrew-clone-1f2e"), folder("libs/lib.fonebrew-clone-9"))
        val outside = File(work, "outside").also { it.mkdirs(); File(it, "keep").writeText("x"); File(it, "lib.fonebrew-clone-3").mkdirs() }
        val stay = listOf(folder("lib.fonebrew-clone-1f2e"), folder("libs/other.fonebrew-clone-1f"), folder("libs/lib.fonebrew-clone-mine"), folder("libs/lib.fonebrew-clone-"), File(dir, "libs/lib.fonebrew-clone-5").also { it.writeText("a file") })
        java.nio.file.Files.createSymbolicLink(File(gone[0], "way-out").toPath(), outside.toPath())
        val link = java.nio.file.Files.createSymbolicLink(File(dir, "libs/lib.fonebrew-clone-4").toPath(), outside.toPath())
        assertTrue(git.clearHalfMade(dir.path))
        assertTrue(gone.none { it.exists() }); assertTrue(stay.all { it.exists() }); assertTrue(java.nio.file.Files.isSymbolicLink(link))
        assertTrue(File(outside, "keep").exists() && File(dir, "libs/lib/f1.txt").exists())
        // Behind a link nothing is looked for.
        java.nio.file.Files.delete(link); File(dir, "libs").deleteRecursively(); java.nio.file.Files.createSymbolicLink(File(dir, "libs").toPath(), outside.toPath())
        assertFalse(git.clearHalfMade(dir.path)); assertTrue(File(outside, "lib.fonebrew-clone-3").exists())
    }

    @Test fun aFirstPushToWhereSomethingIsAlreadySaysWhatToDo() = runBlocking<Unit> {
        val there = seed(fx, "readme.git", commits = 1, tags = false)
        val dir = File(work, "local").apply { mkdirs() }
        File(dir, "README.md").writeText("# New\n"); git.initWithCommit(dir.path, "Start", me)
        try { git.firstPush(dir.path, fx.url("readme.git")); fail("it isn't empty") } catch (e: Exception) {
            assertEquals("That repository isn't empty, so nothing was pushed. Make an empty one for this project, or clone that one and put these files in it.", dev.fonebrew.domain.net.ProjectTrouble.of(e))
        }
        assertEquals("the address isn't kept", "", GitTestSupport.git(dir, "remote").trim())
        assertEquals(rev(there, "HEAD"), rev(fx.bare("readme.git"), "main"))
    }
}
