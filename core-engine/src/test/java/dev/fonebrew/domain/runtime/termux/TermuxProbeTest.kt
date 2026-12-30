package dev.fonebrew.domain.runtime.termux

import dev.fonebrew.domain.runtime.OutputSpool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TermuxProbeTest {
    private fun runProbe(path: String): Pair<Int, String> {
        val tmp = Files.createTempDirectory("probe").toFile()
        val pb = ProcessBuilder("/bin/sh", "-c", TermuxProbe.SCRIPT).redirectErrorStream(true)
        pb.environment()["PATH"] = path; pb.environment()["TMPDIR"] = tmp.path; pb.environment()["HOME"] = tmp.path
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); val rc = p.waitFor()
        tmp.deleteRecursively(); return rc to out
    }

    /** A bin dir of shims: `name` -> a script with the given body (so we control "installed but broken"). */
    private fun shims(vararg shim: Pair<String, String>): String {
        val d = Files.createTempDirectory("shims").toFile()
        for ((n, body) in shim) File(d, n).apply { writeText("#!/bin/sh\n$body\n"); setExecutable(true) }
        // keep the minimal real tools the probe's own plumbing needs
        for (t in listOf("uname", "df", "awk", "head", "tr", "mkdir", "rm", "printf", "sh", "cat", "sed", "wc", "chmod")) {
            val real = listOf("/bin/$t", "/usr/bin/$t").firstOrNull { File(it).canExecute() } ?: continue
            if (!File(d, t).exists()) Files.createSymbolicLink(File(d, t).toPath(), File(real).toPath())
        }
        return d.path
    }

    @Test fun `an optional failing check cannot fail the script or any other capability`() {
        assumeTrue(File("/bin/sh").canExecute())
        val path = shims("git" to "echo git version 2.99", "python3" to "case \"\$*\" in *selenium*) exit 1;; *--version*) echo Python 3.12.0;; esac; exit 0")
        val (rc, out) = runProbe(path)
        assertEquals("script exit status must not depend on any capability", 0, rc)
        val r = TermuxProbe.parse(out)
        assertEquals(TermuxProbe.Status.OK, r.capabilities["git"])
        assertEquals(TermuxProbe.Status.OK, r.capabilities["python"])
        assertEquals("selenium fails by itself", TermuxProbe.Status.FAIL, r.capabilities["selenium"])
        assertEquals(TermuxProbe.Status.ABSENT, r.capabilities["node"])
        assertEquals("git version 2.99", r.versions["git"])
        assertEquals("Python 3.12.0", r.versions["python"])
        assertTrue(r.ok("shell"))
    }

    @Test fun `installed but broken is fail, not ok - a compiler is proven by compiling and running`() {
        assumeTrue(File("/bin/sh").canExecute())
        val broken = shims("clang" to "echo 'clang: error: no such file' >&2; exit 1", "node" to "exit 3")
        val r = TermuxProbe.parse(runProbe(broken).second)
        assertEquals(TermuxProbe.Status.FAIL, r.capabilities["clang"])
        assertEquals(TermuxProbe.Status.FAIL, r.capabilities["node"])
        val working = shims("clang" to "# a 'compiler' that really produces a runnable program\nout=''; while [ \$# -gt 0 ]; do [ \"\$1\" = -o ] && out=\$2; shift; done; printf '#!/bin/sh\\nexit 0\\n' > \"\$out\"; chmod +x \"\$out\"")
        assertEquals(TermuxProbe.Status.OK, TermuxProbe.parse(runProbe(working).second).capabilities["clang"])
    }

    @Test fun `architecture and free space come from the device not from constants`() {
        assumeTrue(File("/bin/sh").canExecute())
        val r = TermuxProbe.parse(runProbe(shims()).second)
        val real = ProcessBuilder("uname", "-m").start().inputStream.readBytes().toString(Charsets.UTF_8).trim()
        assertEquals(real, r.architecture)
        assertTrue("free space is a positive number", (r.freeBytes ?: 0) > 0)
        assertTrue(r.runtimeVersion!!.isNotBlank())
    }

    @Test fun `parser ignores unknown lines and bad values`() {
        val r = TermuxProbe.parse("noise\ncap.git=ok\ncap.x=weird\nver.git=\narch=\nfree=abc\ncap.node=absent\n")
        assertEquals(mapOf("git" to TermuxProbe.Status.OK, "node" to TermuxProbe.Status.ABSENT), r.capabilities)
        assertNull(r.architecture); assertNull(r.freeBytes); assertTrue(r.versions.isEmpty())
    }

    @Test fun `output spool shows every byte once around each border, and always the real end`() {
        val line = "0123456789abcdefghijklmnopqrstuvwxyz"
        for (n in listOf(0, 1, 99, 100, 101, 150, 199, 200)) for (step in listOf(1, 7, 100, 1000)) {
            val all = String(CharArray(n) { line[it % line.length] })
            val s = OutputSpool(headLimit = 100, tailLimit = 100)
            all.toByteArray().toList().chunked(step).forEach { s.append(it.toByteArray()) }
            assertEquals("$n in pieces of $step", all, s.excerpt(1000)); assertEquals(0L, s.omittedBytes)
        }
        val s = OutputSpool(headLimit = 100, tailLimit = 100); s.append(ByteArray(201) { line[it % line.length].code.toByte() })
        assertTrue(s.excerpt(1000).contains("[… 1 bytes omitted …]"))
        for ((head, tail) in listOf(100 to 40, 40 to 100, 100 to 0)) for (n in listOf(39, 41, 99, 101, 139, 140)) {
            val all = String(CharArray(n) { line[it % line.length] })
            val o = OutputSpool(headLimit = head, tailLimit = tail).also { it.append(all.toByteArray()) }
            if (o.omittedBytes == 0L) assertEquals("$n in $head and $tail", all, o.excerpt(1000)) else assertTrue(o.excerpt(1000).startsWith(all.take(head)) && o.excerpt(1000).endsWith(all.takeLast(tail)))
        }
        val real = OutputSpool(); val log = (1..2500).joinToString("\n") { "line number $it" } + "\nBUILD FAILED"
        assertTrue(log.length in 33_000..65_000)
        real.append(log.toByteArray()); assertTrue(real.excerpt().endsWith("\nBUILD FAILED")); assertEquals(log, real.excerpt(100_000))
    }

    @Test fun `a letter of several bytes is whole across the border, and left out whole at a cut`() {
        for (letter in listOf("é", "क", "😀")) for (before in 0..4) for (count in listOf(20, 60, 101)) {
            val all = "x".repeat(before) + letter.repeat(count) + "end"
            val s = OutputSpool(headLimit = 100, tailLimit = 100); all.toByteArray().forEach { s.append(byteArrayOf(it)) }
            val ex = s.excerpt(1000)
            assertFalse("$letter $before $count", ex.contains('\uFFFD')); assertTrue(ex.endsWith("end"))
            if (s.omittedBytes == 0L) assertEquals(all, ex) else {
                val (first, rest) = ex.split("\n[… "); val (gone, last) = rest.split(" bytes omitted …]\n")
                assertEquals("what it says is missing is what is missing", all.toByteArray().size, first.toByteArray().size + gone.toInt() + last.toByteArray().size)
            }
            for (max in 60..63) assertFalse(s.excerpt(max).let { e -> e.indices.any { i -> e[i].isHighSurrogate() && e.getOrNull(i + 1)?.isLowSurrogate() != true || e[i].isLowSurrogate() && e.getOrNull(i - 1)?.isHighSurrogate() != true } })
        }
    }

    @Test fun `output spool memory is bounded however much is written and excerpts keep head and tail`() {
        val spill = java.io.ByteArrayOutputStream()
        val s = OutputSpool(headLimit = 100, tailLimit = 100, spill = spill, spillLimit = 5_000)
        val chunk = ByteArray(1000) { ('a' + (it % 26)).code.toByte() }
        repeat(2000) { s.append(chunk) }       // 2 MB through a 200 byte window
        assertEquals(2_000_000L, s.totalBytes)
        assertEquals(5_000L, s.spilledBytes); assertTrue(s.spillTruncated)
        assertEquals(2_000_000L - 200, s.omittedBytes)
        val ex = s.excerpt(1000)
        assertTrue(ex.contains("bytes omitted")); assertTrue(ex.startsWith("abcdefghij")); assertTrue(ex.length < 1000)
        val small = OutputSpool(100, 100)
        small.append("hello ".toByteArray()); small.append("world".toByteArray())
        assertEquals("hello world", small.excerpt()); assertEquals(0L, small.omittedBytes)
        assertFalse(small.excerpt().contains("omitted"))
    }
}
