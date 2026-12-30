package dev.fonebrew.domain.runtime.termux

import dev.fonebrew.data.project.PrivateProjectWorkspace
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WorkspaceMirrorTest {
    private lateinit var root: File
    private lateinit var home: File
    private lateinit var ws: PrivateProjectWorkspace
    private lateinit var transport: ShTermuxTransport
    private lateinit var mirror: WorkspaceMirror

    @Before fun setUp() {
        assumeTrue(File("/bin/sh").canExecute())
        for (t in listOf("tar", "base64", "sha256sum", "find")) assumeTrue("needs $t", listOf("/bin", "/usr/bin").any { File("$it/$t").canExecute() })
        root = Files.createTempDirectory("mirror").toFile(); home = File(root, "home").apply { mkdirs() }
        ws = PrivateProjectWorkspace("p", File(root, "project")); transport = ShTermuxTransport(root)
        mirror = WorkspaceMirror(transport, home = home.path, limits = WorkspaceMirror.Limits(chunkBytes = 4 * 1024))
    }
    @After fun tearDown() { if (::root.isInitialized) root.deleteRecursively() }

    private fun put(path: String, text: String) { ws.write(path, text.toByteArray()) }
    private fun up() = runBlocking { mirror.upload(ws) }
    private fun back(m: WorkspaceMirror.Mirrored, p: WorkspaceMirror.WriteBackPolicy = WorkspaceMirror.WriteBackPolicy()) = runBlocking { mirror.writeBack(ws, m, p) }

    @Test fun `files arrive byte for byte, with awkward names, in a per-run scratch directory`() {
        put("README.md", "# hi\n"); put("src/main.py", "print('x')\n"); put("dir with space/ünï cödé.txt", "unicode ✓\n")
        put("a-directory-with-a-rather-long-name-number-one/a-directory-with-a-rather-long-name-number-two/a-directory-with-a-rather-long-name-number-3/file-with-a-long-name.txt", "deep\n")
        ws.write("big.bin", ByteArray(50_000) { (it * 31).toByte() })
        val m = up()
        assertTrue(m.scratchDir.startsWith("${home.path}/.fonebrew/work/"))
        for ((path, rec) in m.files) assertEquals(path, File(project(), path).readBytes().let { WorkspaceMirror.sha256(it) }, WorkspaceMirror.sha256(File(m.scratchDir, path).readBytes()).also { assertEquals(rec.sha256, it) })
        assertTrue(File(m.scratchDir, "dir with space/ünï cödé.txt").readText().contains("unicode ✓"))
        assertEquals(m.skipped.toString(), 5, m.files.size)
        val other = up()
        assertTrue("every run gets its own directory", other.scratchDir != m.scratchDir)
    }
    private fun project() = File(root, "project")

    @Test fun `git data, dependency trees and symlinks are never mirrored and are reported`() {
        put("keep.txt", "k"); File(project(), ".git").mkdirs(); File(project(), ".git/config").writeText("secret-ish")
        put("node_modules/pkg/index.js", "x"); put("sub/__pycache__/a.pyc", "x")
        try { Files.createSymbolicLink(File(project(), "link").toPath(), File(root, "outside").also { it.writeText("OUT") }.toPath()) } catch (_: Exception) { }
        val m = up()
        assertEquals(listOf("keep.txt"), m.files.keys.toList())
        assertFalse(File(m.scratchDir, ".git").exists()); assertFalse(File(m.scratchDir, "node_modules").exists())
        assertTrue(m.skipped.any { it.path == "node_modules" } && m.skipped.any { it.path.endsWith("__pycache__") })
    }

    @Test fun `limits are enforced on the bytes actually read`() {
        for (i in 1..12) put("f$i.txt", "x")
        val small = WorkspaceMirror(transport, home = home.path, limits = WorkspaceMirror.Limits(maxFiles = 10))
        try { runBlocking { small.upload(ws) }; fail() } catch (e: WorkspaceMirror.MirrorException) { assertTrue(e.message!!.contains("10 files")) }
        val bytes = WorkspaceMirror(transport, home = home.path, limits = WorkspaceMirror.Limits(maxTotalBytes = 5))
        try { runBlocking { bytes.upload(ws) }; fail() } catch (e: WorkspaceMirror.MirrorException) { assertTrue(e.message!!.contains("larger than")) }
        ws.write("huge.bin", ByteArray(2000))
        val perFile = WorkspaceMirror(transport, home = home.path, limits = WorkspaceMirror.Limits(maxFileBytes = 1000))
        val m = runBlocking { perFile.upload(ws) }
        assertTrue(m.skipped.any { it.path == "huge.bin" } && "huge.bin" !in m.files)
    }

    @Test fun `a damaged transfer is detected before anything is unpacked`() {
        put("a.txt", "hello hello hello")
        val corrupting = object : TermuxTransport {
            override suspend fun run(run: TermuxRun): TermuxRunResult =
                if (run.args.getOrNull(1) == WorkspaceMirror.APPEND) transport.run(run.copy(stdin = run.stdin!!.replaceFirst('A', 'B').let { if (it == run.stdin) it.replaceFirst('Q', 'R') else it })) else transport.run(run)
        }
        try { runBlocking { WorkspaceMirror(corrupting, home = home.path).upload(ws) }; fail("must not succeed") } catch (e: WorkspaceMirror.MirrorException) { assertTrue(e.message!!, e.message!!.contains("damaged")) }
    }

    @Test fun `changes made by the command come back, with a conflict if the local file moved meanwhile`() {
        put("keep.txt", "unchanged"); put("edit.txt", "v1"); put("raced.txt", "v1"); put("gone.txt", "bye")
        val m = up()
        // the "command" runs in the scratch copy
        File(m.scratchDir, "edit.txt").writeText("v2-from-run"); File(m.scratchDir, "raced.txt").writeText("v2-from-run")
        File(m.scratchDir, "new/out.txt").apply { parentFile.mkdirs(); writeText("built") }; File(m.scratchDir, "gone.txt").delete()
        File(m.scratchDir, "node_modules/x").apply { parentFile.mkdirs(); writeText("should not return") }
        put("raced.txt", "edited-by-user-meanwhile")               // the user changed it while the command ran
        val r = back(m)
        assertEquals(listOf("edit.txt"), r.updated); assertEquals(listOf("new/out.txt"), r.created)
        assertEquals(listOf("raced.txt"), r.conflicts)
        assertEquals("v2-from-run", File(project(), "edit.txt").readText())
        assertEquals("the user's newer edit is never overwritten", "edited-by-user-meanwhile", File(project(), "raced.txt").readText())
        assertEquals("built", File(project(), "new/out.txt").readText())
        assertTrue("deletes are not applied by default", File(project(), "gone.txt").exists())
        assertFalse(File(project(), "node_modules").exists())
        assertFalse(r.clean)
    }

    @Test fun `deletes are applied only when asked and only if the local file is unchanged`() {
        put("a.txt", "a"); put("b.txt", "b")
        val m = up()
        File(m.scratchDir, "a.txt").delete(); File(m.scratchDir, "b.txt").delete()
        put("b.txt", "b-edited")
        val r = back(m, WorkspaceMirror.WriteBackPolicy(applyDeletes = true))
        assertEquals(listOf("a.txt"), r.deleted); assertEquals(listOf("b.txt"), r.conflicts)
        assertFalse(File(project(), "a.txt").exists()); assertEquals("b-edited", File(project(), "b.txt").readText())
    }

    @Test fun `a folder deleted as a whole goes, and a link that took a file's place does not count as deleted`() {
        put("old/deep/a.txt", "a"); put("old/b.txt", "b"); put("keep/mine.txt", "m"); put("keep/gone.txt", "g"); put("linked.txt", "l")
        val m = up()
        File(m.scratchDir, "old").deleteRecursively(); File(m.scratchDir, "keep/gone.txt").delete()
        java.nio.file.Files.delete(File(m.scratchDir, "linked.txt").toPath()); java.nio.file.Files.createSymbolicLink(File(m.scratchDir, "linked.txt").toPath(), java.nio.file.Paths.get("nowhere"))
        val r = back(m, WorkspaceMirror.WriteBackPolicy(applyDeletes = true))
        assertEquals(setOf("old/deep/a.txt", "old/b.txt", "keep/gone.txt"), r.deleted.toSet())
        assertFalse(File(project(), "old").exists()); assertTrue(File(project(), "keep/mine.txt").exists()); assertTrue(File(project(), "linked.txt").exists())
    }

    @Test fun `nothing is deleted while something new could not come back`() {
        put("before.bin", "x".repeat(50)); val m = up()
        File(m.scratchDir, "before.bin").delete(); File(m.scratchDir, "after.bin").writeText("x".repeat(3000))
        val r = back(m, WorkspaceMirror.WriteBackPolicy(applyDeletes = true, maxFileBytes = 1000))
        assertTrue(r.deleted.isEmpty()); assertTrue(File(project(), "before.bin").exists())
        assertEquals(setOf("after.bin", "before.bin"), r.skipped.map { it.path }.toSet())
    }

    @Test fun `a list of files longer than one answer from Termux still comes back whole`() {
        repeat(120) { put("a/rather/long/way/down/file-number-$it.txt", "$it") }
        val m = up()
        File(m.scratchDir, "a/rather/long/way/down/file-number-7.txt").delete(); File(m.scratchDir, "a/rather/long/way/down/file-number-119.txt").writeText("new")
        assertEquals(listOf("a/rather/long/way/down/file-number-119.txt", "a/rather/long/way/down/file-number-7.txt"), runBlocking { mirror.changed(m) })
        val r = back(m, WorkspaceMirror.WriteBackPolicy(applyDeletes = true))
        assertEquals(listOf(1, 1, 0), listOf(r.updated.size, r.deleted.size, r.skipped.size))
    }

    @Test fun `new files never overwrite and size limits skip rather than truncate`() {
        val m = up()
        File(m.scratchDir, "new.txt").writeText("from run"); File(m.scratchDir, "big.bin").writeBytes(ByteArray(3000))
        put("new.txt", "already here")                                  // appeared locally after the mirror
        val r = back(m, WorkspaceMirror.WriteBackPolicy(maxFileBytes = 1000))
        assertEquals(listOf("new.txt"), r.conflicts); assertEquals("already here", File(project(), "new.txt").readText())
        assertTrue(r.skipped.any { it.path == "big.bin" }); assertFalse(File(project(), "big.bin").exists())
    }

    @Test fun `run ids cannot be paths, and lease-aware cleanup spares live runs`() {
        for (bad in listOf("..", "../x", "a", "", "z".repeat(32))) try { mirror.scratchDir(bad); fail("accepted <$bad>") } catch (_: IllegalArgumentException) {}
        put("a.txt", "a")
        val live = up(); val stale = up()
        File(stale.scratchDir, ".lease").setLastModified(System.currentTimeMillis() - 3 * 3600_000L)
        assertTrue(runBlocking { mirror.touchLease(live.runId) })
        assertTrue(runBlocking { mirror.collectGarbage(60) })
        assertTrue("the live run's scratch survives", File(live.scratchDir).exists()); assertFalse("the abandoned one is removed", File(stale.scratchDir).exists())
        assertTrue(runBlocking { mirror.discard(live.runId) }); assertFalse(File(live.scratchDir).exists())
    }

    @Test fun `what an abandoned run had installed goes back to its project before its copy is removed`() {
        put("package.json", "{}")
        val m = up(); File(m.scratchDir, "node_modules/a").mkdirs()
        File(m.scratchDir, ".lease").setLastModified(System.currentTimeMillis() - 3 * 3600_000L)
        assertTrue(runBlocking { mirror.collectGarbage(60) }); assertFalse(File(m.scratchDir).exists())
        val next = up()
        assertEquals(setOf("node_modules"), next.brought); assertTrue(File(next.scratchDir, "node_modules/a").isDirectory)
    }

    @Test fun `nothing people read speaks of mirrors or directories`() {
        for (i in 1..3) put("f$i.txt", "x")
        for (l in listOf(WorkspaceMirror.Limits(maxFiles = 2), WorkspaceMirror.Limits(maxTotalBytes = 1))) {
            val e = org.junit.Assert.assertThrows(WorkspaceMirror.MirrorException::class.java) { runBlocking { WorkspaceMirror(transport, home = home.path, limits = l).upload(ws) } }
            assertFalse(e.message, Regex("mirror|director|dependenc|exclude").containsMatchIn(e.message!!))
        }
    }

    @Test fun `unreachable Termux is a clear error not a partial mirror`() {
        put("a.txt", "a"); transport.unreachable = "Termux not installed"
        try { up(); fail() } catch (e: WorkspaceMirror.MirrorException) { assertTrue(e.message!!.contains("could not be reached")) }
    }
}
