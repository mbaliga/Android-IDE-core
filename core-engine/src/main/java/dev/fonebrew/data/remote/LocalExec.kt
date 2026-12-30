package dev.fonebrew.data.remote

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One-shot, non-interactive command execution — backs the `!`-sigil shell escape in Chat
 * (the Jupyter/IPython `!cmd` convention: run a single command to completion, no live session).
 * Deliberately separate from [PtyShellSession]: that's a persistent interactive pty for the
 * Terminal facet; this just runs one command and hands back its output for a chat turn.
 */
object LocalExec {
    private const val MAX_OUTPUT_CHARS = 20_000
    private const val SYSTEM_SHELL = "/system/bin/sh"

    /**
     * Runs [command] until it ends, [timeoutSeconds] go by, or the caller is cancelled, and returns what it
     * printed. In the last two cases the command and everything it started are ended first. The output is read
     * on a thread of its own, because a blocking read can't be cancelled and a command that never closes its
     * output (`tail -f`) would hold the caller for good.
     */
    suspend fun run(command: String, workingDir: File, timeoutSeconds: Long = 30, shell: String = SYSTEM_SHELL): String {
        val process = withContext(Dispatchers.IO) {
            // It says its own number first and then becomes the command, so all that comes from it can be found.
            ProcessBuilder(shell, "-c", "echo \"\$\$\"; exec \"\$0\" -c \"\$1\"", shell, command).directory(workingDir).redirectErrorStream(true).start()
        }
        val said = StringBuilder()
        var length = 0L
        val pid = CompletableDeferred<Int?>()
        val ended = CompletableDeferred<Unit>()
        Thread({
            try {
                process.inputStream.bufferedReader().use { r ->
                    pid.complete(r.readLine()?.trim()?.toIntOrNull())
                    val buf = CharArray(4096)
                    while (true) {
                        val n = r.read(buf); if (n < 0) break
                        synchronized(said) { length += n; if (said.length < MAX_OUTPUT_CHARS) said.append(buf, 0, minOf(n, MAX_OUTPUT_CHARS - said.length)) }
                    }
                }
            } catch (_: java.io.IOException) { /* it was ended */ } finally { pid.complete(null); ended.complete(Unit) }
        }, "one-command").apply { isDaemon = true }.start()

        fun printed() = synchronized(said) { said.toString() + if (length > said.length) "\n[truncated, $length chars total]" else "" }
        var finished = false
        try {
            finished = withTimeoutOrNull(timeoutSeconds * 1000) { ended.await() } != null
        } finally {
            if (!finished) withContext(NonCancellable + Dispatchers.IO) {
                withTimeoutOrNull(500) { pid.await() }?.let { end(it, shell) }
                process.destroyForcibly()
                withTimeoutOrNull(2_000) { ended.await() }
            }
        }
        return if (finished) printed() else "${printed()}\n[stopped after ${timeoutSeconds}s]"
    }

    /** Ends [root] and every process that came from it: ending a shell alone leaves what it started running. */
    private fun end(root: Int, shell: String) {
        val parents = HashMap<Int, Int>()
        File("/proc").list().orEmpty().mapNotNull { it.toIntOrNull() }.forEach { p ->
            // "12 (a name) S 7 ...": the name can hold anything, a closing bracket too.
            runCatching { File("/proc/$p/stat").readText().substringAfterLast(')').trim().split(' ')[1].toInt() }.getOrNull()?.let { parents[p] = it }
        }
        val all = arrayListOf(root)
        var i = 0
        while (i < all.size) { val p = all[i++]; parents.forEach { (child, parent) -> if (parent == p && child !in all) all += child } }
        runCatching { ProcessBuilder(shell, "-c", "kill -9 ${all.joinToString(" ")}").redirectErrorStream(true).start().waitFor(2, TimeUnit.SECONDS) }
    }
}
