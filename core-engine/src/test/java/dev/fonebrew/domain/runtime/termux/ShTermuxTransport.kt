package dev.fonebrew.domain.runtime.termux

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A [TermuxTransport] that executes the exact argv it is given with the host's real `/bin/sh` (the
 * Termux sh path is the only thing remapped). Nothing about the scripts is mocked: quoting,
 * detaching, files, signals and exit codes are all the real thing.
 */
class ShTermuxTransport(private val workRoot: File) : TermuxTransport {
    val calls = java.util.concurrent.CopyOnWriteArrayList<TermuxRun>()
    @Volatile var unreachable: String? = null

    override suspend fun run(run: TermuxRun): TermuxRunResult {
        calls += run
        unreachable?.let { return TermuxRunResult.unreachable(it) }
        require(run.executable == TermuxPaths.SH) { "test transport only runs the Termux sh, got ${run.executable}" }
        val pb = ProcessBuilder(listOf("/bin/sh") + run.args).directory(workRoot)
        val p = pb.start()
        val out = java.io.ByteArrayOutputStream(); val err = java.io.ByteArrayOutputStream()
        val t1 = Thread { p.inputStream.copyTo(out) }.also { it.start() }
        val t2 = Thread { p.errorStream.copyTo(err) }.also { it.start() }
        if (run.stdin != null) p.outputStream.use { it.write(run.stdin.toByteArray()) } else p.outputStream.close()
        if (!p.waitFor(run.timeoutMs, TimeUnit.MILLISECONDS)) { p.destroyForcibly(); return TermuxRunResult.unreachable("timeout") }
        t1.join(); t2.join()
        return TermuxRunResult(true, p.exitValue(), out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }
}
