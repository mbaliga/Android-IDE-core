package dev.fonebrew.data.project

import dev.fonebrew.domain.project.WorkspaceErrorKind
import dev.fonebrew.domain.project.WorkspaceException
import dev.fonebrew.domain.project.WsWrite
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PrivateProjectWorkspaceTest {
    private lateinit var outer: File
    private lateinit var root: File
    private lateinit var ws: PrivateProjectWorkspace

    @Before fun setUp() {
        outer = Files.createTempDirectory("ws").toFile().also { it.deleteOnExit() }
        root = File(outer, "proj")
        ws = PrivateProjectWorkspace("p1", root)
    }

    private fun kind(body: () -> Unit): WorkspaceErrorKind {
        try { body() } catch (e: WorkspaceException) { return e.kind }
        fail("expected WorkspaceException"); throw IllegalStateException()
    }

    @Test fun `write then read round trips bytes and the revision is the content digest`() {
        val saved = ws.write("src/a.txt", "héllo\n".toByteArray()) as WsWrite.Saved
        val f = ws.read("src/a.txt")
        assertArrayEquals("héllo\n".toByteArray(), f.bytes)
        assertEquals(saved.revision, f.revision)
        assertEquals(f.revision, ws.revisionOf("src/a.txt"))
        assertEquals(PrivateProjectWorkspace.digest("héllo\n".toByteArray()), f.revision)
    }

    @Test fun `compare and set refuses a stale revision and writes nothing`() {
        val r1 = (ws.write("a.txt", "one".toByteArray()) as WsWrite.Saved).revision
        // someone else (an external tool, a git checkout) changes the file
        File(root, "a.txt").writeText("external")
        val res = ws.write("a.txt", "mine".toByteArray(), expectedRevision = r1)
        assertTrue(res is WsWrite.Conflict)
        res as WsWrite.Conflict
        assertEquals(r1, res.expectedRevision)
        assertEquals(PrivateProjectWorkspace.digest("external".toByteArray()), res.actualRevision)
        assertEquals("external", File(root, "a.txt").readText())
    }

    @Test fun `same size same mtime external change is still detected because revision is content based`() {
        val r1 = (ws.write("a.txt", "AAAA".toByteArray()) as WsWrite.Saved).revision
        val f = File(root, "a.txt"); val m = f.lastModified()
        f.writeText("BBBB"); f.setLastModified(m)
        assertTrue(ws.write("a.txt", "x".toByteArray(), expectedRevision = r1) is WsWrite.Conflict)
    }

    @Test fun `expected revision on a missing file conflicts and createOnly protects existing files`() {
        assertTrue(ws.write("nope.txt", "x".toByteArray(), expectedRevision = "abc") is WsWrite.Conflict)
        ws.write("a.txt", "1".toByteArray())
        val c = ws.write("a.txt", "2".toByteArray(), createOnly = true)
        assertTrue(c is WsWrite.Conflict)
        assertEquals("1", File(root, "a.txt").readText())
        assertTrue(ws.write("new.txt", "2".toByteArray(), createOnly = true) is WsWrite.Saved)
    }

    @Test fun `path traversal and absolute paths are rejected for every operation`() {
        for (bad in listOf("../x", "a/../../x", "/etc/passwd", "a\\b", "a/./b", "..")) {
            assertEquals(bad, WorkspaceErrorKind.INVALID_PATH, kind { ws.read(bad) })
            assertEquals(bad, WorkspaceErrorKind.INVALID_PATH, kind { ws.write(bad, ByteArray(0)) })
            assertEquals(bad, WorkspaceErrorKind.INVALID_PATH, kind { ws.delete(bad) })
        }
        assertEquals(WorkspaceErrorKind.INVALID_PATH, kind { ws.read("a\u0000b") })
        assertFalse(File(outer, "x").exists())
    }

    @Test fun `a symlinked directory cannot be used to escape the root`() {
        val secret = File(outer, "secret").apply { mkdirs(); File(this, "key.txt").writeText("TOPSECRET") }
        try { Files.createSymbolicLink(File(root, "link").toPath(), secret.toPath()) } catch (e: Exception) { assumeTrue("symlinks unavailable", false) }
        assertEquals(WorkspaceErrorKind.OUTSIDE_ROOT, kind { ws.read("link/key.txt") })
        assertEquals(WorkspaceErrorKind.OUTSIDE_ROOT, kind { ws.write("link/pwn.txt", "x".toByteArray()) })
        assertEquals(WorkspaceErrorKind.OUTSIDE_ROOT, kind { ws.rename("link/key.txt", "k.txt") })
        assertFalse(File(secret, "pwn.txt").exists())
        assertEquals("TOPSECRET", File(secret, "key.txt").readText())
    }

    @Test fun `a link in the project leads no write into git's own folder, and makes no folder outside`() {
        val outside = Files.createTempDirectory("outside").toFile()
        File(root, ".git").mkdirs(); File(root, ".git/config").writeText("mine")
        try {
            Files.createSymbolicLink(File(root, "x").toPath(), File(root, ".git").toPath())
            Files.createSymbolicLink(File(root, "out").toPath(), outside.toPath())
        } catch (e: Exception) { assumeTrue("symlinks unavailable", false) }
        for (p in listOf("x/config", "x/hooks/pre-push", "out/new/f")) {
            try { ws.write(p, "theirs".toByteArray(), null, false); org.junit.Assert.fail(p) } catch (_: WorkspaceException) {}
            try { ws.mkdirs(p); org.junit.Assert.fail(p) } catch (_: WorkspaceException) {}
        }
        assertEquals("mine", File(root, ".git/config").readText())
        assertEquals(emptyList<String>(), outside.list()!!.toList())
    }

    @Test fun `a symlink leaf is described not followed and delete unlinks without touching the target`() {
        val target = File(outer, "t.txt").apply { writeText("target") }
        try { Files.createSymbolicLink(File(root, "l.txt").toPath(), target.toPath()) } catch (e: Exception) { assumeTrue("symlinks unavailable", false) }
        val e = ws.stat("l.txt")!!
        assertTrue(e.isSymlink); assertFalse(e.isDirectory)
        assertEquals(WorkspaceErrorKind.NOT_A_FILE, kind { ws.read("l.txt") })
        assertEquals(WorkspaceErrorKind.NOT_A_FILE, kind { ws.write("l.txt", "x".toByteArray()) })
        ws.delete("l.txt")
        assertNull(ws.stat("l.txt"))
        assertEquals("target", target.readText())
    }

    @Test fun `recursive delete unlinks a symlinked directory instead of deleting its contents`() {
        val outsideDir = File(outer, "keep").apply { mkdirs(); File(this, "f").writeText("keep") }
        ws.mkdirs("d")
        try { Files.createSymbolicLink(File(root, "d/ln").toPath(), outsideDir.toPath()) } catch (e: Exception) { assumeTrue("symlinks unavailable", false) }
        ws.delete("d", recursive = true)
        assertNull(ws.stat("d"))
        assertEquals("keep", File(outsideDir, "f").readText())
    }

    @Test fun `git directory is protected from writes deletes and renames but readable`() {
        File(root, ".git").mkdirs(); File(root, ".git/HEAD").writeText("ref: refs/heads/main\n")
        assertEquals(WorkspaceErrorKind.PROTECTED, kind { ws.write(".git/hooks/x", ByteArray(0)) })
        assertEquals(WorkspaceErrorKind.PROTECTED, kind { ws.delete(".git", recursive = true) })
        assertEquals(WorkspaceErrorKind.PROTECTED, kind { ws.rename(".git", "g") })
        ws.write("a", "1".toByteArray())
        assertEquals(WorkspaceErrorKind.PROTECTED, kind { ws.rename("a", ".git/a") })
        assertTrue(File(root, ".git/HEAD").exists())
        assertEquals("ref: refs/heads/main\n", String(ws.read(".git/HEAD").bytes))
    }

    @Test fun `root cannot be deleted or renamed and list hides dot git and orders directories first`() {
        assertEquals(WorkspaceErrorKind.PROTECTED, kind { ws.delete("", recursive = true) })
        File(root, ".git").mkdirs()
        ws.write("b.txt", "1".toByteArray()); ws.write("A.txt", "1".toByteArray()); ws.mkdirs("zdir"); ws.mkdirs("adir")
        assertEquals(listOf("adir", "zdir", "A.txt", "b.txt"), ws.list().map { it.name })
        assertTrue(ws.list(includeGit = true).any { it.name == ".git" })
    }

    @Test fun `rename refuses to overwrite and refuses moving a directory into itself`() {
        ws.write("a.txt", "1".toByteArray()); ws.write("b.txt", "2".toByteArray())
        assertEquals(WorkspaceErrorKind.EXISTS, kind { ws.rename("a.txt", "b.txt") })
        ws.mkdirs("d/e")
        assertEquals(WorkspaceErrorKind.INVALID_PATH, kind { ws.rename("d", "d/e/d") })
        ws.rename("a.txt", "sub/dir/a2.txt")
        assertEquals("1", String(ws.read("sub/dir/a2.txt").bytes))
        assertNull(ws.stat("a.txt"))
    }

    @Test fun `non empty directory needs recursive and read refuses oversize files instead of truncating`() {
        ws.write("d/f.txt", "x".toByteArray())
        assertEquals(WorkspaceErrorKind.EXISTS, kind { ws.delete("d") })
        ws.delete("d", recursive = true)
        ws.write("big.bin", ByteArray(2048))
        assertEquals(WorkspaceErrorKind.TOO_LARGE, kind { ws.read("big.bin", maxBytes = 1024) })
    }

    @Test fun `overwrite keeps the executable bit and no temp files are left behind`() {
        ws.write("run.sh", "#!/bin/sh\n".toByteArray())
        File(root, "run.sh").setExecutable(true)
        ws.write("run.sh", "#!/bin/sh\necho hi\n".toByteArray())
        assertTrue(File(root, "run.sh").canExecute())
        assertTrue(root.list()!!.none { it.startsWith(".fb-save-") })
        assertNotEquals(ws.revisionOf("run.sh"), PrivateProjectWorkspace.digest(ByteArray(0)))
    }
}
