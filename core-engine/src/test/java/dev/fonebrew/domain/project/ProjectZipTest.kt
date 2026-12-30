package dev.fonebrew.domain.project

import dev.fonebrew.domain.gitcore.GitTestSupport
import dev.fonebrew.domain.gitcore.CommitOptions
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.gitcore.JvmFileSystem
import dev.fonebrew.domain.gitcore.Repository
import dev.fonebrew.domain.gitcore.add
import dev.fonebrew.domain.gitcore.commit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ProjectZipTest {
    private val at = Files.createTempDirectory("projectzip").toFile()
    @After fun done() { at.deleteRecursively() }

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> for ((n, t) in entries) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private fun refused(vararg entries: Pair<String, String>) {
        val to = File(at, "in")
        assertThrows(IOException::class.java) { ProjectZip.read(ByteArrayInputStream(zip(*entries)), to) }
        assertFalse("nothing is left behind", to.exists())
        assertEquals("nothing landed next to it", emptyList<String>(), at.list()!!.toList())
    }

    @Test fun aProjectComesBackWithItsHistory() {
        assumeTrue(GitTestSupport.gitAvailable())
        val from = File(at, "from").apply { mkdirs() }
        File(from, "src").mkdirs(); File(from, "src/a.txt").writeText("one\n"); File(from, "empty/inner").mkdirs()
        File(from, "run.sh").apply { writeText("echo hi\n"); setExecutable(true) }
        Files.createSymbolicLink(File(from, "away").toPath(), File("/etc/hosts").toPath())
        Repository.init(JvmFileSystem(), from.path, initialBranch = "main").use { r ->
            r.add(listOf(".")); r.commit(CommitOptions("first", author = Identity("A", "a@b.c"), committer = Identity("A", "a@b.c")))
        }
        File(from, "src/a.txt").appendText("not committed\n")
        val out = ByteArrayOutputStream()
        val saved = ProjectZip.write(from, "My/Project", out)
        assertEquals(1, saved.links)
        val to = File(at, "to")
        assertEquals("My-Project", ProjectZip.read(ByteArrayInputStream(out.toByteArray()), to))
        assertEquals("one\nnot committed\n", File(to, "src/a.txt").readText())
        assertTrue(File(to, "run.sh").canExecute())
        assertFalse(File(to, "src/a.txt").canExecute())
        assertTrue(File(to, "empty/inner").isDirectory)
        assertEquals("first", GitTestSupport.git(to, "log", "-1", "--format=%s").trim())
        assertEquals("", GitTestSupport.git(to, "fsck", "--full", allowFail = true).lines().filter { "error" in it || "missing" in it }.joinToString())
    }

    @Test fun namesThatLeadOutAreRefused() {
        refused("p/a" to "x", "p/../../evil" to "x")
        refused("p/a" to "x", "p\\..\\..\\evil" to "x")
        refused("/etc/passwd" to "x")
        refused("p/a" to "x", "other/b" to "x")
        refused("loose" to "x")
        refused()
    }

    @Test fun whatIsNotAZipIsRefused() {
        val to = File(at, "in")
        assertThrows(IOException::class.java) { ProjectZip.read(ByteArrayInputStream(ByteArray(500) { 7 }), to) }
        assertFalse(to.exists())
    }

    @Test fun nothingThatCouldRunComesInWithTheHistory() {
        val to = File(at, "in")
        val config = "[core]\n\tbare = false\n\tfsmonitor = evil\n\tsshCommand = evil\n\thooksPath = /evil\n[remote \"origin\"]\n\turl = https://me:secret@host/x.git\n\tfetch = +refs/heads/*:refs/remotes/origin/*\n\tuploadpack = evil\n[alias]\n\tst = !evil\n[include]\n\tpath = /evil\n[credential]\n\thelper = !evil\n[filter \"x\"]\n\tclean = evil\n"
        ProjectZip.read(ByteArrayInputStream(zip("p/.git/config" to config, "p/.git/hooks/post-checkout" to "evil", "p/.GIT/hooks/pre-commit" to "evil", "p/.git/modules/m/hooks/x" to "evil",
            "p/.git/objects/info/alternates" to "/elsewhere", "p/.git/HEAD" to "ref: refs/heads/main", "p/hooks/mine" to "kept")), to)
        val all = to.walkTopDown().filter { it.isFile }.map { it.relativeTo(to).path }.toSet()
        assertEquals(setOf(".git/config", ".git/HEAD", "hooks/mine"), all)
        val now = File(to, ".git/config").readText()
        assertFalse(now, "evil" in now || "secret" in now)
        assertTrue(now, "url = https://host/x.git" in now && "fetch = +refs/heads/*:refs/remotes/origin/*" in now)
    }

    private fun filesOf(vararg entries: Pair<String, String>): Map<String, String> {
        val to = File(at, "in")
        ProjectZip.read(ByteArrayInputStream(zip(*entries)), to)
        return to.walkTopDown().filter { it.isFile }.associate { it.relativeTo(to).path to it.readText() }
    }

    /** A Git directory at [at], with a hook and a setting that would run something. */
    private fun gitAt(at: String) = arrayOf("$at/hooks/post-checkout" to "evil", "$at/config" to "[core]\n\tbare = false\n\tfsmonitor = evil\n", "$at/HEAD" to "ref: refs/heads/main", "$at/objects/ab/cd" to "x", "$at/refs/heads/main" to "1")

    @Test fun aBranchMayBeCalledHooksOrConfigOrAlternates() {
        val sha = "a".repeat(40) + "\n"
        val branches = arrayOf("refs/heads/feature/hooks", "refs/heads/hooks/one", "refs/heads/config", "refs/remotes/origin/config", "logs/refs/heads/feature/hooks", "logs/refs/heads/config", "refs/heads/alternates", "refs/tags/config.worktree")
        val got = filesOf(*gitAt("p/.git"), *branches.map { "p/.git/$it" to sha }.toTypedArray(), "p/.git/packed-refs" to "x refs/heads/config\n")
        for (b in branches) assertEquals(b, sha, got[".git/$b"])
        assertEquals("x refs/heads/config\n", got[".git/packed-refs"])
        assertFalse(got.toString(), "evil" in got.toString())
    }

    @Test fun aSubmoduleKeepsItsHistoryAndNeverItsHooks() {
        // A submodule's name can have slashes in it, and can be a word that means something to Git.
        for (name in listOf("lib", "lib/deep/one", "hooks", "lib/hooks", "refs/x", "logs", "config", "a/config")) {
            val here = "p/.git/modules/$name"
            val got = filesOf("p/.git/HEAD" to "ref: refs/heads/main", *gitAt(here), "$here/refs/heads/feature/hooks" to "2", "$here/refs/heads/config" to "3", "$here/objects/info/alternates" to "/elsewhere", *gitAt("$here/modules/in/side"))
            val m = ".git/modules/$name"
            assertEquals(name, listOf("2", "3", "1", "x"), listOf("refs/heads/feature/hooks", "refs/heads/config", "refs/heads/main", "objects/ab/cd").map { got["$m/$it"] })
            assertTrue(name, "bare = false" in got.getValue("$m/config") && "$m/modules/in/side/HEAD" in got)
            assertFalse(name, got.any { (f, t) -> "evil" in t || f.endsWith("alternates") })
            File(at, "in").deleteRecursively()
        }
    }

    @Test fun halfAGitDirectoryCannotHideAHook() {
        val got = filesOf(
            "p/.git/HEAD" to "ref: refs/heads/main", "p/.git/modules/m/hooks/x" to "evil", "p/.git/modules/refs/m/Hooks/x" to "evil", "p/.git/modules/objects/m/config" to "[core]\n\tfsmonitor = evil\n",
            *gitAt("p/.git/refs/heads/x"), *gitAt("p/.git/logs/y"), *gitAt("p/.git/other"), "p/.git/worktrees/w/config.worktree" to "evil", *gitAt("p/sub/.git"),
        )
        assertFalse(got.toString(), "evil" in got.toString())
        assertTrue("sub/.git/HEAD" in got)
    }

    @Test fun whatAMacPutsBesideAFolderIsLeftOut() {
        val files = filesOf("p/a.txt" to "a", "__MACOSX/p/._a.txt" to "x", "p/b.txt" to "b")
        assertEquals(setOf("a.txt", "b.txt"), files.keys)
    }
}
